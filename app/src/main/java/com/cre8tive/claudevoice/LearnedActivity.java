package com.cre8tive.claudevoice;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.List;

/** Shows what the app has learned, lets the user switch learning off, delete single items, or forget everything. */
public class LearnedActivity extends Activity {
    private Prefs prefs;
    private LearningStore store;
    private LinearLayout root;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        store = prefs.learningStore();
        ScrollView sv = new ScrollView(this);
        sv.setFitsSystemWindows(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(20), dp(20), dp(20));
        sv.addView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(sv);
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        root.removeAllViews();
        TextView title = text("What I've learned", 24, true);
        root.addView(title);

        Switch sw = new Switch(this);
        sw.setText("Learning");
        sw.setChecked(prefs.learning());
        sw.setPadding(0, dp(12), 0, dp(4));
        sw.setOnCheckedChangeListener((v, on) -> prefs.setLearning(on));
        root.addView(sw);
        root.addView(text("After typing, the app watches that text box for about a minute to learn from your fixes. What it learns is "
                + "stored on this phone; learned words and up to 5 recent messages are sent to Claude with each request. "
                + "Never in password, number or phone fields.", 13, false));

        List<LearningStore.Correction> fixes = store.corrections();
        root.addView(heading("Word fixes (" + fixes.size() + ")"));
        root.addView(text("Used once you have made the same fix twice. Heard -> meant.", 13, false));
        if (fixes.isEmpty()) root.addView(text("Nothing yet. Fix a word Claude typed and it will show up here.", 14, false));
        for (LearningStore.Correction c : fixes) {
            final LearningStore.Correction fix = c;
            String label = c.heard + "  →  " + c.meant + "   ×" + c.count + (c.learned() ? "  (learned)" : "");
            root.addView(row(label, () -> { store.deleteCorrection(fix.heard, fix.meant); render(); }));
        }

        List<LearningStore.Example> ex = store.examples();
        root.addView(heading("Writing examples (" + ex.size() + ")"));
        root.addView(text("Your recent messages. Up to 5 are sent to Claude so it can match how you write: from the app you are in first, then from other apps.", 13, false));
        if (ex.isEmpty()) root.addView(text("Nothing yet. Messages you dictate are saved here after you finish editing them.", 14, false));
        for (LearningStore.Example e : ex) {
            final LearningStore.Example example = e;
            String app = e.app.isEmpty() ? "" : e.app + ": ";
            root.addView(row(app + e.text, () -> { store.deleteExample(example.id); render(); }));
        }

        Button forget = new Button(this);
        forget.setText("Forget everything");
        forget.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage("Delete all learned word fixes and writing examples from this phone?")
                .setPositiveButton("Forget everything", (d, w) -> { store.forgetAll(); render(); })
                .setNegativeButton("Cancel", null)
                .show());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(20);
        root.addView(forget, lp);
    }

    private LinearLayout row(String label, Runnable delete) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = text(label, 14, false);
        t.setPadding(0, dp(6), dp(8), dp(6));
        r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button del = new Button(this);
        del.setText("Delete");
        del.setOnClickListener(v -> delete.run());
        r.addView(del, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return r;
    }

    private TextView heading(String s) {
        TextView t = text(s, 17, true);
        t.setPadding(0, dp(20), 0, dp(2));
        return t;
    }

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
