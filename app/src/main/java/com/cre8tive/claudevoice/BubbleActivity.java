package com.cre8tive.claudevoice;

import android.content.Intent;
import android.provider.Settings;
import android.view.inputmethod.InputMethodManager;

/** Turning the bubble on, how to use it, and the backup keyboard. */
public class BubbleActivity extends Page {
    static final String RESTRICTED = "If Android says the setting is restricted: open App info, tap ⋮ at the top right, "
            + "choose “Allow restricted settings”, then try again.";

    @Override protected void onResume() {
        super.onResume();
        root.removeAllViews();
        title("Bubble");
        if (bubbleOn()) {
            note("The bubble is on. It shows up whenever you tap into a text box.");
            add(plainButton("Open accessibility settings", this::openBubbleSettings), 12);
        } else {
            note("The bubble is off. Turn it on to get the mic in every text box, with your normal keyboard.");
            add(mainButton("Turn on the bubble", this::openBubbleSettings), 12);
            note(RESTRICTED).setPadding(0, dp(8), 0, 0);
            add(plainButton("Open App info", this::openAppInfo), 10);
        }

        heading("How to use it");
        how("Hold and talk", "Start when it buzzes. Let go and your words are typed.");
        how("Tap for hands-free", "Tap once to start, tap ✓ to finish. Or slide up while holding to lock it.");
        how("Throw it away", "Slide away while holding, or tap ✕.");
        how("Take it back", "Undo puts your exact words in. It stays until you type or leave the box.");
        how("Change some text", "Select it, then say what to do, like “make this more polite”.");
        how("Skip the wait", "Tap the spinner to type your words as spoken.");
        how("Move it", "Drag it. It sticks to the nearest side and stays above the keyboard. Close the keyboard and it shrinks to a sliver.");

        heading("Backup keyboard");
        note("For apps that block the bubble. On it, the AI key turns cleanup off, and becomes ✕ (discard) while you talk.");
        add(plainButton("Turn on the keyboard", () -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))), 12);
        add(plainButton("Switch to the keyboard", () -> ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showInputMethodPicker()), 8);
        toggle("Listen as soon as it opens", null, prefs.autoStart(), prefs::setAutoStart);
    }

    private void how(String what, String detail) {
        add(text(what, 16, true), 14);
        note(detail).setPadding(0, 0, 0, 0);
    }
}
