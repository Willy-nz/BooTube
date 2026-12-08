package nz.willy.bootube;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONObject;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.webkit.WebViewAssetLoader;

public class MainActivity extends Activity {
    private static final String HOME = "https://appassets.androidplatform.net/index.html";
    private WebView web;
    private volatile boolean grownUp = false;
    private volatile String lastUrl = null;     // the update being installed, for the browser fallback   // true while the grown-up settings are open

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/", new WebViewAssetLoader.AssetsPathHandler(this)).build();
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return loader.shouldInterceptRequest(r.getUrl());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return false; }
        });
        web.addJavascriptInterface(new Bridge(), "BooTubeNative");
        if (b == null) web.loadUrl(HOME); else web.restoreState(b);
        hideBars();
    }

    class Bridge {
        @JavascriptInterface public void parent(boolean on) { grownUp = on; }
        @JavascriptInterface public String version() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
        }
        @JavascriptInterface public void update(String url) {
            // only ever install BooTube's own releases, and only from the grown-up settings
            if (!grownUp || url == null || !url.startsWith("https://github.com/Willy-nz/BooTube/releases/download/")) return;
            lastUrl = url;
            new Thread(() -> download(url)).start();
        }
        @JavascriptInterface public void pin() { runOnUiThread(() -> { try { startLockTask(); } catch (Exception e) { } }); }
    }

    private void tell(String msg) {
        runOnUiThread(() -> web.evaluateJavascript("window.btUpdate&&window.btUpdate(" + JSONObject.quote(msg) + ")", null));
    }

    private void download(String url) {
        try {
            tell("Downloading update…");
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(true);
            long total = c.getContentLengthLong();
            PackageInstaller pi = getPackageManager().getPackageInstaller();
            int id = pi.createSession(new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL));
            PackageInstaller.Session ses = pi.openSession(id);
            try (InputStream in = c.getInputStream(); OutputStream out = ses.openWrite("bootube", 0, -1)) {
                byte[] buf = new byte[65536]; long done = 0; int n, last = -1;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n); done += n;
                    int pct = total > 0 ? (int) (done * 100 / total) : -1;
                    if (pct != last && pct % 10 == 0) { last = pct; tell("Downloading update… " + pct + "%"); }
                }
                ses.fsync(out);
            }
            Intent back = new Intent(this, MainActivity.class).setAction("nz.willy.bootube.INSTALL");
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            ses.commit(PendingIntent.getActivity(this, 1, back, flags).getIntentSender());
            ses.close();
            tell("Downloaded. Android will ask you to confirm.");
        } catch (Exception e) {
            tell("Update failed (" + e.getMessage() + "). Opening the download in your browser instead.");
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception e2) { }
        }
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (!"nz.willy.bootube.INSTALL".equals(i.getAction())) return;
        int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = (Intent) i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) startActivity(confirm);
        } else if (st != PackageInstaller.STATUS_SUCCESS) {
            // Some phones block an app from updating itself. Hand the download to the browser instead.
            tell("This phone won't let BooTube update itself. Opening the download in your browser instead: open the file when it finishes.");
            try { if (lastUrl != null) startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(lastUrl))); }
            catch (Exception e) { tell("Update didn't install: " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)); }
        }
    }

    private void hideBars() {
        web.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }
    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) hideBars(); }
    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }
    @Override protected void onPause() { super.onPause(); web.evaluateJavascript("var v=document.getElementById('vid');if(v)v.pause();", null); }

    // Volume buttons only work while the grown-up settings are open.
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (!grownUp && (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE)) return true;
        return super.dispatchKeyEvent(e);
    }

    // Back never closes the app: it returns to the shows, or steps back out of the Plex sign-in page.
    @Override public void onBackPressed() {
        String u = web.getUrl();
        if (u != null && u.startsWith("https://appassets.androidplatform.net/")) {
            web.evaluateJavascript("window.btBack&&window.btBack()", null);
        } else if (web.canGoBack()) web.goBack();
        else web.loadUrl(HOME);
    }
}
