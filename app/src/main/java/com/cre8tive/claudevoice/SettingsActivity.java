package com.cre8tive.claudevoice;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The home screen: is everything working, a place to try it, and the way to everything else. */
public class SettingsActivity extends Page {
    private LinearLayout status;
    private TextView recent, words, style, bubble, voice;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        add(text("Claude Voice", 30, true), 12);

        status = card(R.color.status_card);
        add(status, 16);

        LinearLayout box = card(R.color.clay);
        TextView t = text("Try it", 17, true);
        t.setTextColor(color(R.color.on_clay));
        box.addView(t);
        EditText tryIt = new EditText(this);
        tryIt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        tryIt.setHint("Tap here, then hold the mic and say something");
        tryIt.setTextSize(16);
        tryIt.setMinLines(2);
        tryIt.setGravity(android.view.Gravity.TOP);
        tryIt.setPadding(0, dp(6), 0, 0);
        tryIt.setBackground(null);
        tryIt.setTextColor(color(R.color.on_clay));
        tryIt.setHintTextColor(color(R.color.on_clay));
        tryIt.setHighlightColor(0x66FFFFFF);
        box.addView(tryIt, new LinearLayout.LayoutParams(MATCH, WRAP));
        box.setOnClickListener(v -> {
            tryIt.requestFocus();
            ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(tryIt, 0);
        });
        add(box, 12);

        add(new TextView(this), 0);
        recent = link("Recent dictations", "", RecentActivity.class);
        words = link("My words", "", WordsActivity.class);
        style = link("Writing style", "", StyleActivity.class);
        bubble = link("Bubble", "", BubbleActivity.class);
        voice = link("Voice and AI", "", SpeechActivity.class);
        link("Privacy", "What gets sent", PrivacyActivity.class);
    }

    @Override protected void onResume() {
        super.onResume();
        Readiness r = Readiness.of(micAllowed(), bubbleOn(), canHear(), prefs.aiOn(), !prefs.apiKey().isEmpty(), prefs.claudeProblem());
        if (!prefs.setupSeen()) {
            prefs.setSetupSeen();
            if (r.fix != Readiness.Fix.NONE) { startActivity(new Intent(this, SetupActivity.class)); return; }
        }
        showStatus(r);

        int kept = prefs.history().list().size();
        recent.setText(kept == 0 ? "Copy or retype" : kept + " kept");
        int n = prefs.learnedWords().size();
        for (String w : prefs.dictionary().split("[,\\n]")) if (!w.trim().isEmpty()) n++;
        words.setText(n == 0 ? "Names to spell right" : n + " saved");
        style.setText(prefs.style().trim().isEmpty() ? "How you like to write" : prefs.style().trim().replace('\n', ' '));
        bubble.setText(bubbleOn() ? "On" : "Off");
        String engine = WhisperSupport.ENGINE_WHISPER.equals(prefs.speechEngine()) ? "Whisper" : "Google";
        voice.setText(engine + (prefs.aiOn() ? Prefs.SONNET.equals(prefs.model()) ? ", Sonnet" : ", Haiku" : ", AI off"));
    }

    private void showStatus(Readiness r) {
        status.removeAllViews();
        TextView t = text(r.title, 20, true);
        t.setTextColor(color(R.color.on_status));
        status.addView(t);
        TextView d = text(r.detail, 15, false);
        d.setTextColor(color(R.color.on_status_mute));
        add(status, d, 2);
        if (r.button == null) return;
        add(status, mainButton(r.button, () -> fix(r.fix)), 14);
        if (r.fix == Readiness.Fix.BUBBLE) {   // sideloaded apps hit this on Android 13 and newer
            TextView help = linkButton("Android says it's restricted?", () -> startActivity(new Intent(this, BubbleActivity.class)));
            help.setTextColor(0xFFF0A288);
            add(status, help, 2);
        }
    }

    private void fix(Readiness.Fix f) {
        if (f == Readiness.Fix.MIC) askForMic();
        else if (f == Readiness.Fix.BUBBLE) openBubbleSettings();
        else startActivity(new Intent(this, SpeechActivity.class));
    }
}
