package com.cre8tive.claudevoice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class WhisperModelStoreTest {
    private ServerSocket server;
    private File dir;
    private byte[] body;
    private final AtomicInteger lastStatus = new AtomicInteger();
    private final WhisperModels.Spec spec = new WhisperModels.Spec("t", "Test", "ggml-test.bin", 1000, 900);

    @Before public void setUp() throws Exception {
        dir = Files.createTempDirectory("wm").toFile();
        body = new byte[1000];
        Arrays.fill(body, (byte) 7);
        body[0] = 'l'; body[1] = 'm'; body[2] = 'g'; body[3] = 'g';
        server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket s = server.accept()) { handle(s); } catch (IOException e) { return; }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    /** A tiny HTTP server: /m serves the model with Range support, /bad serves 100 bytes. */
    private void handle(Socket s) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.ISO_8859_1));
        String request = in.readLine();
        String range = null, line;
        while ((line = in.readLine()) != null && !line.isEmpty())
            if (line.toLowerCase().startsWith("range:")) range = line.substring(6).trim();
        byte[] data = request != null && request.contains("/bad") ? new byte[100] : body;
        int from = 0, code = 200;
        if (range != null && range.startsWith("bytes=")) {
            from = Integer.parseInt(range.substring(6, range.length() - 1));
            code = 206;
        }
        lastStatus.set(code);
        StringBuilder h = new StringBuilder(code == 206 ? "HTTP/1.1 206 Partial Content\r\n" : "HTTP/1.1 200 OK\r\n");
        if (code == 206) h.append("Content-Range: bytes ").append(from).append('-').append(data.length - 1).append('/').append(data.length).append("\r\n");
        h.append("Content-Length: ").append(data.length - from).append("\r\nConnection: close\r\n\r\n");
        OutputStream o = s.getOutputStream();
        o.write(h.toString().getBytes(StandardCharsets.ISO_8859_1));
        o.write(data, from, data.length - from);
        o.flush();
    }

    @After public void tearDown() throws IOException {
        server.close();
        File[] fs = dir.listFiles();
        if (fs != null) for (File f : fs) f.delete();
        dir.delete();
    }

    private String url(String path) { return "http://127.0.0.1:" + server.getLocalPort() + path; }

    @Test public void downloadsAndInstalls() throws Exception {
        WhisperModelStore st = new WhisperModelStore(dir);
        assertFalse(st.isInstalled(spec));
        st.download(spec, url("/m"), null, new AtomicBoolean());
        assertTrue(st.isInstalled(spec));
        assertEquals(1000, st.file(spec).length());
        assertFalse(st.part(spec).exists());
    }

    @Test public void resumesFromAPartialFile() throws Exception {
        WhisperModelStore st = new WhisperModelStore(dir);
        Files.write(st.part(spec).toPath(), Arrays.copyOf(body, 400));
        st.download(spec, url("/m"), null, new AtomicBoolean());
        assertEquals(206, lastStatus.get());
        assertTrue(st.isInstalled(spec));
        assertEquals(1000, st.file(spec).length());
    }

    @Test public void tooSmallDownloadIsDeleted() {
        WhisperModelStore st = new WhisperModelStore(dir);
        try {
            st.download(spec, url("/bad"), null, new AtomicBoolean());
            fail("expected failure");
        } catch (IOException expected) {
            assertFalse(st.part(spec).exists());
            assertFalse(st.file(spec).exists());
        }
    }

    @Test public void cancelKeepsThePartialFileForResume() throws Exception {
        WhisperModelStore st = new WhisperModelStore(dir);
        AtomicBoolean cancel = new AtomicBoolean(true);
        try {
            st.download(spec, url("/m"), null, cancel);
            fail("expected cancel");
        } catch (WhisperModelStore.Cancelled expected) {
            assertFalse(st.isInstalled(spec));
        }
    }

    @Test public void deleteRemovesFiles() throws Exception {
        WhisperModelStore st = new WhisperModelStore(dir);
        st.download(spec, url("/m"), null, new AtomicBoolean());
        st.delete(spec);
        assertFalse(st.file(spec).exists());
    }

    @Test public void resolvePrefersChosenThenAnyInstalled() throws Exception {
        WhisperModelStore st = new WhisperModelStore(dir);
        assertNull(st.resolve("accurate"));
        Files.write(st.file(WhisperModels.FAST).toPath(), new byte[(int) WhisperModels.FAST.minBytes]);
        assertEquals(WhisperModels.FAST, st.resolve("accurate"));
        assertEquals(WhisperModels.FAST, st.resolve("fast"));
    }

    @Test public void contentRangeParsing() {
        assertEquals(1000, WhisperModelStore.totalFromContentRange("bytes 400-999/1000"));
        assertEquals(-1, WhisperModelStore.totalFromContentRange("bytes 0-9/*"));
        assertEquals(-1, WhisperModelStore.totalFromContentRange(null));
    }

    @Test public void modelUrlsPointAtHuggingFace() {
        assertEquals("https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small-q5_1.bin", WhisperModels.ACCURATE.url());
        assertEquals("https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin", WhisperModels.FAST.url());
        assertEquals("accurate", WhisperModels.byId("nonsense").id);
    }
}
