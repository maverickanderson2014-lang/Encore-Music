package app.encore.player;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.webkit.ScriptHandler;
import androidx.webkit.UserAgentMetadata;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.Set;
import org.json.JSONException;
import org.json.JSONObject;

public final class MainActivity extends Activity {
    private static final String SITE = BuildConfig.SITE, HOST = Uri.parse(SITE).getHost();
    private static final Set<String> RULES = Collections.singleton(SITE);
    private static final int GREY = 0xFF8C8C8C, LINE = 0xFF1E1E1E, PANEL = 0xFF111111;
    private static final int[] WIDTHS = {430, 600, 900};
    private static final String[] WIDTH_NAMES = {"Big", "Medium", "Small"};
    private static final long TRIM_BYTES = 40L << 20;
    private static MainActivity me;

    private SharedPreferences prefs;
    private FrameLayout stage;
    private PlayerWeb web;
    private ScriptHandler script;
    private View progress;
    private LinearLayout bar, searchRow, notice;
    private EditText searchBox;
    private boolean playing, front, failed;

    // ---- commands from the lock screen and headphones ----

    static void send(String what, long arg) {
        MainActivity a = me;
        if (a == null || a.web == null) { PlayService.stop(); return; }
        if (what.equals("play")) a.web.hold(true);
        a.js("cmd('" + what + "'," + arg + ")");
    }

    /** Nothing has played for a while, so the hidden page may sleep. */
    static void rest() {
        MainActivity a = me;
        if (a == null || a.web == null || a.playing) return;
        a.web.hold(false);
        if (!a.front) a.web.onPause();
    }

    private void js(String call) { if (web != null) web.evaluateJavascript("window.__encore&&__encore." + call, null); }

    // ---- screen ----

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        me = this;
        prefs = getSharedPreferences("encore", MODE_PRIVATE);

        LinearLayout root = column();
        root.setBackgroundColor(Color.BLACK);
        stage = new FrameLayout(this);
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(searchRow = searchRow(), new LinearLayout.LayoutParams(-1, dp(56)));
        View line = new View(this);
        line.setBackgroundColor(LINE);
        root.addView(line, new LinearLayout.LayoutParams(-1, 1));
        root.addView(bar = bottomBar(), new LinearLayout.LayoutParams(-1, dp(58)));
        root.setOnApplyWindowInsetsListener((v, in) -> {
            int l, t, r, b;
            boolean keys;
            if (Build.VERSION.SDK_INT >= 30) {
                Insets s = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                keys = in.isVisible(WindowInsets.Type.ime());
                l = s.left; t = s.top; r = s.right; b = s.bottom;
            } else {
                l = in.getSystemWindowInsetLeft(); t = in.getSystemWindowInsetTop();
                r = in.getSystemWindowInsetRight(); b = in.getSystemWindowInsetBottom();
                keys = b > dp(120);
            }
            v.setPadding(l, t, r, b);
            bar.setVisibility(keys ? View.GONE : View.VISIBLE);
            return in;
        });
        setContentView(root);

