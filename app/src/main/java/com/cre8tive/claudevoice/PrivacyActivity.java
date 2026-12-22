package com.cre8tive.claudevoice;

/** What leaves the phone, what stays, and the switches for both. */
public class PrivacyActivity extends Page {
    @Override protected void onResume() {
        super.onResume();
        root.removeAllViews();
        title("Privacy");

        heading("Your voice");
        note(WhisperSupport.ENGINE_WHISPER.equals(prefs.speechEngine())
                ? "Whisper turns it into text on this phone. The recording is never sent anywhere."
                : "Android's speech service turns it into text. That is usually Google, and it may send the audio to them. Whisper keeps it on this phone.");

        heading("What Claude gets");
        note("When cleanup is on: what you said, any text you selected to change, your writing style and your words. "
                + "It goes to Anthropic with your own API key.");
        toggle("Send context to Claude", "Also sends the app's name and up to 300 characters before the cursor, so the text fits what you are writing.",
                prefs.sendContext(), prefs::setSendContext);
        toggle("Learning", "After typing, the app watches that text box for about a minute to learn from your fixes. Learned words and up to 5 recent "
                + "messages, which can come from other apps, are sent to Claude with each request.", prefs.learning(), prefs::setLearning);

        heading("What stays on this phone");
        toggle("Keep recent dictations", "The last " + HistoryStore.MAX + ", so you can copy anything that went missing. Never sent anywhere.",
                prefs.historyOn(), prefs::setHistoryOn);
        note("Your API key is stored privately here and is only sent to Anthropic.").setPadding(0, dp(12), 0, dp(16));
        link("Recent dictations", "See or clear", RecentActivity.class);
        link("What I've learned", "See or forget", LearnedActivity.class);
        line();

        heading("Never");
        note("What you say into password, number and phone boxes is never sent to Claude, kept in Recent, or learned from.");
    }
}
