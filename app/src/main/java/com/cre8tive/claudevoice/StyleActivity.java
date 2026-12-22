package com.cre8tive.claudevoice;

import android.os.Bundle;
import android.widget.EditText;
import android.widget.TextView;

/** How Claude should write for you. */
public class StyleActivity extends Page {
    private EditText style;
    private TextView learned;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        title("Writing style");
        note("Tell Claude how you like your messages to sound. Leave it empty to just tidy up what you say.");
        style = field(prefs.style(), "e.g. Casual and short in chats, professional in email. British spelling.", 5);
        add(text("", 8, false), 0);
        learned = link("Learned from your messages", "", LearnedActivity.class);
        line();
    }

    @Override protected void onResume() {
        super.onResume();
        int n = prefs.learningStore().examples().size();
        learned.setText(!prefs.learning() ? "Off" : n == 1 ? "1 example" : n + " examples");
    }

    @Override protected void onPause() { prefs.setStyle(style.getText().toString()); super.onPause(); }
}