        if (size(getCacheDir()) > TRIM_BYTES) {
            WebView w = new WebView(this);
            w.clearCache(true);
            w.destroy();
        }
        build();
        if (prefs.getBoolean("started", false)) load("/");
        else welcome();
    }

    private LinearLayout bottomBar() {
        LinearLayout b = new LinearLayout(this);
        tab(b, R.drawable.ic_home, "Home", () -> go("/", "TopNavBar_HomeTab"));
        tab(b, R.drawable.ic_new, "New", () -> go("/new", null));
        tab(b, R.drawable.ic_library, "Library", () -> go("/my/library", "TopNavBar_LibraryTab"));
        tab(b, R.drawable.ic_search, "Search", () -> search(searchRow.getVisibility() != View.VISIBLE));
        tab(b, R.drawable.ic_more, "More", this::more);
        return b;
    }

    private void tab(LinearLayout b, int icon, String name, Runnable tap) {
        LinearLayout t = column();
        t.setGravity(Gravity.CENTER);
        ImageView i = new ImageView(this);
        i.setImageResource(icon);
        t.addView(i, new LinearLayout.LayoutParams(dp(23), dp(23)));
        TextView n = text(name, 11, 0xFFD0D0D0);
        n.setPadding(0, dp(4), 0, 0);
        t.addView(n, new LinearLayout.LayoutParams(-2, -2));
        t.setContentDescription(name);
        press(t, 0, tap);
        b.addView(t, new LinearLayout.LayoutParams(0, -1, 1));
    }

    private LinearLayout searchRow() {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(18), 0, dp(6), 0);
        searchBox = new EditText(this);
        searchBox.setHint("Songs, artists, albums");
        searchBox.setContentDescription("Search music");
        searchBox.setHintTextColor(GREY);
        searchBox.setTextColor(Color.WHITE);
        searchBox.setTextSize(17);
        searchBox.setBackground(null);
        searchBox.setSingleLine(true);
        searchBox.setInputType(InputType.TYPE_CLASS_TEXT);
        searchBox.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchBox.setOnEditorActionListener((v, id, e) -> {
            String q = searchBox.getText().toString().trim();
            if (!q.isEmpty()) go("/search/" + Uri.encode(q), null);
            search(false);
            return true;
        });
        r.addView(searchBox, new LinearLayout.LayoutParams(0, -1, 1));
        ImageView x = new ImageView(this);
        x.setImageResource(R.drawable.ic_close);
        x.setPadding(dp(13), dp(13), dp(13), dp(13));
        x.setContentDescription("Close search");
        press(x, 0, () -> search(false));
        r.addView(x, new LinearLayout.LayoutParams(dp(48), dp(48)));
        r.setVisibility(View.GONE);
        return r;
    }

    private void search(boolean open) {
        InputMethodManager k = getSystemService(InputMethodManager.class);
        searchRow.setVisibility(open ? View.VISIBLE : View.GONE);
        if (open) {
            searchBox.selectAll();
            searchBox.requestFocus();
            searchBox.post(() -> k.showSoftInput(searchBox, 0));
        } else {
            k.hideSoftInputFromWindow(searchBox.getWindowToken(), 0);
            if (web != null) web.requestFocus();
        }
    }

    private void notice(String head, String body, String button, Runnable tap) {
        clearNotice();
        notice = column();
        notice.setBackgroundColor(Color.BLACK);
        notice.setGravity(Gravity.CENTER_VERTICAL);
        notice.setPadding(dp(32), 0, dp(32), dp(24));
        notice.setClickable(true);
        TextView h = text(head, 30, Color.WHITE);
        h.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        notice.addView(h);
        TextView b = text(body, 16, 0xFFBDBDBD);
        b.setLineSpacing(dp(5), 1);
        b.setPadding(0, dp(14), 0, dp(28));
        notice.addView(b);
        TextView go = text(button, 16, Color.BLACK);
        go.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        go.setGravity(Gravity.CENTER);
        press(go, Color.WHITE, tap);
        notice.addView(go, new LinearLayout.LayoutParams(-1, dp(52)));
        stage.addView(notice, new FrameLayout.LayoutParams(-1, -1));
    }

    private void clearNotice() { if (notice != null) { stage.removeView(notice); notice = null; } }

    private void welcome() {
        notice("Encore", "Your Amazon Music in a tiny app.\n\nYou sign in on Amazon's own page, and Encore never reads or saves your password.\n\n"
                + "Keep the Amazon Music app until a song has played here.\n\nEncore isn't made by Amazon.", "Start", () -> {
            prefs.edit().putBoolean("started", true).apply();
            clearNotice();
            load("/");
        });
    }

    // ---- the page ----

    @SuppressLint("SetJavaScriptEnabled")
    private void build() {
        web = new PlayerWeb(this);
        web.setBackgroundColor(Color.BLACK);
        web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setTextZoom(100);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        desktopSite(s);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        if (BuildConfig.STANDIN) WebView.setWebContentsDebuggingEnabled(true);

        web.setWebViewClient(new Client());
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView v, int p) {
                progress.setVisibility(p < 100 ? View.VISIBLE : View.GONE);
                progress.setScaleX(p / 100f);
            }
            @Override public void onPermissionRequest(PermissionRequest r) {
                // Amazon's songs are copy protected. This lets its own player use Android's own protection.
                boolean ok = HOST.equals(r.getOrigin().getHost())
                        && Arrays.asList(r.getResources()).contains(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID);
                if (ok) r.grant(new String[]{PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID});
                else r.deny();
            }
        });
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(web, "encoreNative", RULES, (v, m, origin, main, reply) -> {
                if (main && m.getData() != null) hear(m.getData());
            });
        }
        addScript();

        stage.addView(web, 0, new FrameLayout.LayoutParams(-1, -1));
        progress = new View(this);
        progress.setBackgroundColor(Color.WHITE);
        progress.setPivotX(0);
        progress.setVisibility(View.GONE);
        stage.addView(progress, 1, new FrameLayout.LayoutParams(-1, dp(2)));
    }

    /** The same choice as "Desktop site" in Chrome, because Amazon sends phone browsers to its big app. */
    private void desktopSite(WebSettings s) {
        PackageInfo p = WebView.getCurrentWebViewPackage();
        String full = p == null || p.versionName == null ? "140.0.0.0" : p.versionName;
        String major = full.split("\\.")[0];
        s.setUserAgentString("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/" + major + ".0.0.0 Safari/537.36");
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            WebSettingsCompat.setUserAgentMetadata(s, new UserAgentMetadata.Builder()
                    .setBrandVersionList(Arrays.asList(
                            new UserAgentMetadata.BrandVersion.Builder().setBrand("Chromium").setMajorVersion(major).setFullVersion(full).build(),
                            new UserAgentMetadata.BrandVersion.Builder().setBrand("Not_A Brand").setMajorVersion("24").setFullVersion("24.0.0.0").build()))
                    .setFullVersion(full).setPlatform("Linux").setMobile(false).build());
        }
    }

    private void addScript() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return;
        if (script != null) script.remove();
        script = WebViewCompat.addDocumentStartJavaScript(web,
                asset("encore.js").replace("/*WIDTH*/600", String.valueOf(width())), RULES);
    }

    private int width() { return prefs.getInt("width", WIDTHS[1]); }

    private String asset(String name) {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            return out.toString("UTF-8");
        } catch (IOException e) { throw new IllegalStateException(e); }
    }

    private void load(String path) { failed = false; web.loadUrl(SITE + path); }

    private boolean onMusic() {
        String u = web.getUrl();
        return !failed && u != null && HOST.equals(Uri.parse(u).getHost());
    }

    private void go(String path, String tab) {
        if (notice != null) {
            if (!prefs.getBoolean("started", false)) return;
            clearNotice();
        }
        if (!onMusic()) { load(path); return; }
        js("go(" + JSONObject.quote(path) + "," + (tab == null ? "null" : JSONObject.quote(tab)) + ")");
    }

    private void hear(String data) {
        try {
            JSONObject o = new JSONObject(data);
            if (BuildConfig.STANDIN) Log.i("ENCORE", data);
            switch (o.optString("t")) {
                case "state":
                    Now n = Now.from(o);
                    playing = n.playing;
                    if (playing) web.hold(true);
                    PlayService.update(this, n);
                    break;
                case "stuck":
                    String path = o.optString("path");
                    if (!path.startsWith("/")) break;
                    if (!playing) load(path);
                    else new AlertDialog.Builder(this)
                            .setMessage("Opening this page stops the song that's playing.")
                            .setPositiveButton("Open it", (d, w) -> load(path))
                            .setNegativeButton("Keep playing", null).show();
                    break;
                case "check": checked(o); break;
            }
        } catch (JSONException e) { /* not ours */ }
    }

    private final class Client extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            if (!r.isForMainFrame()) return false;
            Uri u = r.getUrl();
            String h = u.getHost(), k = u.getScheme();
            if ("https".equals(k) && h != null && (h.equals(HOST) || h.equals("amazon.com") || h.endsWith(".amazon.com"))) return false;
            if (("https".equals(k) || "http".equals(k)) && r.hasGesture()) {
                try { startActivity(new Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE)); }
                catch (ActivityNotFoundException e) { toast("No browser found"); }
            }
            return true; // anything else is a try at opening another app
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
            if (!BuildConfig.STANDIN) return null;
            // Test build: only the stand-in page, never the internet
            boolean page = HOST.equals(r.getUrl().getHost()) && r.isForMainFrame();
            try {
                return new WebResourceResponse("text/html", "utf-8", page ? 200 : 404, page ? "OK" : "Not found",
                        Collections.emptyMap(), page ? getAssets().open("site.html") : new java.io.ByteArrayInputStream(new byte[0]));
            } catch (IOException e) { return null; }
        }

        @Override public void onPageStarted(WebView v, String url, Bitmap i) {
            playing = false;
            if (script == null && HOST.equals(Uri.parse(url).getHost())) // older phones without the early hook
                v.evaluateJavascript(asset("encore.js").replace("/*WIDTH*/600", String.valueOf(width())), null);
        }

        @Override public void onPageFinished(WebView v, String url) { CookieManager.getInstance().flush(); }

        @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
            if (!r.isForMainFrame()) return;
            failed = true;
            notice("No connection", "Amazon Music didn't open. Check your internet, then try again.", "Try again",
                    () -> { clearNotice(); load("/"); });
        }

        @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
            stage.removeView(v);
            stage.removeView(progress);
            v.destroy();
            script = null;
            playing = false;
            PlayService.stop();
            build();
            notice("The player closed", "Android needed the memory. Your sign-in is still saved.", "Open again",
                    () -> { clearNotice(); load("/"); });
            return true;
        }
    }

    // ---- More ----

    private void more() {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout c = column();
        c.setBackgroundColor(PANEL);
        c.setPadding(dp(22), dp(20), dp(22), dp(20));

        c.addView(text("Page size", 13, GREY));
        LinearLayout sizes = new LinearLayout(this);
        sizes.setPadding(0, dp(10), 0, dp(12));
        for (int i = 0; i < WIDTHS.length; i++) {
            int w = WIDTHS[i];
            boolean on = w == width();
            TextView t = text(WIDTH_NAMES[i], 15, on ? Color.BLACK : Color.WHITE);
            t.setGravity(Gravity.CENTER);
            press(t, on ? Color.WHITE : 0xFF222222, () -> { d.dismiss(); resize(w); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(44), 1);
            p.setMarginEnd(i < 2 ? dp(8) : 0);
            sizes.addView(t, p);
        }
        c.addView(sizes);
        row(c, "Check the player", () -> {
            d.dismiss();
            if (onMusic()) js("check()"); else toast("Open Amazon Music first");
        });
        row(c, "Reload the page", () -> { d.dismiss(); clearNotice(); failed = false; if (web.getUrl() == null) load("/"); else web.reload(); });
        row(c, "Clear saved pictures (" + (size(getCacheDir()) >> 20) + " MB)", () -> { d.dismiss(); web.clearCache(true); toast("Cleared"); });
        row(c, "Sign out", () -> { d.dismiss(); signOut(); });
        TextView v = text("Encore " + BuildConfig.VERSION_NAME + "   Not made by Amazon", 12, 0xFF6A6A6A);
        v.setPadding(0, dp(14), 0, 0);
        c.addView(v);

        d.setContentView(c);
        Window w = d.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(PANEL));
        w.setLayout(-1, -2);
        w.setGravity(Gravity.BOTTOM);
        d.show();
    }

    private void row(LinearLayout c, String name, Runnable tap) {
        TextView t = text(name, 17, Color.WHITE);
        t.setGravity(Gravity.CENTER_VERTICAL);
        press(t, 0, tap);
        c.addView(t, new LinearLayout.LayoutParams(-1, dp(52)));
    }

    private void resize(int w) {
        prefs.edit().putInt("width", w).apply();
        addScript();
        if (playing) js("width(" + w + ")");
        else if (web.getUrl() != null) web.reload();
    }

    private void signOut() {
        new AlertDialog.Builder(this)
                .setMessage("Sign out of Amazon in Encore? Your music and your other apps stay as they are.")
                .setPositiveButton("Sign out", (d, w) -> {
                    PlayService.stop();
                    web.stopLoading();
                    WebStorage.getInstance().deleteAllData();
                    web.clearCache(true);
                    CookieManager.getInstance().removeAllCookies(ok -> { CookieManager.getInstance().flush(); load("/"); });
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void checked(JSONObject o) {
        PackageInfo p = WebView.getCurrentWebViewPackage();
        int best = o.optInt("best"), err = o.optInt("err");
        String b = "Protected songs: " + (o.optBoolean("drm") ? "ready" : "not available (" + o.optString("why") + ")")
                + "\nSigned in: " + (o.optBoolean("signed") ? "yes" : "not seen")
                + "\nPlayer bar: " + (o.optBoolean("bar") ? "found" : "not seen")
                + "\nLongest play: " + best + " seconds"
                + "\nPlayer error: " + (err == 0 ? "none" : "code " + err)
                + "\nPage width: " + o.optInt("width")
                + "\nWeb engine: " + (p == null ? "unknown" : p.versionName);
        new AlertDialog.Builder(this).setTitle("Player check").setMessage(b).setPositiveButton("Done", null).show();
    }

    // ---- life ----

    @Override protected void onStart() { super.onStart(); front = true; if (web != null) web.onResume(); }

    @Override protected void onStop() {
        front = false;
        CookieManager.getInstance().flush();
        if (!playing && web != null) { web.hold(false); web.onPause(); }
        super.onStop();
    }

    @Override public void onBackPressed() {
        if (searchRow.getVisibility() == View.VISIBLE) search(false);
        else if (web.canGoBack() && notice == null) web.goBack();
        else moveTaskToBack(true);
    }

    @Override protected void onDestroy() {
        PlayService.stop();
        if (me == this) me = null;
        if (web != null) { stage.removeView(web); web.destroy(); web = null; }
        super.onDestroy();
    }

    // ---- small helpers ----

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private void press(View v, int fill, Runnable tap) {
        GradientDrawable g = new GradientDrawable(), mask = new GradientDrawable();
        g.setColor(fill);
        mask.setColor(Color.WHITE);
        g.setCornerRadius(dp(12));
        mask.setCornerRadius(dp(12));
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40808080), g, mask));
        v.setClickable(true);
        v.setFocusable(true);
        v.setOnClickListener(x -> tap.run());
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private static long size(File f) {
        File[] in = f.listFiles();
        if (in == null) return f.length();
        long n = 0;
        for (File x : in) n += size(x);
        return n;
    }
}
