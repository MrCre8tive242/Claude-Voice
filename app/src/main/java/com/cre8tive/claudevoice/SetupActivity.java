package com.cre8tive.claudevoice;

import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The guide that opens by itself the first time: microphone, bubble, API key. */
public class SetupActivity extends Page {
    private EditText key;

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    @Override protected void onPause() { saveKey(); super.onPause(); }

    private void saveKey() { if (key != null) prefs.setApiKey(key.getText().toString()); }

    private void render() {
        root.removeAllViews();
        key = null;
        add(text("Set up Claude Voice", 30, true), 12);
        note("Three things, once. Then hold the mic in any app and talk.");
        boolean mic = micAllowed(), bubble = bubbleOn(), hasKey = !prefs.apiKey().isEmpty();

        LinearLayout c = step("1", "Let it hear you", mic, "Only while you hold or tap the mic.");
        if (!mic) add(c, mainButton("Allow microphone", this::askForMic), 12);

        c = step("2", "Turn on the bubble", bubble,
                "This is the mic that shows up in every text box. In the list, choose Claude Voice bubble and switch it on.");
        if (!bubble) {
            add(c, mic ? mainButton("Turn on the bubble", this::openBubbleSettings) : plainButton("Turn on the bubble", this::openBubbleSettings), 12);
            TextView help = text(BubbleActivity.RESTRICTED, 14, false);
            help.setTextColor(color(R.color.mute));
            add(c, help, 10);
            c.addView(linkButton("Open App info", this::openAppInfo), new LinearLayout.LayoutParams(WRAP, WRAP));
        }

        c = step("3", "Add your Claude API key", hasKey,
                "Claude tidies up what you say. Get a key at console.anthropic.com. It stays on this phone and is only sent to Anthropic.");
        if (!hasKey) {
            LinearLayout page = root;
            root = c;   // the field belongs on the card
            key = field("", "sk-ant-...", 1);
            root = page;
            add(c, plainButton("Save key", () -> { saveKey(); render(); }), 10);
        }

        boolean all = mic && bubble && hasKey;
        add(all ? mainButton("Start using it", this::finish) : linkButton("Finish later", this::finish), 20);
    }

    private LinearLayout step(String n, String name, boolean done, String about) {
        LinearLayout c = card(R.color.card);
        TextView t = text((done ? "✓  " : n + "  ") + name, 18, true);
        if (done) t.setTextColor(color(R.color.mute));
        t.setContentDescription(name + (done ? ", done" : ""));
        c.addView(t);
        if (!done) {
            TextView d = text(about, 15, false);
            d.setTextColor(color(R.color.mute));
            add(c, d, 4);
        }
        add(c, 14);
        return c;
    }
}
