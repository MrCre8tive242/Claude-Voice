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
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

public class SettingsActivity extends Activity {
    private Prefs prefs;
    private EditText apiKey, style, dictionary;
    private RadioGroup modelGroup;
    private Button btnPermission;
    private CheckBox autoStart, sendContext;
    private Spinner languageSpinner;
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

    @Override protected void onResume() {
        super.onResume();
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

    @Override protected void onPause() { save(); super.onPause(); }

    private void save() {
        String model = modelGroup.getCheckedRadioButtonId() == R.id.modelSonnet ? Prefs.SONNET : Prefs.HAIKU;
        prefs.save(apiKey.getText().toString(), model, style.getText().toString(), dictionary.getText().toString(),
                autoStart.isChecked(), sendContext.isChecked(), LANG_TAGS[languageSpinner.getSelectedItemPosition()]);
    }
}
