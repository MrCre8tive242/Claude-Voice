package com.cre8tive.claudevoice;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

/** Claude (key, model, on or off) and the speech engine (which one, Whisper's model, language). */
public class SpeechActivity extends Page {
    private static final int HAIKU = 1, SONNET = 2, FAST = 3, ACCURATE = 4;
    private EditText apiKey;
    private RadioGroup modelGroup, whisperGroup;
    private boolean engineWasAuto;
    private int shownEngine;
    private Spinner languageSpinner, engineSpinner;
    private TextView whisperStatus;
    private ProgressBar whisperProgress;
    private Button btnWhisperDownload, btnWhisperDelete;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::refreshWhisper;
    private static final String[] ENGINE_NAMES = {"Whisper on this phone (more accurate, free)", "Google (instant, needs internet)"};
    private static final String[] ENGINE_IDS = {WhisperSupport.ENGINE_WHISPER, WhisperSupport.ENGINE_GOOGLE};
    private static final String[] LANG_NAMES = {"Phone default", "English (US)", "English (UK)", "Spanish", "French", "Portuguese", "German"};
    private static final String[] LANG_TAGS = {"", "en-US", "en-GB", "es-ES", "fr-FR", "pt-BR", "de-DE"};

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        title("Voice and AI");

        heading("Claude");
        toggle("Clean up my words with Claude", "Off types exactly what you say and sends nothing to Claude.", prefs.aiOn(), prefs::setAiOn);
        add(text("API key", 16, true), 18);
        apiKey = field(prefs.apiKey(), "sk-ant-...", 1);
        TextView testResult = text("", 15, false);
        add(plainButton("Test API key", () -> {
            save();
            testResult.setText("Testing…");
            new Thread(() -> {
                String msg, err = null;
                try { new ClaudeClient(prefs).test(); msg = "✓ Key works with " + prefs.model(); }
                catch (Exception e) { err = String.valueOf(e.getMessage()); msg = "✗ " + err; }
                prefs.noteClaudeResult(err);
                final String m = msg;
                ui.post(() -> testResult.setText(m));
            }).start();
        }), 10);
        add(testResult, 6);
        add(text("Model", 16, true), 12);
        modelGroup = radios(Prefs.SONNET.equals(prefs.model()) ? SONNET : HAIKU,
                HAIKU, "Haiku 5.5: fastest, cheapest (recommended)", SONNET, "Sonnet 5.5: smarter rewrites, a bit slower");

        heading("Speech engine");
        engineWasAuto = prefs.speechEnginePref().isEmpty();
        // Automatic (nothing picked yet) shows what will really be used.
        String shown = WhisperSupport.chooseEngine(prefs.speechEnginePref(), prefs.whisperModelFile() != null, false);
        shownEngine = WhisperSupport.ENGINE_GOOGLE.equals(shown) ? 1 : 0;
        engineSpinner = choice(ENGINE_NAMES, shownEngine);
        note("Whisper runs on this phone: more accurate, private, and works offline once the model is downloaded. "
                + "Expect about 1 to 3 seconds of waiting after you finish talking. Google is instant but needs internet.");
        add(text("Whisper model", 16, true), 18);
        whisperGroup = radios(WhisperModels.FAST.id.equals(prefs.whisperModelId()) ? FAST : ACCURATE,
                FAST, "Fast (about 57 MB)", ACCURATE, "Accurate (about 181 MB, recommended)");
        whisperStatus = note("");
        whisperProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        whisperProgress.setMax(1000);
        add(whisperProgress, 4);
        btnWhisperDownload = plainButton("", () -> {
            if (WhisperDownload.running()) { WhisperDownload.cancel(); return; }
            // Downloading a model means they want Whisper, unless they picked an engine on purpose before.
            if (engineWasAuto) engineSpinner.setSelection(0);
            save();
            WhisperDownload.start(prefs, selectedModel());
            refreshWhisper();
        });
        add(btnWhisperDownload, 10);
        btnWhisperDelete = plainButton("Delete model", () -> {
            WhisperModels.Spec s = selectedModel();
            if (WhisperDownload.running()) return;
            prefs.modelStore().delete(s);
            toast(s.label + " model deleted");
            refreshWhisper();
        });
        add(btnWhisperDelete, 8);
        note("A one-time download from Hugging Face. Use Wi-Fi if you can. If it stops, tap Download again and it continues where it left off.");
        whisperGroup.setOnCheckedChangeListener((g, id) -> refreshWhisper());

