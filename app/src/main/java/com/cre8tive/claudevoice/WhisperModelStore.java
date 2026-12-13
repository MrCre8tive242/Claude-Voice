package com.cre8tive.claudevoice;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;

/** Where the downloaded models live, and how they are fetched (resumable) and checked. No Android classes. */
final class WhisperModelStore {
    interface Progress { void onProgress(long done, long total); }

    static final class Cancelled extends IOException {
        Cancelled() { super("Download paused"); }
    }

    private final File dir;

    WhisperModelStore(File dir) { this.dir = dir; }

    File file(WhisperModels.Spec s) { return new File(dir, s.file); }
    File part(WhisperModels.Spec s) { return new File(dir, s.file + ".part"); }

    boolean isInstalled(WhisperModels.Spec s) {
        File f = file(s);
        return f.isFile() && f.length() >= s.minBytes;
    }

    long partialBytes(WhisperModels.Spec s) { return part(s).length(); }

    /** The model to use: the chosen one if installed, else the other one, else null. */
    WhisperModels.Spec resolve(String selectedId) {
        WhisperModels.Spec chosen = WhisperModels.byId(selectedId);
        if (isInstalled(chosen)) return chosen;
        for (WhisperModels.Spec s : WhisperModels.ALL) if (isInstalled(s)) return s;
        return null;
    }

    void delete(WhisperModels.Spec s) {
        //noinspection ResultOfMethodCallIgnored
        file(s).delete();
        //noinspection ResultOfMethodCallIgnored
        part(s).delete();
    }

    /** True when the file starts with the ggml magic ("lmgg" on disk). */
    static boolean hasGgmlMagic(File f) {
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            byte[] b = new byte[4];
            r.readFully(b);
            return b[0] == 'l' && b[1] == 'm' && b[2] == 'g' && b[3] == 'g';
        } catch (IOException e) { return false; }
    }

    /**
     * Downloads {@code url} to the model file, resuming a .part file if there is one. A network failure or a
     * cancel keeps the .part so the next try continues; a file that fails the checks is deleted.
     */
    void download(WhisperModels.Spec s, String url, Progress progress, AtomicBoolean cancel) throws IOException {
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File part = part(s);
        long have = part.length();
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "ClaudeVoice");
        if (have > 0) c.setRequestProperty("Range", "bytes=" + have + "-");
        long total;
        try {
            int code = c.getResponseCode();
            if (code == 416) {   // our .part is not usable
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                throw new IOException("Download restarted, please try again");
            }
            if (code != 200 && code != 206) throw new IOException("Download failed (HTTP " + code + ")");
            if (code == 200) {
                have = 0;
                total = c.getContentLengthLong();
            } else {
                total = totalFromContentRange(c.getHeaderField("Content-Range"));
                if (total <= 0) total = have + c.getContentLengthLong();
            }
            try (InputStream in = c.getInputStream();
                 FileOutputStream out = new FileOutputStream(part, have > 0)) {
                byte[] buf = new byte[64 * 1024];
                long done = have;
                long lastReport = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (cancel != null && cancel.get()) throw new Cancelled();
                    out.write(buf, 0, n);
                    done += n;
                    long now = System.nanoTime();
                    if (progress != null && now - lastReport > 150_000_000L) { lastReport = now; progress.onProgress(done, total); }
                }
                if (progress != null) progress.onProgress(done, total);
            }
        } finally {
            c.disconnect();
        }
        long size = part.length();
        if (size <= 0 || size < s.minBytes || (total > 0 && size != total) || !hasGgmlMagic(part)) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            throw new IOException("The downloaded file was incomplete or damaged. Please try again.");
        }
        File dest = file(s);
        //noinspection ResultOfMethodCallIgnored
        dest.delete();
        if (!part.renameTo(dest)) throw new IOException("Couldn't save the model file");
    }

    /** "bytes 100-999/1000" gives 1000; -1 if unknown. */
    static long totalFromContentRange(String h) {
        if (h == null) return -1;
        int slash = h.lastIndexOf('/');
        if (slash < 0) return -1;
        try { return Long.parseLong(h.substring(slash + 1).trim()); } catch (NumberFormatException e) { return -1; }
    }
}
