package com.cre8tive.claudevoice;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** The last dictations: copy one again, delete one, or clear them all. Nothing here leaves the phone. */
public class RecentActivity extends Activity {
    private Prefs prefs;
    private HistoryStore store;
    private LinearLayout root;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        store = prefs.history();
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
        root.addView(text("Recent dictations", 24, true));

        Switch sw = new Switch(this);
        sw.setText("Keep recent dictations");
        sw.setChecked(prefs.historyOn());
        sw.setPadding(0, dp(12), 0, dp(4));
        sw.setOnCheckedChangeListener((v, on) -> prefs.setHistoryOn(on));
        root.addView(sw);
        root.addView(text("The last " + HistoryStore.MAX + ", kept only on this phone. Discarded dictations and anything said into "
                + "password, number or phone fields are never kept. Turning this off keeps what is already here until you clear it.", 13, false));

        List<HistoryStore.Entry> all = store.list();
        if (all.isEmpty()) {
            TextView none = text("Nothing yet. What you dictate will show up here.", 15, false);
            none.setPadding(0, dp(24), 0, 0);
            root.addView(none);
            return;
        }
        for (HistoryStore.Entry e : all) addEntry(e);

        Button clear = new Button(this);
        clear.setText("Clear all");
        clear.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage("Delete all recent dictations from this phone?")
                .setPositiveButton("Clear all", (d, w) -> { store.clear(); render(); })
                .setNegativeButton("Cancel", null)
                .show());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(24);
        root.addView(clear, lp);
    }

    private void addEntry(HistoryStore.Entry e) {
        CharSequence when = DateUtils.getRelativeTimeSpanString(e.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS);
        TextView head = text(e.app.isEmpty() ? when.toString() : appName(e.app) + " · " + when, 13, true);
        head.setPadding(0, dp(20), 0, dp(2));
        root.addView(head);
        TextView body = text(e.text, 16, false);
        body.setTextIsSelectable(true);
        root.addView(body);

        LinearLayout row = new LinearLayout(this);
        row.addView(button("Copy", () -> copy(e.text)));
        if (!e.raw.equals(e.text)) row.addView(button("Copy exact words", () -> copy(e.raw)));
        row.addView(button("Delete", () -> { store.delete(e.id); render(); }));
        root.addView(row);
    }

    private Button button(String label, Runnable r) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(v -> r.run());
        return b;
    }

    private void copy(String s) {
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Claude Voice", s));
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
    }

    /** "WhatsApp" rather than "com.whatsapp", when Android lets us look it up. */
    private String appName(String pkg) {
        PackageManager pm = getPackageManager();
        try { return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString(); }
        catch (PackageManager.NameNotFoundException e) { return pkg; }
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
