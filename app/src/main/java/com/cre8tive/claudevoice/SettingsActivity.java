package com.cre8tive.claudevoice;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

public class SettingsActivity extends Activity {
    private Prefs prefs;
    private EditText apiKey, style, dictionary;
    private RadioGroup modelGroup;
    private Button btnPermission;
    private CheckBox autoStart, sendContext, aiOn;
    private boolean engineWasAuto;
    private Spinner languageSpinner, engineSpinner;
    private RadioGroup whisperGroup;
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
        setContentView(R.layout.activity_settings);
        prefs = new Prefs(this);

        apiKey = findViewById(R.id.apiKey);
        style = findViewById(R.id.style);
        dictionary = findViewById(R.id.dictionary);
        modelGroup = findViewById(R.id.modelGroup);
        btnPermission = findViewById(R.id.btnPermission);
        autoStart = findViewById(R.id.autoStart);
        autoStart.setChecked(prefs.autoStart());
        aiOn = findViewById(R.id.aiOn);
        aiOn.setOnClickListener(v -> prefs.setAiOn(aiOn.isChecked()));   // saved at once: the bubble and keyboard change it too
        sendContext = findViewById(R.id.sendContext);
        sendContext.setChecked(prefs.sendContext());
        languageSpinner = findViewById(R.id.language);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, LANG_NAMES);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        languageSpinner.setAdapter(ad);
        String savedLang = prefs.language();
        int sel = 0;
        for (int i = 0; i < LANG_TAGS.length; i++) if (LANG_TAGS[i].equalsIgnoreCase(savedLang)) sel = i;
        languageSpinner.setSelection(sel);
        setupWhisper();
        TextView testResult = findViewById(R.id.testResult);

        apiKey.setText(prefs.apiKey());
        style.setText(prefs.style());
        dictionary.setText(prefs.dictionary());
        modelGroup.check(Prefs.SONNET.equals(prefs.model()) ? R.id.modelSonnet : R.id.modelHaiku);

        btnPermission.setOnClickListener(v -> requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1));
        findViewById(R.id.btnEnable).setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        findViewById(R.id.btnBubble).setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        findViewById(R.id.btnAppInfo).setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()))));
        findViewById(R.id.btnLearned).setOnClickListener(v -> startActivity(new Intent(this, LearnedActivity.class)));
        findViewById(R.id.btnRecent).setOnClickListener(v -> startActivity(new Intent(this, RecentActivity.class)));
        findViewById(R.id.btnPick).setOnClickListener(v ->
                ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showInputMethodPicker());
        findViewById(R.id.btnSave).setOnClickListener(v -> { save(); Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show(); });
        findViewById(R.id.btnTest).setOnClickListener(v -> {
            save();
            testResult.setText("Testing…");
            Handler h = new Handler(Looper.getMainLooper());
            new Thread(() -> {
                String msg;
                try { new ClaudeClient(prefs).test(); msg = "✓ Key works with " + prefs.model(); }
                catch (Exception e) { msg = "✗ " + e.getMessage(); }
                final String m = msg;
                h.post(() -> testResult.setText(m));
            }).start();
        });
    }

    private WhisperModels.Spec selectedModel() {
        return whisperGroup.getCheckedRadioButtonId() == R.id.whisperFast ? WhisperModels.FAST : WhisperModels.ACCURATE;
    }

    private void setupWhisper() {
        engineSpinner = findViewById(R.id.speechEngine);
        engineWasAuto = prefs.speechEnginePref().isEmpty();
        ArrayAdapter<String> ea = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, ENGINE_NAMES);
        ea.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        engineSpinner.setAdapter(ea);
        // Automatic (nothing picked yet) shows what will really be used.
        String shown = WhisperSupport.chooseEngine(prefs.speechEnginePref(), prefs.whisperModelFile() != null, false);
        engineSpinner.setSelection(WhisperSupport.ENGINE_GOOGLE.equals(shown) ? 1 : 0);
        whisperGroup = findViewById(R.id.whisperModelGroup);
        whisperGroup.check(WhisperModels.FAST.id.equals(prefs.whisperModelId()) ? R.id.whisperFast : R.id.whisperAccurate);
        whisperStatus = findViewById(R.id.whisperStatus);
        whisperProgress = findViewById(R.id.whisperProgress);
        btnWhisperDownload = findViewById(R.id.btnWhisperDownload);
        btnWhisperDelete = findViewById(R.id.btnWhisperDelete);
        whisperGroup.setOnCheckedChangeListener((g, id) -> refreshWhisper());
        btnWhisperDownload.setOnClickListener(v -> {
            if (WhisperDownload.running()) { WhisperDownload.cancel(); return; }
            WhisperModels.Spec s = selectedModel();
            // Downloading a model means they want Whisper, unless they picked an engine on purpose before.
            if (engineWasAuto) engineSpinner.setSelection(0);
            save();
            WhisperDownload.start(prefs, s);
            refreshWhisper();
        });
        btnWhisperDelete.setOnClickListener(v -> {
            WhisperModels.Spec s = selectedModel();
            if (WhisperDownload.running()) return;
            prefs.modelStore().delete(s);
            Toast.makeText(this, s.label + " model deleted", Toast.LENGTH_SHORT).show();
            refreshWhisper();
        });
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
        aiOn.setChecked(prefs.aiOn());
        refreshWhisper();
        boolean granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        btnPermission.setText(granted ? "Microphone allowed ✓" : "Allow microphone");
        btnPermission.setEnabled(!granted);
        String enabled = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        boolean bubbleOn = enabled != null && enabled.contains(getPackageName() + "/");
        ((Button) findViewById(R.id.btnBubble)).setText(bubbleOn ? "Floating bubble is on ✓" : "Turn on floating bubble");
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        onResume();
    }

    @Override protected void onPause() { ui.removeCallbacks(poll); save(); super.onPause(); }

    private void save() {
        String model = modelGroup.getCheckedRadioButtonId() == R.id.modelSonnet ? Prefs.SONNET : Prefs.HAIKU;
        prefs.save(apiKey.getText().toString(), model, style.getText().toString(), dictionary.getText().toString(),
                autoStart.isChecked(), sendContext.isChecked(), LANG_TAGS[languageSpinner.getSelectedItemPosition()]);
        prefs.setSpeechEngine(ENGINE_IDS[engineSpinner.getSelectedItemPosition()]);
        prefs.setWhisperModelId(selectedModel().id);
    }
}
