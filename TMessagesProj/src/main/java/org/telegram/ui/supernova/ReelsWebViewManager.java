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
    private static final String FEED_URL = "https://www.instagram.com/";
    private static final String EXPLORE_URL = "https://www.instagram.com/explore/";
    private static final String DIRECT_URL = "https://www.instagram.com/direct/inbox/";
    private static final String LOGIN_URL = "https://www.instagram.com/accounts/login/?next=%2Freels%2F";
    private static final String MOBILE_CHROME_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

    private static volatile ReelsWebViewManager instance;
    private MutableContextWrapper contextWrapper;
    private WebView webView;
    private boolean loadedOnce = false;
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

    private ReelsWebViewManager() {}

    @SuppressLint("SetJavaScriptEnabled")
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
            webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                s.setOffscreenPreRaster(true);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                s.setAlgorithmicDarkeningAllowed(true);
            }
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
                    try {
                        CookieManager.getInstance().flush();
                    } catch (Exception ignore) {
                    }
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
        if (webView == null) return;
        try {
            webView.onResume();
            String js = "(function(){document.querySelectorAll('video').forEach(function(v){v.muted=" + muted + ";if(v.dataset.snWasPlaying==='true'){v.play().catch(function(){});}});})();";
            webView.evaluateJavascript(js, null);
        } catch (Exception ignore) {
        }
    }

    public boolean isMuted() {
        return muted;
    }

    public boolean toggleMute() {
        muted = !muted;
        if (webView != null) {
            webView.evaluateJavascript(
                    "(function(){document.querySelectorAll('video,audio').forEach(function(v){v.muted=" + muted + ";});})();",
                    null
            );
        }
        return muted;
    }

    public void openReels() {
        loadUrlSafe(REELS_URL);
    }

    public void openFeed() {
        loadUrlSafe(FEED_URL);
    }

    public void openExplore() {
        loadUrlSafe(EXPLORE_URL);
    }

    public void openDirect() {
        loadUrlSafe(DIRECT_URL);
    }

    public void openLogin() {
        loadUrlSafe(LOGIN_URL);
    }

    public void openProfile() {
        if (!isLoggedIn()) {
            openLogin();
            return;
        }
        if (webView == null) {
            preload();
        }
        if (webView != null) {
            // Find logged-in user's own profile link from Instagram's hidden nav bar, else open accounts/edit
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

    public void reload() {
        if (webView == null) {
            preload();
            return;
        }
        webView.reload();
    }

    public void clearSession() {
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

    private void injectSuperNovaReelsEnhancements(WebView view) {
        String js = "(function(){" +
                "if(window.__snEnhancedV4) { if(window.__snCleanChrome) window.__snCleanChrome(true); return; }" +
                "window.__snEnhancedV4 = true;" +
                "var st=document.createElement('style');" +
                "st.textContent='" +
                "html,body{background:#000!important;background-color:#000!important;overscroll-behavior:none!important;margin:0!important;padding:0!important;}" +
                "body.sn-reels-mode,body.sn-reels-mode #mount_0_0_,body.sn-reels-mode [id^=\"mount_0_0\"],body.sn-reels-mode main{background:#000!important;background-color:#000!important;}" +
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

                // Build Instagram-style center pause + top mute overlay
                "var wrap=document.createElement('div'); wrap.className='sn-pause-wrap';" +
                "var muteBtn=document.createElement('div'); muteBtn.className='sn-mute-btn';" +
                "var playBtn=document.createElement('div'); playBtn.className='sn-play-btn';" +
                "playBtn.innerHTML='<svg width=\"28\" height=\"28\" viewBox=\"0 0 24 24\" fill=\"#fff\"><path d=\"M8 5.14v13.72c0 .93 1.02 1.5 1.82 1.02l11.1-6.86a1.2 1.2 0 0 0 0-2.04L9.82 4.12C9.02 3.64 8 4.21 8 5.14z\"/></svg>';" +
                "var svgUnmuted='<svg width=\"20\" height=\"20\" viewBox=\"0 0 24 24\" fill=\"#fff\"><path d=\"M3 9v6h4l5 5V4L7 9H3zm13.5 3c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02zM14 3.23v2.06c2.89.86 5 3.54 5 6.71s-2.11 5.85-5 6.71v2.06c4.01-.91 7-4.49 7-8.77s-2.99-7.86-7-8.77z\"/></svg>';" +
                "var svgMuted='<svg width=\"20\" height=\"20\" viewBox=\"0 0 24 24\" fill=\"#fff\"><path d=\"M16.5 12c0-1.77-1.02-3.29-2.5-4.03v2.21l2.45 2.45c.03-.2.05-.41.05-.63zm2.5 0c0 .94-.2 1.82-.54 2.64l1.51 1.51C20.63 14.91 21 13.5 21 12c0-4.28-2.99-7.86-7-8.77v2.06c2.89.86 5 3.54 5 6.71zM4.27 3L3 4.27 7.73 9H3v6h4l5 5v-6.73l4.25 4.25c-.67.52-1.42.93-2.25 1.18v2.06c1.38-.31 2.63-.95 3.69-1.81L19.73 21 21 19.73l-9-9L4.27 3zM12 4L9.91 6.09 12 8.18V4z\"/></svg>';" +
                "wrap.appendChild(muteBtn); wrap.appendChild(playBtn);" +
                "document.body.appendChild(wrap);" +

                "var activeVideo=null, isTouching=false, lastPath='';" +
                "function isReelsPage(){ var p=location.pathname||''; return p.indexOf('/reels')>=0 || p.indexOf('/reel/')>=0; }" +
                "function getActiveVideo(){" +
                "  var vids=document.getElementsByTagName('video');" +
                "  var best=null, bestArea=0;" +
                "  var vh=window.innerHeight||800;" +
                "  for(var i=0;i<vids.length;i++){" +
                "    var r=vids[i].getBoundingClientRect();" +
                "    var top=Math.max(0,r.top), bot=Math.min(vh,r.bottom);" +
                "    var vis=Math.max(0,bot-top);" +
                "    if(vis>bestArea && r.width>150){ bestArea=vis; best=vids[i]; }" +
                "  }" +
                "  return best;" +
                "}" +
                "function updateMuteIcon(v){ muteBtn.innerHTML=(v && v.muted) ? svgMuted : svgUnmuted; }" +
                "function hidePauseUI(){ wrap.classList.remove('show'); }" +
                "function showPauseUI(v){ updateMuteIcon(v); wrap.classList.add('show'); }" +

                "function onMuteTap(e){" +
                "  e.preventDefault(); e.stopPropagation(); e.stopImmediatePropagation();" +
                "  var v=activeVideo||getActiveVideo();" +
                "  if(v){ v.muted=!v.muted; var all=document.getElementsByTagName('video'); for(var i=0;i<all.length;i++){all[i].muted=v.muted;} updateMuteIcon(v); }" +
                "}" +
                "function onPlayTap(e){" +
                "  e.preventDefault(); e.stopPropagation(); e.stopImmediatePropagation();" +
                "  var v=activeVideo||getActiveVideo();" +
                "  if(v){ v.play().catch(function(){}); } hidePauseUI();" +
                "}" +
                "muteBtn.addEventListener('touchend', onMuteTap, true);" +
                "muteBtn.addEventListener('click', function(e){ e.preventDefault(); e.stopPropagation(); e.stopImmediatePropagation(); }, true);" +
                "playBtn.addEventListener('touchend', onPlayTap, true);" +
                "playBtn.addEventListener('click', function(e){ e.preventDefault(); e.stopPropagation(); e.stopImmediatePropagation(); }, true);" +

                // Lightweight, ZERO-lag chrome cleaner & full-height Reels viewport expander (NO MutationObserver!)
                "window.__snCleanChrome=function(force){" +
                "  if(isTouching && !force) return;" +
                "  var p=location.pathname||'';" +
                "  var onReels=isReelsPage();" +
                "  if(onReels) document.body.classList.add('sn-reels-mode'); else document.body.classList.remove('sn-reels-mode');" +
                "  if(p.indexOf('/accounts/login')>=0) return;" +
                "  var vw=window.innerWidth||400, vh=window.innerHeight||800;" +
                // 1) Hide Open App / Use App upsells
                "  var upsells=document.querySelectorAll('header a, header button, div[role=\"banner\"]');" +
                "  for(var u=0;u<upsells.length;u++){" +
                "    var el=upsells[u];" +
                "    if(el.dataset.snHid) continue;" +
                "    var t=(el.innerText||'').trim().toLowerCase();" +
                "    if(t==='open app'||t==='open in app'||t==='use the app'||t==='get the app'||t==='open instagram'){" +
                "      var hdr=el.closest('header')||el.closest('div[role=\"banner\"]')||el;" +
                "      hdr.dataset.snHid='1';" +
                "      hdr.style.setProperty('display','none','important');" +
                "    }" +
                "  }" +
                // 2) Hide Instagram mobile web bottom navigation bar cleanly
                "  var navAnchors=document.querySelectorAll('a[href=\"/\"], a[href=\"/explore/\"], a[href=\"/reels/\"], a[href*=\"/direct/\"]');" +
                "  for(var i=0;i<navAnchors.length;i++){" +
                "    var a=navAnchors[i];" +
                "    if(a.offsetParent===null) continue;" +
                "    var ar=a.getBoundingClientRect();" +
                "    if(ar.height<=0 || ar.top < vh*0.72) continue;" +
                "    var cur=a.parentElement, bar=null;" +
                "    for(var depth=0; depth<8 && cur && cur!==document.body; depth++){" +
                "      var cr=cur.getBoundingClientRect();" +
                "      if(cr.width>=vw*0.85 && cr.height>=36 && cr.height<=185 && cr.bottom>=vh-40 && !cur.querySelector('video')){" +
                "        bar=cur;" +
                "      }" +
                "      cur=cur.parentElement;" +
                "    }" +
                "    if(bar && !bar.dataset.snHid){" +
                "      bar.dataset.snHid='1';" +
                "      bar.style.setProperty('display','none','important');" +
                "      bar.style.setProperty('height','0px','important');" +
                "      bar.style.setProperty('min-height','0px','important');" +
                "      bar.style.setProperty('max-height','0px','important');" +
                "      bar.style.setProperty('padding','0px','important');" +
                "      bar.style.setProperty('margin','0px','important');" +
                "      bar.style.setProperty('overflow','hidden','important');" +
                "    }" +
                "  }" +
                // 3) Expand Reels video & scroll containers to 100% full height and black background so ZERO white gap remains!
                "  if(onReels){" +
                "    var v=getActiveVideo();" +
                "    if(v){" +
                "      var node=v.parentElement;" +
                "      for(var d=0; d<14 && node && node!==document.documentElement; d++){" +
                "        if(!node.dataset.snFull){" +
                "          var r=node.getBoundingClientRect();" +
                "          var cs=getComputedStyle(node);" +
                "          var bg=cs.backgroundColor||'';" +
                "          if(bg && bg!=='rgba(0, 0, 0, 0)' && bg!=='transparent' && bg!=='rgb(0, 0, 0)'){" +
                "            node.style.setProperty('background-color','#000','important');" +
                "          }" +
                "          var pb=parseFloat(cs.paddingBottom)||0;" +
                "          var mb=parseFloat(cs.marginBottom)||0;" +
                "          var bot=parseFloat(cs.bottom)||0;" +
                "          if(pb>=32 && pb<=160){ node.style.setProperty('padding-bottom','0px','important'); }" +
                "          if(mb>=32 && mb<=160){ node.style.setProperty('margin-bottom','0px','important'); }" +
                "          if((cs.position==='fixed'||cs.position==='absolute') && bot>=32 && bot<=160){ node.style.setProperty('bottom','0px','important'); }" +
                "          if(r.width>=vw*0.92 && r.top<=4 && r.height>=vh-165 && r.height<vh-8){" +
                "            node.style.setProperty('height','100dvh','important');" +
                "            node.style.setProperty('min-height','100dvh','important');" +
                "            node.style.setProperty('max-height','100dvh','important');" +
                "            node.style.setProperty('bottom','0px','important');" +
                "            node.style.setProperty('padding-bottom','0px','important');" +
                "          }" +
                "          node.dataset.snFull='1';" +
                "        }" +
                "        node=node.parentElement;" +
                "      }" +
                "    }" +
                // Hide Instagram's native center speaker/mute indicator
                "    var aud=document.querySelectorAll('button[aria-label*=\"Audio\" i], svg[aria-label*=\"Audio\" i]');" +
                "    for(var k=0;k<aud.length;k++){" +
                "      var ae=aud[k];" +
                "      if(wrap.contains(ae) || ae.dataset.snAud) continue;" +
                "      var ar2=ae.getBoundingClientRect();" +
                "      if(ar2.left > vw*0.2 && ar2.right < vw*0.8 && ar2.top > vh*0.25 && ar2.bottom < vh*0.75){" +
                "        var box=ae.closest('button')||ae.parentElement||ae;" +
                "        ae.dataset.snAud='1';" +
                "        box.style.setProperty('opacity','0','important');" +
                "        box.style.setProperty('pointer-events','none','important');" +
                "      }" +
                "    }" +
                "  }" +
                "};" +
                "setTimeout(function(){ window.__snCleanChrome(true); }, 150);" +
                "setTimeout(function(){ window.__snCleanChrome(true); }, 800);" +
                "setTimeout(function(){ window.__snCleanChrome(true); }, 2000);" +
                "setInterval(function(){" +
                "  var curP=location.pathname||'';" +
                "  if(curP!==lastPath){ lastPath=curP; window.__snCleanChrome(true); }" +
                "  else if(!isTouching){ window.__snCleanChrome(false); }" +
                "}, 1800);" +

                // Hide pause UI whenever user scrolls to another reel (passive for 60fps!)
                "window.addEventListener('scroll',function(){ if(wrap.classList.contains('show')) hidePauseUI(); },{capture:true,passive:true});" +

                // Single tap = Pause/Play (with Mute button above Play), Double tap = Like!
                "var lastTapTime=0, singleTapTimer=null, downX=0, downY=0, moved=false;" +
                "function isInteractiveTarget(el, x, y){" +
                "  if(!el) return true;" +
                "  if(wrap.contains(el)) return true;" +
                "  if(el.closest('button,a,input,textarea,[role=\"dialog\"],[contenteditable=\"true\"]')) return true;" +
                "  var vw=window.innerWidth||400, vh=window.innerHeight||800;" +
                "  if(x > vw - 76 || y > vh - 125 || y < 56) return true;" +
                "  return false;" +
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
                "function triggerLike(v){" +
                "  var root=v ? (v.closest('article') || v.closest('section') || (v.parentElement && v.parentElement.parentElement && v.parentElement.parentElement.parentElement) || document) : document;" +
                "  var svgs=root.querySelectorAll('svg[aria-label]');" +
                "  for(var i=0;i<svgs.length;i++){" +
                "    var lbl=(svgs[i].getAttribute('aria-label')||'').toLowerCase();" +
                "    if(lbl==='like' || lbl==='yoqtirish' || lbl==='нравится'){" +
                "      var btn=svgs[i].closest('button,[role=\"button\"]');" +
                "      if(btn){ btn.click(); return; }" +
                "    }" +
                "  }" +
                "}" +
                "document.addEventListener('touchstart',function(e){" +
                "  isTouching=true;" +
                "  if(!isReelsPage() || e.touches.length!==1) return;" +
                "  downX=e.touches[0].clientX; downY=e.touches[0].clientY; moved=false;" +
                "}, {capture:true,passive:true});" +
                "document.addEventListener('touchmove',function(e){" +
                "  if(!e.touches.length) return;" +
                "  if(Math.abs(e.touches[0].clientX-downX)>14 || Math.abs(e.touches[0].clientY-downY)>14){ moved=true; }" +
                "}, {capture:true,passive:true});" +
                "document.addEventListener('touchcancel',function(){ isTouching=false; }, {capture:true,passive:true});" +
                "document.addEventListener('touchend',function(e){" +
                "  isTouching=false;" +
                "  if(!isReelsPage() || moved) return;" +
                "  var t=e.changedTouches && e.changedTouches[0];" +
                "  if(!t) return;" +
                "  if(isInteractiveTarget(e.target, t.clientX, t.clientY)) return;" +
                "  var v=getActiveVideo();" +
                "  if(!v) return;" +
                "  e.preventDefault(); e.stopPropagation(); e.stopImmediatePropagation();" +
                "  var now=Date.now();" +
                "  if(now - lastTapTime < 340){" +
                "    lastTapTime=0;" +
                "    if(singleTapTimer){ clearTimeout(singleTapTimer); singleTapTimer=null; }" +
                "    hidePauseUI();" +
                "    if(v.paused){ v.play().catch(function(){}); }" +
                "    showHeart(t.clientX, t.clientY);" +
                "    triggerLike(v);" +
                "  } else {" +
                "    lastTapTime=now;" +
                "    var vx=v;" +
                "    if(singleTapTimer){ clearTimeout(singleTapTimer); }" +
                "    singleTapTimer=setTimeout(function(){" +
                "      singleTapTimer=null;" +
                "      lastTapTime=0;" +
                "      activeVideo=vx;" +
                "      if(vx.paused){ vx.play().catch(function(){}); hidePauseUI(); }" +
                "      else { vx.pause(); showPauseUI(vx); }" +
                "    }, 340);" +
                "  }" +
                "}, true);" +
                "['pointerup','click'].forEach(function(evName){" +
                "  document.addEventListener(evName,function(e){" +
                "    if(!isReelsPage() || moved) return;" +
                "    if(isInteractiveTarget(e.target, e.clientX, e.clientY)) return;" +
                "    if(getActiveVideo()){ e.preventDefault(); e.stopPropagation(); e.stopImmediatePropagation(); }" +
                "  }, true);" +
                "});" +
                "})();";
        view.evaluateJavascript(js, null);
    }
}
