package org.telegram.ui.supernova;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.MutableContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

public class ReelsWebViewManager {

    private static final String REELS_URL = "https://www.instagram.com/reels/";
    private static final String FEED_URL = "https://www.instagram.com/";
    private static final String EXPLORE_URL = "https://www.instagram.com/explore/";
    private static final String DIRECT_URL = "https://www.instagram.com/direct/inbox/";
    private static final String LOGIN_URL = "https://www.instagram.com/accounts/login/?next=%2Freels%2F";
    public static final String MOBILE_CHROME_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

    public interface ReelsFeedListener {
        void onReelsUpdated(List<ReelItem> allReels, int addedCount);
        void onRequestWebViewMode(boolean showBackToReelsPill);
        void onRequestNativeMode();
        void onAudioControlChanged(boolean paused);
    }

    private static volatile ReelsWebViewManager instance;
    private MutableContextWrapper contextWrapper;
    private WebView webView;
    private Bitmap blackPosterBitmap;
    private boolean loadedOnce = false;
    private boolean muted = false;
    private volatile boolean nativeModeActive = false;

    private final List<ReelItem> capturedReels = new ArrayList<>();
    private final Set<String> seenKeys = new HashSet<>();
    private final CopyOnWriteArrayList<ReelsFeedListener> listeners = new CopyOnWriteArrayList<>();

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

    private ReelsWebViewManager() {}

    public void addListener(ReelsFeedListener listener) {
        if (listener != null) {
            listeners.addIfAbsent(listener);
        }
    }

    public void removeListener(ReelsFeedListener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    public synchronized List<ReelItem> getCapturedReelsSnapshot() {
        return new ArrayList<>(capturedReels);
    }

    public synchronized int getCapturedReelsCount() {
        return capturedReels.size();
    }

    public void setNativeModeActive(boolean active) {
        nativeModeActive = active;
        if (webView != null) {
            AndroidUtilities.runOnUIThread(() -> {
                if (webView == null) return;
                try {
                    if (active) {
                        webView.evaluateJavascript(
                                "(function(){window.__snNativeMode=true;document.querySelectorAll('video,audio').forEach(function(v){try{v.muted=true;v.pause();}catch(e){}});})();",
                                null
                        );
                    } else {
                        webView.evaluateJavascript("(function(){window.__snNativeMode=false;})();", null);
                    }
                } catch (Exception ignore) {
                }
            });
        }
    }

    public boolean isNativeModeActive() {
        return nativeModeActive;
    }

    private Bitmap getBlackPosterBitmap() {
        if (blackPosterBitmap == null || blackPosterBitmap.isRecycled()) {
            blackPosterBitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
            blackPosterBitmap.eraseColor(Color.BLACK);
        }
        return blackPosterBitmap;
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    public synchronized WebView getOrCreateWebView(Context activityContext) {
        if (contextWrapper == null) {
            Context base = activityContext != null ? activityContext : ApplicationLoader.applicationContext;
            contextWrapper = new MutableContextWrapper(base);
        } else if (activityContext != null) {
            contextWrapper.setBaseContext(activityContext);
        }

        if (webView == null) {
            webView = new WebView(contextWrapper);
            webView.setBackgroundColor(Color.BLACK);
            // CRITICAL: LAYER_TYPE_NONE lets Chromium composite video directly onto the hardware-accelerated window
            // without allocating an extra full-screen FBO texture copy every frame!
            webView.setLayerType(View.LAYER_TYPE_NONE, null);
            webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
            webView.setVerticalScrollBarEnabled(false);
            webView.setHorizontalScrollBarEnabled(false);

            WebSettings s = webView.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setDatabaseEnabled(true);
            s.setMediaPlaybackRequiresUserGesture(false);
            s.setLoadWithOverviewMode(true);
            s.setUseWideViewPort(true);
            s.setSupportMultipleWindows(false);
            s.setJavaScriptCanOpenWindowsAutomatically(false);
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

            webView.addJavascriptInterface(new ReelsJsBridge(), "SuperNovaReels");

            // Override getDefaultVideoPoster() so Android WebView NEVER flashes the giant grey play icon!
            webView.setWebChromeClient(new WebChromeClient() {
                @Override
                public Bitmap getDefaultVideoPoster() {
                    return getBlackPosterBitmap();
                }
            });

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
                public void onPageStarted(WebView view, String url, Bitmap favicon) {
                    super.onPageStarted(view, url, favicon);
                    injectReelsNetworkHook(view);
                }

                @Override
                public void onPageFinished(WebView view, String url) {
                    super.onPageFinished(view, url);
                    try {
                        CookieManager.getInstance().flush();
                    } catch (Exception ignore) {
                    }
                    injectReelsNetworkHook(view);
                    injectSuperNovaReelsEnhancements(view);
                }
            });
        }

        if (!loadedOnce) {
            loadedOnce = true;
            webView.loadUrl(REELS_URL);
        }

        return webView;
    }

