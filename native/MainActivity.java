package __PACKAGE_ID__;

import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.webkit.WebView;

import org.apache.cordova.*;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;

public class MainActivity extends CordovaActivity
{
    private static final String TAG = "MainActivity";
    private static final String HOOK_ASSET = "www/app-media-hook.js";

    private String mediaHookJs = "";

    @Override
    public void onCreate(Bundle savedInstanceState)
    {
        super.onCreate(savedInstanceState);

        // enable Cordova apps to be started in the background
        Bundle extras = getIntent().getExtras();
        if (extras != null && extras.getBoolean("cdvStartInBackground", false)) {
            moveTaskToBack(true);
        }

        // Create the WebView first so the document-start script is registered
        // BEFORE the first page load. (loadUrl() only calls init() if appView == null.)
        if (appView == null) {
            init();
        }
        mediaHookJs = readAsset(HOOK_ASSET);
        installDocumentStartScript();

        // Set by <content src="..." /> in config.xml
        loadUrl(launchUrl);
    }

    @Override
    protected void onPause()
    {
        // Ask the page to pause its audio BEFORE Cordova pauses the WebView/timers.
        runMediaCommand("pause");
        super.onPause();
    }

    @Override
    protected void onResume()
    {
        super.onResume(); // Cordova resumes WebView + timers first
        runMediaCommand("resume");
    }

    // ------------------------------------------------------------------

    private WebView getWebView() {
        if (appView == null) return null;
        View v = appView.getView();
        return (v instanceof WebView) ? (WebView) v : null;
    }

    /** WebViewCompat.addDocumentStartJavaScript(webView, js, {"*"}) via reflection. */
    private void installDocumentStartScript() {
        WebView wv = getWebView();
        if (wv == null || mediaHookJs.isEmpty()) return;
        try {
            Class<?> feature = Class.forName("androidx.webkit.WebViewFeature");
            Method isSupported = feature.getMethod("isFeatureSupported", String.class);
            boolean supported = (Boolean) isSupported.invoke(null, "DOCUMENT_START_SCRIPT");
            if (!supported) {
                Log.w(TAG, "DOCUMENT_START_SCRIPT not supported; hook will be injected on pause only.");
                return;
            }
            Class<?> compat = Class.forName("androidx.webkit.WebViewCompat");
            Method add = compat.getMethod("addDocumentStartJavaScript", WebView.class, String.class, Set.class);
            add.invoke(null, wv, mediaHookJs, Collections.singleton("*"));
            Log.d(TAG, "Media hook installed at document-start.");
        } catch (Throwable t) {
            Log.w(TAG, "Could not install document-start media hook: " + t);
        }
    }

    /**
     * Runs the hook (idempotent: it returns early if already installed) and then the command.
     * Re-running the hook covers WebViews without DOCUMENT_START_SCRIPT support: DOM
     * <audio>/<video> elements are still found and paused.
     */
    private void runMediaCommand(String cmd) {
        WebView wv = getWebView();
        if (wv == null) return;
        String js = mediaHookJs
                + "\n;try{window.__cdvMedia&&window.__cdvMedia." + cmd + "();}catch(e){}";
        try {
            wv.evaluateJavascript(js, null);
        } catch (Throwable t) {
            Log.w(TAG, "evaluateJavascript failed: " + t);
        }
    }

    private String readAsset(String path) {
        try (InputStream in = getAssets().open(path)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (Exception e) {
            Log.w(TAG, "Media hook asset missing: " + path + " (" + e + ")");
            return "";
        }
    }
}
