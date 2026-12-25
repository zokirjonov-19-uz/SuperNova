package org.telegram.ui.supernova;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.MutableContextWrapper;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

public class ReelsWebViewManager {

    private static final String REELS_URL = "https://www.instagram.com/reels/";
    private static final String LOGIN_URL = "https://www.instagram.com/accounts/login/?next=%2Freels%2F";
    private static final String MOBILE_CHROME_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

    private static volatile ReelsWebViewManager instance;
    private MutableContextWrapper contextWrapper;
    private WebView webView;
    private boolean loadedInitialUrl = false;
    private boolean muted = false;

    public static ReelsWebViewManager getInstance() {
        if (instance == null) {
            synchronized (ReelsWebViewManager.class) {
                if (instance == null) {
                    instance = new ReelsWebViewManager();
                }
            }
        }
        return instance;
    }

    @SuppressLint("SetJavaScriptEnabled")
    public WebView getOrCreateWebView(Context context) {
        if (webView == null) {
            contextWrapper = new MutableContextWrapper(
                    ApplicationLoader.applicationContext != null ? ApplicationLoader.applicationContext : context.getApplicationContext()
            );
            webView = new WebView(contextWrapper);
            webView.setBackgroundColor(Color.BLACK);
            webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
            webView.setVerticalScrollBarEnabled(false);
            webView.setHorizontalScrollBarEnabled(false);

            WebSettings s = webView.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setDatabaseEnabled(true);
            s.setMediaPlaybackRequiresUserGesture(false);
            s.setUseWideViewPort(true);
            s.setLoadWithOverviewMode(true);
            s.setSupportMultipleWindows(false);
            s.setCacheMode(WebSettings.LOAD_DEFAULT);
            s.setUserAgentString(MOBILE_CHROME_UA);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
            }

            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                cm.setAcceptThirdPartyCookies(webView, true);
            }

            webView.setWebChromeClient(new WebChromeClient());
            webView.setWebViewClient(new WebViewClient() {
                @Override
                public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    Uri uri = request.getUrl();
                    if (uri == null) return false;
                    String scheme = uri.getScheme();
                    if ("intent".equalsIgnoreCase(scheme) || "instagram".equalsIgnoreCase(scheme) || "market".equalsIgnoreCase(scheme) || "fb".equalsIgnoreCase(scheme)) {
                        return true;
                    }
                    String host = uri.getHost() != null ? uri.getHost().toLowerCase() : "";
                    if (host.contains("instagram.com")
                            || host.contains("facebook.com")
                            || host.contains("meta.com")
                            || host.contains("fbcdn.net")
                            || host.contains("cdninstagram.com")
                            || host.contains("accounts.google.com")) {
                        return false;
                    }
                    return true;
                }

                @Override
                public void onPageFinished(WebView view, String url) {
                    super.onPageFinished(view, url);
                    CookieManager.getInstance().flush();
                    dismissAppUpsells(view);
                }
            });
        }
        if (context != null && contextWrapper != null) {
            contextWrapper.setBaseContext(context);
        }
        if (!loadedInitialUrl) {
            loadedInitialUrl = true;
            webView.loadUrl(REELS_URL);
        }
        return webView;
    }

    public void preload() {
        AndroidUtilities.runOnUIThread(() -> {
            try {
                if (ApplicationLoader.applicationContext != null) {
                    WebView wv = getOrCreateWebView(ApplicationLoader.applicationContext);
                    wv.onPause();
                }
            } catch (Exception e) {
                FileLog.e("Reels preload error", e);
            }
        });
    }

    public void detachFromParent() {
        if (webView != null && webView.getParent() instanceof ViewGroup) {
            ((ViewGroup) webView.getParent()).removeView(webView);
        }
    }

    public void pauseAudio() {
        if (webView == null) return;
        try {
            webView.evaluateJavascript(
                    "(function(){document.querySelectorAll('video,audio').forEach(function(v){try{v.pause();}catch(e){}});})();",
                    null
            );
            webView.onPause();
            CookieManager.getInstance().flush();
        } catch (Exception e) {
            FileLog.e("Reels pauseAudio error", e);
        }
    }

    public void resumeAudio() {
        if (webView == null) return;
        try {
            webView.onResume();
            dismissAppUpsells(webView);
        } catch (Exception e) {
            FileLog.e("Reels resumeAudio error", e);
        }
    }

    public void openLogin() {
        if (webView == null) {
            preload();
        }
        if (webView != null) {
            webView.loadUrl(LOGIN_URL);
        }
    }

    public boolean isLoggedIn() {
        try {
            String cookies = CookieManager.getInstance().getCookie("https://www.instagram.com");
            return cookies != null && cookies.contains("sessionid=");
        } catch (Exception e) {
            return false;
        }
    }

    public void reload() {
        if (webView == null) {
            preload();
            return;
        }
        webView.loadUrl(REELS_URL);
    }

    public void clearSession() {
        try {
            CookieManager.getInstance().removeAllCookies(null);
            CookieManager.getInstance().flush();
            if (webView != null) {
                webView.clearCache(true);
                webView.clearHistory();
                webView.loadUrl(REELS_URL);
            }
        } catch (Exception e) {
            FileLog.e("Reels clearSession error", e);
        }
    }

    public boolean toggleMute() {
        muted = !muted;
        if (webView != null) {
            webView.evaluateJavascript(
                    "(function(){document.querySelectorAll('video,audio').forEach(function(v){try{v.muted=" + muted + ";}catch(e){}});})();",
                    null
            );
        }
        return muted;
    }

    public boolean isMuted() {
        return muted;
    }

    public boolean goBackIfPossible() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return true;
        }
        return false;
    }

    private void dismissAppUpsells(WebView view) {
        String js = "(function(){" +
                "function clean(){" +
                "  if (location.pathname.indexOf('/accounts/login') >= 0) return;" +
                "  document.body.style.background='#000';" +
                "  var btns=document.querySelectorAll('a,button,div[role=\"button\"],div[role=\"banner\"]');" +
                "  btns.forEach(function(el){" +
                "    var t=(el.innerText||'').trim().toLowerCase();" +
                "    if(t==='open app'||t==='open in app'||t==='use the app'||t==='get the app'||t==='open instagram'){" +
                "      var hdr=el.closest('header')||el.closest('nav')||el.parentElement;" +
                "      if(hdr && hdr.getBoundingClientRect().height < 95 && hdr.getBoundingClientRect().top < 95){ hdr.style.display='none'; }" +
                "      else { el.style.display='none'; }" +
                "    }" +
                "  });" +
                "}" +
                "clean();" +
                "if(!window.__snReelsObs){" +
                "  window.__snReelsObs=new MutationObserver(clean);" +
                "  window.__snReelsObs.observe(document.documentElement,{childList:true,subtree:true});" +
                "}" +
                "})();";
        view.evaluateJavascript(js, null);
    }
}