    private class ReelsJsBridge {
        @JavascriptInterface
        public void onReelsJson(String jsonArrayStr) {
            if (TextUtils.isEmpty(jsonArrayStr)) return;
            try {
                JSONArray arr = new JSONArray(jsonArrayStr);
                if (arr.length() == 0) return;
                int added = 0;
                synchronized (ReelsWebViewManager.this) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o == null) continue;
                        String videoUrl = o.optString("videoUrl", "");
                        if (TextUtils.isEmpty(videoUrl) || !videoUrl.startsWith("http")) continue;
                        String id = o.optString("id", "");
                        String code = o.optString("code", "");
                        String key = !TextUtils.isEmpty(id) ? id : (!TextUtils.isEmpty(code) ? code : videoUrl);
                        if (seenKeys.contains(key)) continue;
                        seenKeys.add(key);

                        ReelItem item = new ReelItem();
                        item.id = id;
                        item.code = code;
                        item.videoUrl = videoUrl;
                        item.coverUrl = o.optString("coverUrl", "");
                        item.username = o.optString("username", "");
                        item.userPicUrl = o.optString("userPicUrl", "");
                        item.verified = o.optBoolean("verified", false);
                        item.caption = o.optString("caption", "");
                        item.likeCount = o.optLong("likeCount", 0L);
                        item.commentCount = o.optLong("commentCount", 0L);
                        item.liked = o.optBoolean("liked", false);
                        item.width = o.optInt("width", 720);
                        item.height = o.optInt("height", 1280);
                        capturedReels.add(item);
                        added++;
                    }
                }
                if (added > 0) {
                    final List<ReelItem> snapshot = getCapturedReelsSnapshot();
                    final int addedFinal = added;
                    AndroidUtilities.runOnUIThread(() -> {
                        for (ReelsFeedListener l : listeners) {
                            try {
                                l.onReelsUpdated(snapshot, addedFinal);
                            } catch (Exception ignore) {
                            }
                        }
                    });
                }
            } catch (Exception e) {
                FileLog.e("SuperNova Reels JSON parse error", e);
            }
        }
    }

    public void preload() {
        AndroidUtilities.runOnUIThread(() -> {
            try {
                if (ApplicationLoader.applicationContext != null) {
                    getOrCreateWebView(ApplicationLoader.applicationContext);
                }
            } catch (Exception e) {
                FileLog.e("SuperNova Reels preload failed", e);
            }
        });
    }

    public void detachFromParent() {
        if (webView != null && webView.getParent() instanceof ViewGroup) {
            ((ViewGroup) webView.getParent()).removeView(webView);
        }
    }

    public void pauseAudio() {
        for (ReelsFeedListener l : listeners) {
            try {
                l.onAudioControlChanged(true);
            } catch (Exception ignore) {
            }
        }
        if (webView == null) return;
        try {
            webView.evaluateJavascript(
                    "(function(){document.querySelectorAll('video,audio').forEach(function(v){v.dataset.snWasPlaying=!v.paused;v.pause();});})();",
                    null
            );
            webView.onPause();
        } catch (Exception ignore) {
        }
    }

    public void resumeAudio() {
        for (ReelsFeedListener l : listeners) {
            try {
                l.onAudioControlChanged(false);
            } catch (Exception ignore) {
            }
        }
        if (webView == null) return;
        try {
            webView.onResume();
            if (nativeModeActive) {
                // Keep hidden WebView videos paused & muted so native ExoPlayer owns MediaCodec exclusively!
                webView.evaluateJavascript(
                        "(function(){window.__snNativeMode=true;document.querySelectorAll('video,audio').forEach(function(v){v.muted=true;v.pause();});})();",
                        null
                );
            } else {
                String js = "(function(){document.querySelectorAll('video').forEach(function(v){v.muted=" + muted + ";if(v.dataset.snWasPlaying==='true'){v.play().catch(function(){});}});})();";
                webView.evaluateJavascript(js, null);
            }
        } catch (Exception ignore) {
        }
    }

    public boolean isMuted() {
        return muted;
    }

    public void setMuted(boolean m) {
        muted = m;
        if (webView != null && !nativeModeActive) {
            webView.evaluateJavascript(
                    "(function(){document.querySelectorAll('video,audio').forEach(function(v){v.muted=" + muted + ";});})();",
                    null
            );
        }
    }

    public boolean toggleMute() {
        setMuted(!muted);
        return muted;
    }

    public void requestMoreReels() {
        if (webView == null) return;
        AndroidUtilities.runOnUIThread(() -> {
            if (webView == null) return;
            try {
                // Trigger Instagram's own infinite scroll in background WebView while keeping its <video> paused & silent
                String js = "(function(){" +
                        "window.__snNativeMode=true;" +
                        "document.querySelectorAll('video').forEach(function(v){try{v.muted=true;v.pause();}catch(e){}});" +
                        "var scrollers=document.querySelectorAll('main, section, div');" +
                        "var best=null;" +
                        "for(var i=0;i<scrollers.length;i++){" +
                        "  var el=scrollers[i];" +
                        "  if(el.scrollHeight > el.clientHeight + 200 && el.clientHeight > 300){ best=el; break; }" +
                        "}" +
                        "if(best){ best.scrollTop += Math.max(best.clientHeight, 700); }" +
                        "else { window.scrollBy(0, 900); }" +
                        "try{" +
                        "  var m=document.cookie.match(/csrftoken=([^;]+)/);" +
                        "  if(m && m[1] && !window.__snFetchingClips){" +
                        "    window.__snFetchingClips=true;" +
                        "    var body='page_size=12';" +
                        "    if(window.__snMaxId) body+='&max_id='+encodeURIComponent(window.__snMaxId);" +
                        "    fetch('/api/v1/clips/home/',{method:'POST',credentials:'include',headers:{'Content-Type':'application/x-www-form-urlencoded','X-CSRFToken':m[1],'X-IG-App-ID':'936619743392459','X-Requested-With':'XMLHttpRequest'},body:body})" +
                        "      .then(function(r){return r.text();})" +
                        "      .then(function(t){window.__snFetchingClips=false; if(window.__snParsePayload) window.__snParsePayload(t);})" +
                        "      .catch(function(){window.__snFetchingClips=false;});" +
                        "  }" +
                        "}catch(e){window.__snFetchingClips=false;}" +
                        "})();";
                webView.evaluateJavascript(js, null);
            } catch (Exception ignore) {
            }
        });
    }

    public void toggleLikeRemote(String mediaId, boolean like) {
        if (webView == null || TextUtils.isEmpty(mediaId)) return;
        final String safeId = mediaId.replaceAll("[^0-9_]", "");
        if (TextUtils.isEmpty(safeId)) return;
        AndroidUtilities.runOnUIThread(() -> {
            if (webView == null) return;
            try {
                String action = like ? "like" : "unlike";
                String js = "(function(){" +
                        "try{" +
                        "  var m=document.cookie.match(/csrftoken=([^;]+)/);" +
                        "  if(!m||!m[1]) return;" +
                        "  fetch('/api/v1/web/likes/" + safeId + "/" + action + "/',{" +
                        "    method:'POST',credentials:'include'," +
                        "    headers:{'X-CSRFToken':m[1],'X-IG-App-ID':'936619743392459','X-Requested-With':'XMLHttpRequest'}" +
                        "  }).catch(function(){});" +
                        "}catch(e){}" +
                        "})();";
                webView.evaluateJavascript(js, null);
            } catch (Exception ignore) {
            }
        });
    }

    public void openReelComments(String code) {
        if (TextUtils.isEmpty(code)) return;
        setNativeModeActive(false);
        notifyWebViewMode(true);
        loadUrlSafe("https://www.instagram.com/reel/" + code + "/");
    }

    public void openUserProfile(String username) {
        if (TextUtils.isEmpty(username)) return;
        setNativeModeActive(false);
        notifyWebViewMode(true);
        loadUrlSafe("https://www.instagram.com/" + username + "/");
    }

    public void openReels() {
        if (getCapturedReelsCount() > 0) {
            notifyNativeMode();
        } else {
            loadUrlSafe(REELS_URL);
        }
    }

    public void openFeed() {
        setNativeModeActive(false);
        notifyWebViewMode(true);
        loadUrlSafe(FEED_URL);
    }

    public void openExplore() {
        setNativeModeActive(false);
        notifyWebViewMode(true);
        loadUrlSafe(EXPLORE_URL);
    }

    public void openDirect() {
        setNativeModeActive(false);
        notifyWebViewMode(true);
        loadUrlSafe(DIRECT_URL);
    }

    public void openLogin() {
        setNativeModeActive(false);
        notifyWebViewMode(true);
        loadUrlSafe(LOGIN_URL);
    }

    public void openProfile() {
        setNativeModeActive(false);
        notifyWebViewMode(true);
        if (!isLoggedIn()) {
            loadUrlSafe(LOGIN_URL);
            return;
        }
        if (webView == null) {
            preload();
        }
        if (webView != null) {
            String js = "(function(){" +
                    "var links=document.querySelectorAll('a[href]');" +
                    "for(var i=0;i<links.length;i++){" +
                    "  var a=links[i];" +
                    "  var h=a.getAttribute('href')||'';" +
                    "  if(/^\\/[a-zA-Z0-9._]+\\/$/.test(h) && a.querySelector('img[alt*=\"profile\" i], img[alt*=\"avatar\" i], img[draggable]') && h!=='/explore/' && h!=='/reels/' && h!=='/direct/'){" +
                    "    location.href='https://www.instagram.com'+h; return;" +
                    "  }" +
                    "}" +
                    "location.href='https://www.instagram.com/accounts/edit/';" +
                    "})();";
            webView.evaluateJavascript(js, null);
        }
    }

    private void notifyWebViewMode(boolean showBackToReelsPill) {
        AndroidUtilities.runOnUIThread(() -> {
            for (ReelsFeedListener l : listeners) {
                try {
                    l.onRequestWebViewMode(showBackToReelsPill);
                } catch (Exception ignore) {
                }
            }
        });
    }

    private void notifyNativeMode() {
        AndroidUtilities.runOnUIThread(() -> {
            for (ReelsFeedListener l : listeners) {
                try {
                    l.onRequestNativeMode();
                } catch (Exception ignore) {
                }
            }
        });
    }

    private void loadUrlSafe(String url) {
        if (webView == null) {
            preload();
        }
        if (webView != null) {
            webView.loadUrl(url);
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

    public synchronized void clearCapturedReels() {
        capturedReels.clear();
        seenKeys.clear();
        AndroidUtilities.runOnUIThread(() -> {
            for (ReelsFeedListener l : listeners) {
                try {
                    l.onReelsUpdated(new ArrayList<>(), 0);
                } catch (Exception ignore) {
                }
            }
        });
    }

    public void reload() {
        clearCapturedReels();
        setNativeModeActive(false);
        if (webView == null) {
            preload();
            return;
        }
        webView.loadUrl(REELS_URL);
    }

    public void clearSession() {
        clearCapturedReels();
        setNativeModeActive(false);
        notifyWebViewMode(false);
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.removeAllCookies(null);
            cm.flush();
            if (webView != null) {
                webView.clearCache(true);
                webView.loadUrl(REELS_URL);
            }
        } catch (Exception ignore) {
        }
    }

    public boolean goBackIfPossible() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return true;
        }
        return false;
    }

    private void injectReelsNetworkHook(WebView view) {
        String js = "(function(){" +
                "if(window.__snNetHookV1) return;" +
                "window.__snNetHookV1=true;" +
                "var origPlay=HTMLMediaElement.prototype.play;" +
                "HTMLMediaElement.prototype.play=function(){" +
                "  if(window.__snNativeMode){ try{this.muted=true;this.pause();}catch(e){} return Promise.resolve(); }" +
                "  return origPlay.apply(this,arguments);" +
                "};" +
                "function pickBestVideo(vers){" +
                "  if(!Array.isArray(vers)||!vers.length) return null;" +
                "  var best=null;" +
                "  for(var i=0;i<vers.length;i++){" +
                "    var v=vers[i];" +
                "    if(!v||!v.url||typeof v.url!=='string') continue;" +
                "    if(!best){ best=v; continue; }" +
                "    var w=v.width||0, bw=best.width||0;" +
                "    if(w>=540 && w<=1080 && (bw<540 || bw>1080 || w>bw)) best=v;" +
                "  }" +
                "  return best;" +
                "}" +
                "function extractReels(obj, out, depth){" +
                "  if(!obj || typeof obj!=='object' || depth>14) return;" +
                "  if(Array.isArray(obj)){" +
                "    for(var i=0;i<obj.length;i++) extractReels(obj[i], out, depth+1);" +
                "    return;" +
                "  }" +
                "  if(obj.paging_info && obj.paging_info.max_id){ window.__snMaxId=obj.paging_info.max_id; }" +
                "  if(Array.isArray(obj.video_versions) && obj.video_versions.length>0){" +
                "    var bv=pickBestVideo(obj.video_versions);" +
                "    if(bv && bv.url){" +
                "      var cover='';" +
                "      if(obj.image_versions2 && Array.isArray(obj.image_versions2.candidates) && obj.image_versions2.candidates.length>0){" +
                "        cover=obj.image_versions2.candidates[0].url||'';" +
                "      }" +
                "      var u=obj.user||obj.owner||{};" +
                "      var cap='';" +
                "      if(obj.caption && typeof obj.caption==='object') cap=obj.caption.text||'';" +
                "      else if(typeof obj.caption==='string') cap=obj.caption;" +
                "      out.push({" +
                "        id: String(obj.pk || obj.id || '')," +
                "        code: String(obj.code || obj.shortcode || '')," +
                "        videoUrl: bv.url," +
                "        coverUrl: cover," +
                "        username: String(u.username || '')," +
                "        userPicUrl: String(u.profile_pic_url || u.hd_profile_pic_url_info && u.hd_profile_pic_url_info.url || '')," +
                "        verified: !!u.is_verified," +
                "        caption: cap," +
                "        likeCount: Number(obj.like_count || 0)," +
                "        commentCount: Number(obj.comment_count || 0)," +
                "        liked: !!obj.has_liked," +
                "        width: Number(bv.width || obj.original_width || 720)," +
                "        height: Number(bv.height || obj.original_height || 1280)" +
                "      });" +
                "      return;" +
                "    }" +
                "  }" +
                "  var keys=Object.keys(obj);" +
                "  for(var k=0;k<keys.length;k++){" +
                "    var val=obj[keys[k]];" +
                "    if(val && typeof val==='object') extractReels(val, out, depth+1);" +
                "  }" +
                "}" +
                "window.__snParsePayload=function(txt){" +
                "  if(!txt || txt.indexOf('video_versions')<0) return;" +
                "  try{" +
                "    var clean=txt.trim();" +
                "    if(clean.indexOf('for (;;);')===0) clean=clean.slice(9);" +
                "    var lines=clean.split('\\n');" +
                "    var out=[];" +
                "    for(var i=0;i<lines.length;i++){" +
                "      var ln=lines[i].trim();" +
                "      if(!ln || ln.indexOf('video_versions')<0) continue;" +
                "      try{ extractReels(JSON.parse(ln), out, 0); }catch(e){}" +
                "    }" +
                "    if(out.length>0 && window.SuperNovaReels){" +
                "      window.SuperNovaReels.onReelsJson(JSON.stringify(out));" +
                "    }" +
                "  }catch(e){}" +
                "};" +
                "var origFetch=window.fetch;" +
                "if(origFetch){" +
                "  window.fetch=function(input, init){" +
                "    var url=typeof input==='string'?input:(input && input.url?input.url:'');" +
                "    return origFetch.apply(this, arguments).then(function(res){" +
                "      try{" +
                "        if(url && (url.indexOf('graphql')>=0 || url.indexOf('clips')>=0 || url.indexOf('reels')>=0 || url.indexOf('feed')>=0)){" +
                "          res.clone().text().then(function(t){ window.__snParsePayload(t); }).catch(function(){});" +
                "        }" +
                "      }catch(e){}" +
                "      return res;" +
                "    });" +
                "  };" +
                "}" +
                "var origOpen=XMLHttpRequest.prototype.open;" +
                "var origSend=XMLHttpRequest.prototype.send;" +
                "XMLHttpRequest.prototype.open=function(m, u){ this.__snUrl=String(u||''); return origOpen.apply(this, arguments); };" +
                "XMLHttpRequest.prototype.send=function(){" +
                "  this.addEventListener('load', function(){" +
                "    try{" +
                "      var u=this.__snUrl||'';" +
                "      if(u.indexOf('graphql')>=0 || u.indexOf('clips')>=0 || u.indexOf('reels')>=0 || u.indexOf('feed')>=0){" +
                "        if(typeof this.responseText==='string') window.__snParsePayload(this.responseText);" +
                "      }" +
                "    }catch(e){}" +
                "  });" +
                "  return origSend.apply(this, arguments);" +
                "};" +
                "})();";
        view.evaluateJavascript(js, null);
    }

    private void injectSuperNovaReelsEnhancements(WebView view) {
        String js = "(function(){" +
                // Scan initial SSR <script type="application/json"> payloads for instant Reels extraction!
                "try{" +
                "  var scripts=document.querySelectorAll('script[type=\"application/json\"]');" +
                "  for(var si=0;si<scripts.length;si++){" +
                "    var tc=scripts[si].textContent||'';" +
                "    if(tc.indexOf('video_versions')>=0 && window.__snParsePayload){ window.__snParsePayload(tc); }" +
                "  }" +
                "}catch(e){}" +
                // Also fire an immediate authenticated /api/v1/clips/home/ fetch if logged in (gives instant 12 reels for Native ExoPlayer!)
                "try{" +
                "  var cm=document.cookie.match(/csrftoken=([^;]+)/);" +
                "  var hasSess=document.cookie.indexOf('ds_user_id=')>=0;" +
                "  if(cm && cm[1] && hasSess && !window.__snInitClipsSent){" +
                "    window.__snInitClipsSent=true;" +
                "    fetch('/api/v1/clips/home/',{method:'POST',credentials:'include',headers:{'Content-Type':'application/x-www-form-urlencoded','X-CSRFToken':cm[1],'X-IG-App-ID':'936619743392459','X-Requested-With':'XMLHttpRequest'},body:'page_size=12'})" +
                "      .then(function(r){return r.text();})" +
                "      .then(function(t){ if(window.__snParsePayload) window.__snParsePayload(t); })" +
                "      .catch(function(){});" +
                "  }" +
                "}catch(e){}" +

                "if(window.__snEnhancedV5){ if(window.__snCleanChrome) window.__snCleanChrome(); return; }" +
                "window.__snEnhancedV5=true;" +
                "var st=document.createElement('style');" +
                "st.textContent='" +
                "html,body{background:#000!important;background-color:#000!important;overscroll-behavior:none!important;margin:0!important;padding:0!important;}" +
                "video{background:#000!important;}" +
                "video::-webkit-media-controls,video::-webkit-media-controls-enclosure,video::-webkit-media-controls-overlay-play-button{display:none!important;opacity:0!important;}" +
                ".sn-pause-wrap{position:fixed;left:50%;top:50%;transform:translate(-50%,-50%);z-index:2147483640;display:none;flex-direction:column;align-items:center;gap:14px;pointer-events:none;}" +
                ".sn-pause-wrap.show{display:flex;}" +
                ".sn-mute-btn{width:42px;height:42px;border-radius:50%;background:rgba(15,15,20,0.72);display:flex;align-items:center;justify-content:center;pointer-events:auto;border:1px solid rgba(255,255,255,0.2);box-shadow:0 4px 16px rgba(0,0,0,0.45);}" +
                ".sn-play-btn{width:68px;height:68px;border-radius:50%;background:rgba(15,15,20,0.66);display:flex;align-items:center;justify-content:center;pointer-events:auto;border:1px solid rgba(255,255,255,0.18);box-shadow:0 6px 24px rgba(0,0,0,0.5);}" +
                ".sn-heart{position:fixed;z-index:2147483641;pointer-events:none;transform:translate(-50%,-50%) scale(0.3);opacity:0;transition:transform 0.28s cubic-bezier(.17,.89,.32,1.28),opacity 0.35s ease;}" +
                ".sn-heart.pop{transform:translate(-50%,-50%) scale(1.15);opacity:1;}" +
                ".sn-heart.fade{transform:translate(-50%,-50%) scale(1.45);opacity:0;}" +
                "';" +
                "document.head.appendChild(st);" +

                // WebView fallback pause + mute UI (only used if user is in WebView mode)
                "var wrap=document.createElement('div'); wrap.className='sn-pause-wrap';" +
                "var muteBtn=document.createElement('div'); muteBtn.className='sn-mute-btn';" +
                "var playBtn=document.createElement('div'); playBtn.className='sn-play-btn';" +
                "playBtn.innerHTML='<svg width=\"28\" height=\"28\" viewBox=\"0 0 24 24\" fill=\"#fff\"><path d=\"M8 5.14v13.72c0 .93 1.02 1.5 1.82 1.02l11.1-6.86a1.2 1.2 0 0 0 0-2.04L9.82 4.12C9.02 3.64 8 4.21 8 5.14z\"/></svg>';" +
                "var svgUnmuted='<svg width=\"20\" height=\"20\" viewBox=\"0 0 24 24\" fill=\"#fff\"><path d=\"M3 9v6h4l5 5V4L7 9H3zm13.5 3c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02zM14 3.23v2.06c2.89.86 5 3.54 5 6.71s-2.11 5.85-5 6.71v2.06c4.01-.91 7-4.49 7-8.77s-2.99-7.86-7-8.77z\"/></svg>';" +
                "var svgMuted='<svg width=\"20\" height=\"20\" viewBox=\"0 0 24 24\" fill=\"#fff\"><path d=\"M16.5 12c0-1.77-1.02-3.29-2.5-4.03v2.21l2.45 2.45c.03-.2.05-.41.05-.63zm2.5 0c0 .94-.2 1.82-.54 2.64l1.51 1.51C20.63 14.91 21 13.5 21 12c0-4.28-2.99-7.86-7-8.77v2.06c2.89.86 5 3.54 5 6.71zM4.27 3L3 4.27 7.73 9H3v6h4l5 5v-6.73l4.25 4.25c-.67.52-1.42.93-2.25 1.18v2.06c1.38-.31 2.63-.95 3.69-1.81L19.73 21 21 19.73l-9-9L4.27 3zM12 4L9.91 6.09 12 8.18V4z\"/></svg>';" +
                "wrap.appendChild(muteBtn); wrap.appendChild(playBtn);" +
                "document.body.appendChild(wrap);" +

                "var activeVideo=null;" +
                "function isReelsPage(){ var p=location.pathname||''; return p.indexOf('/reels')>=0 || p.indexOf('/reel/')>=0; }" +
                "function getActiveVideo(){" +
                "  var vids=document.getElementsByTagName('video');" +
                "  var best=null, bestArea=0, vh=window.innerHeight||800;" +
                "  for(var i=0;i<vids.length;i++){" +
                "    var r=vids[i].getBoundingClientRect();" +
                "    var vis=Math.max(0,Math.min(vh,r.bottom)-Math.max(0,r.top));" +
                "    if(vis>bestArea && r.width>150){ bestArea=vis; best=vids[i]; }" +
                "  }" +
                "  return best;" +
                "}" +
                "function updateMuteIcon(v){ muteBtn.innerHTML=(v && v.muted)?svgMuted:svgUnmuted; }" +
                "function hidePauseUI(){ wrap.classList.remove('show'); }" +
                "function showPauseUI(v){ updateMuteIcon(v); wrap.classList.add('show'); }" +

                "muteBtn.addEventListener('touchend', function(e){ e.preventDefault(); e.stopPropagation(); e.stopImmediatePropagation(); var v=activeVideo||getActiveVideo(); if(v){ v.muted=!v.muted; var all=document.getElementsByTagName('video'); for(var i=0;i<all.length;i++){all[i].muted=v.muted;} updateMuteIcon(v); } }, true);" +
                "playBtn.addEventListener('touchend', function(e){ e.preventDefault(); e.stopPropagation(); e.stopImmediatePropagation(); var v=activeVideo||getActiveVideo(); if(v){ v.play().catch(function(){}); } hidePauseUI(); }, true);" +

                // One-shot chrome cleaner triggered ONLY on load & route changes (ZERO setInterval lag!)
                "window.__snCleanChrome=function(){" +
                "  var p=location.pathname||'';" +
                "  if(p.indexOf('/accounts/login')>=0) return;" +
                "  var vw=window.innerWidth||400, vh=window.innerHeight||800;" +
                "  var navAnchors=document.querySelectorAll('a[href=\"/\"], a[href=\"/explore/\"], a[href=\"/reels/\"]');" +
                "  for(var i=0;i<navAnchors.length;i++){" +
                "    var a=navAnchors[i]; if(a.offsetParent===null) continue;" +
                "    var ar=a.getBoundingClientRect();" +
                "    if(ar.height<=0 || ar.top < vh*0.75) continue;" +
                "    var cur=a.parentElement, bar=null;" +
                "    for(var d=0; d<7 && cur && cur!==document.body; d++){" +
                "      var cr=cur.getBoundingClientRect();" +
                "      if(cr.width>=vw*0.85 && cr.height>=36 && cr.height<=170 && cr.bottom>=vh-40 && !cur.querySelector('video')) bar=cur;" +
                "      cur=cur.parentElement;" +
                "    }" +
                "    if(bar){ bar.style.setProperty('display','none','important'); }" +
                "  }" +
                "};" +
                "setTimeout(window.__snCleanChrome, 300);" +
                "setTimeout(window.__snCleanChrome, 1400);" +
                "var origPush=history.pushState;" +
                "if(origPush){ history.pushState=function(){ var r=origPush.apply(this,arguments); setTimeout(window.__snCleanChrome, 250); return r; }; }" +
                "window.addEventListener('popstate', function(){ setTimeout(window.__snCleanChrome, 250); }, {passive:true});" +
                "window.addEventListener('scroll', function(){ if(wrap.classList.contains('show')) hidePauseUI(); }, {capture:true,passive:true});" +

                "var lastTapTime=0, singleTapTimer=null, downX=0, downY=0, moved=false;" +
                "function isInteractiveTarget(el, x, y){" +
                "  if(!el || wrap.contains(el)) return true;" +
                "  if(el.closest('button,a,input,textarea,[role=\"dialog\"],[contenteditable=\"true\"]')) return true;" +
                "  var vw=window.innerWidth||400, vh=window.innerHeight||800;" +
                "  return (x > vw - 76 || y > vh - 125 || y < 56);" +
                "}" +
                "function showHeart(x, y){" +
                "  var h=document.createElement('div'); h.className='sn-heart';" +
                "  h.style.left=x+'px'; h.style.top=y+'px';" +
                "  h.innerHTML='<svg width=\"88\" height=\"88\" viewBox=\"0 0 24 24\" fill=\"#FF3040\"><path d=\"M12 21.35l-1.45-1.32C5.4 15.36 2 12.28 2 8.5 2 5.42 4.42 3 7.5 3c1.74 0 3.41.81 4.5 2.09C13.09 3.81 14.76 3 16.5 3 19.58 3 22 5.42 22 8.5c0 3.78-3.4 6.86-8.55 11.54L12 21.35z\"/></svg>';" +
                "  document.body.appendChild(h);" +
                "  requestAnimationFrame(function(){ h.classList.add('pop'); });" +
                "  setTimeout(function(){ h.classList.remove('pop'); h.classList.add('fade'); }, 480);" +
                "  setTimeout(function(){ if(h.parentNode) h.parentNode.removeChild(h); }, 880);" +
                "}" +
                "document.addEventListener('touchstart',function(e){ if(!isReelsPage()||e.touches.length!==1) return; downX=e.touches[0].clientX; downY=e.touches[0].clientY; moved=false; },{capture:true,passive:true});" +
                "document.addEventListener('touchmove',function(e){ if(!e.touches.length) return; if(Math.abs(e.touches[0].clientX-downX)>14||Math.abs(e.touches[0].clientY-downY)>14) moved=true; },{capture:true,passive:true});" +
                "document.addEventListener('touchend',function(e){" +
                "  if(window.__snNativeMode || !isReelsPage() || moved) return;" +
                "  var t=e.changedTouches && e.changedTouches[0]; if(!t) return;" +
                "  if(isInteractiveTarget(e.target, t.clientX, t.clientY)) return;" +
                "  var v=getActiveVideo(); if(!v) return;" +
                "  e.preventDefault(); e.stopPropagation(); e.stopImmediatePropagation();" +
                "  var now=Date.now();" +
                "  if(now-lastTapTime<320){" +
                "    lastTapTime=0; if(singleTapTimer){clearTimeout(singleTapTimer);singleTapTimer=null;}" +
                "    hidePauseUI(); if(v.paused) v.play().catch(function(){}); showHeart(t.clientX, t.clientY);" +
                "    var svgs=document.querySelectorAll('svg[aria-label]');" +
                "    for(var i=0;i<svgs.length;i++){ var lbl=(svgs[i].getAttribute('aria-label')||'').toLowerCase(); if(lbl==='like'||lbl==='yoqtirish'||lbl==='нравится'){ var b=svgs[i].closest('button,[role=\"button\"]'); if(b){b.click();break;} } }" +
                "  } else {" +
                "    lastTapTime=now; var vx=v;" +
                "    singleTapTimer=setTimeout(function(){ singleTapTimer=null; lastTapTime=0; activeVideo=vx; if(vx.paused){ vx.play().catch(function(){}); hidePauseUI(); } else { vx.pause(); showPauseUI(vx); } }, 320);" +
                "  }" +
                "}, true);" +
                "})();";
        view.evaluateJavascript(js, null);
    }
}