        heading("Speech language");
        int sel = 0;
        for (int i = 0; i < LANG_TAGS.length; i++) if (LANG_TAGS[i].equalsIgnoreCase(prefs.language())) sel = i;
        languageSpinner = choice(LANG_NAMES, sel);
    }

    private RadioGroup radios(int checked, int id1, String one, int id2, String two) {
        RadioGroup g = new RadioGroup(this);
        for (int i = 0; i < 2; i++) {
            RadioButton r = new RadioButton(this);
            r.setId(i == 0 ? id1 : id2);
            r.setText(i == 0 ? one : two);
            r.setTextSize(16);
            r.setTextColor(color(R.color.ink));
            r.setMinHeight(dp(48));
            g.addView(r, new RadioGroup.LayoutParams(MATCH, WRAP));
        }
        g.check(checked);
        add(g, 2);
        return g;
    }

    private WhisperModels.Spec selectedModel() {
        return whisperGroup.getCheckedRadioButtonId() == FAST ? WhisperModels.FAST : WhisperModels.ACCURATE;
    }

    private static String mb(long bytes) { return Math.round(bytes / 1048576.0) + " MB"; }

    private void refreshWhisper() {
        ui.removeCallbacks(poll);
        if (whisperStatus == null) return;
        WhisperModelStore store = prefs.modelStore();
        WhisperModels.Spec s = selectedModel();
        boolean running = WhisperDownload.running();
        String err = WhisperDownload.takeError();
        String fin = WhisperDownload.takeFinished();
        if (!fin.isEmpty()) {
            Toast.makeText(this, WhisperModels.byId(fin).label + " model is ready", Toast.LENGTH_SHORT).show();
        }
        String status;
        if (running) {
            WhisperModels.Spec r = WhisperModels.byId(WhisperDownload.runningId());
            long t = WhisperDownload.total() > 0 ? WhisperDownload.total() : r.approxBytes;
            status = "Downloading " + r.label + " model: " + mb(WhisperDownload.done()) + " of " + mb(t);
            whisperProgress.setVisibility(View.VISIBLE);
            whisperProgress.setProgress((int) Math.min(1000, WhisperDownload.done() * 1000 / Math.max(1, t)));
        } else {
            whisperProgress.setVisibility(View.GONE);
            if (store.isInstalled(s)) status = s.label + " model is on this phone (" + mb(store.file(s).length()) + ").";
            else if (store.partialBytes(s) > 0) status = s.label + " model: " + mb(store.partialBytes(s)) + " of " + s.sizeText() + " downloaded. Tap Download to continue.";
            else status = s.label + " model is not downloaded (" + s.sizeText() + ").";
            if (!err.isEmpty()) status = err + "\n" + status;
        }
        whisperStatus.setText(status);
        btnWhisperDownload.setText(running ? "Pause download" : "Download " + s.label + " model (" + s.sizeText() + ")");
        btnWhisperDownload.setEnabled(running || !store.isInstalled(s));
        btnWhisperDelete.setEnabled(!running && (store.isInstalled(s) || store.partialBytes(s) > 0));
        if (running) ui.postDelayed(poll, 400);
    }

    @Override protected void onResume() {
        super.onResume();
        refreshWhisper();
    }

    @Override protected void onPause() { ui.removeCallbacks(poll); save(); super.onPause(); }

    private void save() {
        prefs.setApiKey(apiKey.getText().toString());
        prefs.setModel(modelGroup.getCheckedRadioButtonId() == SONNET ? Prefs.SONNET : Prefs.HAIKU);
        prefs.setLanguage(LANG_TAGS[languageSpinner.getSelectedItemPosition()]);
        // Only a real choice is saved. Just looking at this screen leaves the engine on automatic.
        int engine = engineSpinner.getSelectedItemPosition();
        if (!engineWasAuto || engine != shownEngine) { prefs.setSpeechEngine(ENGINE_IDS[engine]); engineWasAuto = false; }
        prefs.setWhisperModelId(selectedModel().id);
    }
}
