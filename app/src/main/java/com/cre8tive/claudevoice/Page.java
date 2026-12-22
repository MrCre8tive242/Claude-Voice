package com.cre8tive.claudevoice;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.function.Consumer;

/** One screen of the app: a scrolling column, and the few building blocks every screen is made of. */
abstract class Page extends Activity {
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    protected Prefs prefs;
    /** Where the building blocks go. */
    protected LinearLayout root;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        ScrollView sv = new ScrollView(this);
        sv.setFitsSystemWindows(true);
        sv.setFillViewport(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(12), dp(20), dp(32));
        // Text boxes shouldn't grab the keyboard as soon as a screen opens.
        root.setFocusableInTouchMode(true);
        sv.addView(root, new ViewGroup.LayoutParams(MATCH, WRAP));
        setContentView(sv);
    }

    // ---- building blocks ----

    /** The back arrow and the name of the screen. */
    protected void title(String s) {
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back);
        back.setColorFilter(color(R.color.ink));
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        back.setContentDescription("Back");
        back.setBackground(ripple(null, 24));
        back.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(48));
        lp.leftMargin = -dp(12);
        root.addView(back, lp);
        TextView t = text(s, 28, true);
        if (android.os.Build.VERSION.SDK_INT >= 28) t.setAccessibilityHeading(true);
        add(t, 4);
    }

    protected TextView heading(String s) {
        TextView t = text(s, 18, true);
        add(t, 28);
        return t;
    }

    /** Quiet explanatory text. */
    protected TextView note(String s) {
        TextView t = text(s, 14, false);
        t.setTextColor(color(R.color.mute));
        add(t, 6);
        return t;
    }

    protected TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color(R.color.ink));
        t.setLineSpacing(0, 1.12f);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** The main thing to do on a screen or card. */
    protected Button mainButton(String label, Runnable r) { return button(label, R.color.clay, R.color.on_clay, r); }

    protected Button plainButton(String label, Runnable r) {
        Button b = button(label, R.color.card, R.color.ink, r);
        b.setBackground(ripple(box(R.color.card, R.color.line), 14));
        return b;
    }

    /** A button that is only words, for small things such as Copy and Delete. */
    protected Button linkButton(String label, Runnable r) {
        Button b = button(label, R.color.card, R.color.link, r);
        b.setBackground(ripple(null, 14));
        b.setPadding(dp(10), 0, dp(10), 0);
        return b;
    }

    private Button button(String label, int fill, int ink, Runnable r) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(color(ink));
        b.setStateListAnimator(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setPadding(dp(18), 0, dp(18), 0);
        b.setBackground(ripple(box(fill, 0), 14));
        b.setOnClickListener(v -> r.run());
        return b;
    }

    /** A setting that is on or off, saved as soon as it is changed. */
    protected Switch toggle(String label, String about, boolean on, Consumer<Boolean> save) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setTextSize(16);
        s.setTextColor(color(R.color.ink));
        s.setTypeface(Typeface.DEFAULT_BOLD);
        s.setMinHeight(dp(48));
        s.setChecked(on);
        s.setOnCheckedChangeListener((v, now) -> save.accept(now));
        add(s, 14);
        if (about != null) note(about).setPadding(0, 0, dp(56), 0);
        return s;
    }

    /** A line that opens another screen, with a short summary of what is in there. */
    protected TextView link(String label, String value, Class<?> screen) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(56));
        r.setBackground(ripple(null, 0));
        r.addView(text(label, 17, true));
        TextView v = text(value, 15, false);
        v.setTextColor(color(R.color.mute));
        v.setGravity(Gravity.END);
        v.setSingleLine();
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP, 1f);
        lp.leftMargin = dp(16);
        r.addView(v, lp);
        r.setOnClickListener(x -> startActivity(new Intent(this, screen)));
        line();
        root.addView(r, new LinearLayout.LayoutParams(MATCH, WRAP));
        return v;
    }

    protected void line() {
        View v = new View(this);
        v.setBackgroundColor(color(R.color.line));
        root.addView(v, new LinearLayout.LayoutParams(MATCH, Math.max(1, dp(1))));
    }

    protected EditText field(String value, String hint, int minLines) {
        EditText e = new EditText(this);
        e.setInputType(minLines > 1 ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        if (minLines > 1) { e.setMinLines(minLines); e.setGravity(Gravity.TOP | Gravity.START); }
        e.setText(value);
        e.setHint(hint);
        e.setTextSize(16);
        e.setTextColor(color(R.color.ink));
        e.setHintTextColor(color(R.color.mute));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable g = box(R.color.card, R.color.line);
        g.setCornerRadius(dp(14));
        e.setBackground(g);
        add(e, 10);
        return e;
    }

    protected Spinner choice(String[] names, int selected) {
        Spinner s = new Spinner(this);
        ArrayAdapter<String> a = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(a);
        s.setSelection(selected);
        s.setMinimumHeight(dp(48));
        add(s, 4);
        return s;
    }

    /** A filled, rounded column. */
    protected LinearLayout card(int fill) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable g = box(fill, fill == R.color.card ? R.color.line : 0);
        g.setCornerRadius(dp(18));
        c.setBackground(g);
        return c;
    }

    protected void add(View v, int topDp) { add(root, v, topDp); }

    protected void add(LinearLayout to, View v, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.topMargin = dp(topDp);
        to.addView(v, lp);
    }

    private GradientDrawable box(int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color(fill));
        if (stroke != 0) g.setStroke(Math.max(1, dp(1)), color(stroke));
        return g;
    }

    private RippleDrawable ripple(GradientDrawable content, int radiusDp) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFF000000);
        mask.setCornerRadius(dp(radiusDp));
        if (content != null) content.setCornerRadius(dp(radiusDp));
        return new RippleDrawable(ColorStateList.valueOf(0x33808080), content, mask);
    }

    protected int color(int res) { return getColor(res); }
    protected int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    // ---- shared by several screens ----

    protected void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    protected void copy(String s) {
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Claude Voice", s));
        toast("Copied");
    }

    /** "WhatsApp" rather than "com.whatsapp", when Android lets us look it up. */
    protected String appName(String pkg) {
        PackageManager pm = getPackageManager();
        try { return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString(); }
        catch (PackageManager.NameNotFoundException e) { return pkg; }
    }

    protected boolean micAllowed() { return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED; }

    protected boolean bubbleOn() {
        String on = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (on == null) return false;
        ComponentName me = new ComponentName(this, BubbleService.class);
        for (String s : on.split(":")) if (me.equals(ComponentName.unflattenFromString(s))) return true;
        return false;
    }

    protected boolean canHear() { return prefs.whisperModelFile() != null || SpeechRecognizer.isRecognitionAvailable(this); }

    protected void askForMic() { requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1); }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        // After two refusals Android stops asking, so the button would do nothing: open the settings page instead.
        if (results.length > 0 && results[0] != PackageManager.PERMISSION_GRANTED
                && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) openAppInfo();
    }

    protected void openBubbleSettings() { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }

    protected void openAppInfo() {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
    }
}
