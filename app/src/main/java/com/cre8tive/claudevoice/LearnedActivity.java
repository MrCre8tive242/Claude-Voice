package com.cre8tive.claudevoice;

import android.app.AlertDialog;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** Shows what the app has learned, lets the user switch learning off, delete single items, or forget everything. */
public class LearnedActivity extends Page {
    private LearningStore store;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = prefs.learningStore();
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        root.removeAllViews();
        title("What I've learned");
        toggle("Learning", "After typing, the app watches that text box for about a minute to learn from your fixes. What it learns is "
                + "stored on this phone; learned words and up to 5 recent messages are sent to Claude with each request. "
                + "Never in password, number or phone fields.", prefs.learning(), prefs::setLearning);

        List<LearningStore.Correction> fixes = store.corrections();
        heading("Word fixes (" + fixes.size() + ")");
        note(fixes.isEmpty() ? "Nothing yet. Fix a word Claude typed and it will show up here."
                : "What was heard, and what you meant. Used once you have made the same fix twice.");
        for (LearningStore.Correction c : fixes)
            row(c.heard + "  →  " + c.meant, c.learned() ? "Learned" : "Fixed once", () -> { store.deleteCorrection(c.heard, c.meant); render(); });

        List<LearningStore.Example> ex = store.examples();
        heading("Writing examples (" + ex.size() + ")");
        note(ex.isEmpty() ? "Nothing yet. Messages you dictate are saved here after you finish editing them."
                : "Your recent messages. Up to 5 are sent to Claude so it can match how you write: from the app you are in first, then from other apps.");
        for (LearningStore.Example e : ex)
            row(e.text, e.app.isEmpty() ? null : appName(e.app), () -> { store.deleteExample(e.id); render(); });

        if (fixes.isEmpty() && ex.isEmpty()) return;
        add(plainButton("Forget everything", () -> new AlertDialog.Builder(this)
                .setMessage("Delete all learned word fixes and writing examples from this phone?")
                .setPositiveButton("Forget everything", (d, w) -> { store.forgetAll(); render(); })
                .setNegativeButton("Cancel", null)
                .show()), 24);
    }

    private void row(String what, String about, Runnable delete) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(text(what, 16, false));
        if (about != null) {
            TextView a = text(about, 14, false);
            a.setTextColor(color(R.color.mute));
            col.addView(a);
        }
        r.addView(col, new LinearLayout.LayoutParams(0, WRAP, 1f));
        r.addView(linkButton("Delete", delete));
        add(r, 10);
    }
}
