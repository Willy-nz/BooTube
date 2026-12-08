package nz.willy.bootube;

import android.app.Activity;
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
    private volatile boolean grownUp = false;   // true while the grown-up settings are open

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
        @JavascriptInterface public void pin() { runOnUiThread(() -> { try { startLockTask(); } catch (Exception e) { } }); }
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
            web.evaluateJavascript("if(document.getElementById('player').classList.contains('on'))document.getElementById('back').click();", null);
        } else if (web.canGoBack()) web.goBack();
        else web.loadUrl(HOME);
    }
}
