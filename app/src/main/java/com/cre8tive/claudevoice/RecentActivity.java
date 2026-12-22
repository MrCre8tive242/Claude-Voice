package com.cre8tive.claudevoice;

import android.app.AlertDialog;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** The last dictations: copy one again, delete one, or clear them all. Nothing here leaves the phone. */
public class RecentActivity extends Page {
    private HistoryStore store;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = prefs.history();
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        root.removeAllViews();
        title("Recent dictations");
        toggle("Keep recent dictations", "The last " + HistoryStore.MAX + ", kept only on this phone. Discarded dictations and anything said into "
                + "password, number or phone fields are never kept. Turning this off keeps what is already here until you clear it.",
                prefs.historyOn(), prefs::setHistoryOn);

        List<HistoryStore.Entry> all = store.list();
        if (all.isEmpty()) {
            add(text("Nothing yet. What you dictate will show up here.", 16, false), 28);
            return;
        }
        for (HistoryStore.Entry e : all) addEntry(e);
        add(plainButton("Clear all", () -> new AlertDialog.Builder(this)
                .setMessage("Delete all recent dictations from this phone?")
                .setPositiveButton("Clear all", (d, w) -> { store.clear(); render(); })
                .setNegativeButton("Cancel", null)
                .show()), 24);
    }

    private void addEntry(HistoryStore.Entry e) {
        CharSequence when = DateUtils.getRelativeTimeSpanString(e.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS);
        TextView head = text(e.app.isEmpty() ? when.toString() : appName(e.app) + " · " + when, 14, true);
        head.setTextColor(color(R.color.mute));
        LinearLayout card = card(R.color.card);
        card.setPadding(dp(16), dp(14), dp(16), dp(4));
        card.addView(head);
        TextView body = text(e.text, 16, false);
        body.setTextIsSelectable(true);
        add(card, body, 4);

        LinearLayout row = new LinearLayout(this);
        row.addView(linkButton("Copy", () -> copy(e.text)));
        if (!e.raw.equals(e.text)) row.addView(linkButton("Copy exact words", () -> copy(e.raw)));
        row.addView(linkButton("Delete", () -> { store.delete(e.id); render(); }));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.leftMargin = -dp(10);
        card.addView(row, lp);
        add(card, 12);
    }
}
