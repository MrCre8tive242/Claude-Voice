package com.cre8tive.claudevoice;

import android.os.Bundle;
import android.widget.EditText;
import android.widget.TextView;

/** Names and words to always spell right. */
public class WordsActivity extends Page {
    private EditText words;
    private TextView learned;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        title("My words");
        note("Names, places and terms to always spell right. Put a comma between them.");
        words = field(prefs.dictionary(), "e.g. Siobhan, Nassau, Junkanoo", 4);
        add(text("", 8, false), 0);
        learned = link("What I've learned", "", LearnedActivity.class);
        line();
        note("Fix the same word twice after dictating and it is added for you.");
    }

    @Override protected void onResume() {
        super.onResume();
        int n = prefs.learningStore().corrections().size();
        learned.setText(!prefs.learning() ? "Off" : n == 1 ? "1 fix" : n + " fixes");
    }

    @Override protected void onPause() { prefs.setDictionary(words.getText().toString()); super.onPause(); }
}
