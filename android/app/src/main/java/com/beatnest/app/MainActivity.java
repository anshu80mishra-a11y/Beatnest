package com.beatnest.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Message;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    public static final String EXTRA_OPEN_TARGET = "open_target";
    public static final String EXTRA_FROM_WIDGET_CMD = "from_widget_cmd";

    private static final String APP_HOST = "anshu80mishra-a11y.github.io";
    private static final String APP_URL = "https://" + APP_HOST + "/Beatnest/";

    private static final ExecutorService DL_POOL = Executors.newFixedThreadPool(2);
    private static volatile WeakReference<MainActivity> activeInstance = new WeakReference<>(null);

    private static class KeepAliveWebView extends WebView {
        volatile boolean keepAlive = false;

        KeepAliveWebView(android.content.Context context) {
            super(context);
        }

        @Override
        protected void onWindowVisibilityChanged(int visibility) {
            if (keepAlive && visibility != View.VISIBLE) {
                super.onWindowVisibilityChanged(View.VISIBLE);
            } else {
                super.onWindowVisibilityChanged(visibility);
            }
        }
    }

    private KeepAliveWebView webView;
    private FrameLayout rootContainer;
    private FrameLayout fullscreenContainer;
    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;

    private ValueCallback<Uri[]> filePathCallback;
    private ActivityResultLauncher<Intent> fileChooserLauncher;
    private ActivityResultLauncher<String> notifPermissionLauncher;
    private boolean notifPrompted = false;

    private boolean playbackServiceActive = false;
    private boolean pageReady = false;
    private String pendingOpenTarget = null;
    private long lastBackPressMs = 0L;

    private static final String ANDROID_HOOK_JS =
            "(function(){"
                    + "if(window.__bnAndroidHooked)return;"
                    + "window.__bnAndroidHooked=true;"
                    + "if(!navigator.share){"
                    + "  navigator.share=function(d){"
                    + "    return new Promise(function(res){"
                    + "      try{window.BeatnestAndroid.share(String((d&&d.title)||'BEATNEST'),String((d&&d.text)||''),String((d&&d.url)||location.href));}catch(e){}"
                    + "      res();"
                    + "    });"
                    + "  };"
                    + "}"
                    + "if(!window.__bnWidgetCmd){"
                    + "  window.__bnWidgetCmd=function(cmd,a,b){"
                    + "    var sp=document.getElementById('splash-screen');"
                    + "    function clk(s){var el=document.querySelector(s);if(el){el.click();return true;}return false;}"
                    + "    if(cmd==='toggle'){if(!clk('#mini [data-act=\"toggle\"]')&&!clk('[data-act=\"toggle\"]'))clk('[data-act=\"play\"]');}"
                    + "    else if(cmd==='play'){if(window.__bnMediaPlay)window.__bnMediaPlay();else if(!document.body.classList.contains('playing')){if(!clk('#mini [data-act=\"toggle\"]'))clk('[data-act=\"play\"]');}}"
                    + "    else if(cmd==='pause'){if(window.__bnMediaPause)window.__bnMediaPause();else if(document.body.classList.contains('playing'))clk('#mini [data-act=\"toggle\"]');}"
                    + "    else if(cmd==='next'){if(!clk('#np [data-act=\"next\"]'))clk('[data-act=\"play\"]');}"
                    + "    else if(cmd==='prev'){if(!clk('#np [data-act=\"prev\"]'))clk('[data-act=\"play\"]');}"
                    + "    else if(cmd==='like'){if(!clk('#np [data-act=\"fav\"]')&&!clk('.row.on [data-act=\"fav\"]'))clk('[data-act=\"fav\"]');}"
                    + "    else if(cmd==='shuffle'){clk('#np [data-act=\"shuffle\"]');}"
                    + "    else if(cmd==='playTrack'){"
                    + "      if(sp)sp.classList.add('hide-splash');"
                    + "      var cards=document.querySelectorAll('[data-act=\"play\"]');"
                    + "      for(var i=0;i<cards.length;i++){if(cards[i].getAttribute('data-id')===a){cards[i].click();break;}}"
                    + "    }"
                    + "    else if(cmd==='open'){"
                    + "      if(sp)sp.classList.add('hide-splash');"
                    + "      if(a==='search'){clk('nav button[data-id=\"search\"]');setTimeout(function(){var q=document.getElementById('q');if(q)q.focus();},120);}"
                    + "      else if(a==='np'){clk('[data-act=\"npopen\"]');}"
                    + "    }"
                    + "    setTimeout(function(){syncPlay(true);},80);"
                    + "  };"
                    + "}"
                    + "function parseMmSs(str){var m=/^(\\d+):(\\d+)$/.exec((str||'').trim());return m?((parseInt(m[1],10)*60+parseInt(m[2],10))*1000):0;}"
                    + "function extractBg(el){if(!el)return'';var bg=(el.style&&el.style.backgroundImage)||'';var m=/url\\([\"']?([^\"')]+)[\"']?\\)/.exec(bg);return m?m[1]:'';}"
                    + "var last='',lastTs=0;"
                    + "function syncPlay(force){"
                    + "  if(window.__bnFullWidgetSync)return;"
                    + "  var st=typeof window.__bnGetNativeState==='function'?window.__bnGetNativeState():null;"
                    + "  var quick=[];"
                    + "  try{"
                    + "    var rows=document.querySelectorAll('#v-home .row .rowmain');"
                    + "    for(var i=0;i<rows.length&&quick.length<4;i++){"
                    + "      var id=rows[i].getAttribute('data-id');"
                    + "      var qt=rows[i].querySelector('.meta b'),qa=rows[i].querySelector('.meta small'),qc=rows[i].querySelector('.cov');"
                    + "      if(id&&qt)quick.push({id:id,title:qt.textContent,artist:qa?qa.textContent:'BEATNEST',artUrl:extractBg(qc),ctx:rows[i].getAttribute('data-ctx')||'starter'});"
                    + "    }"
                    + "  }catch(e){}"
                    + "  var p,loading,hasTrack,title,artist,artUrl,liked,shuffle,posMs,durMs,th,ac;"
                    + "  if(st){"
                    + "    p=!!st.playing;loading=!!st.loading;hasTrack=!!st.hasTrack;"
                    + "    title=st.title||'BEATNEST';artist=st.artist||'Ad-Free Audio';artUrl=st.artUrl||'';"
                    + "    liked=!!st.liked;shuffle=!!st.shuffle;posMs=st.progressMs||0;durMs=st.durationMs||0;"
                    + "    th=st.theme||'auto';ac=st.accent||'blue';"
                    + "  }else{"
                    + "    p=document.body.classList.contains('playing');loading=false;"
                    + "    var tEl=document.querySelector('#mini .meta b'),aEl=document.querySelector('#mini .meta small'),covEl=document.querySelector('#mini .cov');"
                    + "    hasTrack=!!tEl;"
                    + "    var favEl=document.querySelector('#np [data-act=\"fav\"],.row.on [data-act=\"fav\"]'),shufEl=document.querySelector('#np [data-act=\"shuffle\"]');"
                    + "    var tCur=document.getElementById('tcur'),tDur=document.getElementById('tdur');"
                    + "    title=tEl?tEl.textContent:'Kesariya';artist=aEl?aEl.textContent:'Arijit Singh, Pritam';"
                    + "    artUrl=extractBg(covEl)||'https://i.ytimg.com/vi/BddP6PYo2gs/hqdefault.jpg';"
                    + "    liked=!!(favEl&&favEl.getAttribute('aria-pressed')==='true');shuffle=!!(shufEl&&shufEl.getAttribute('aria-pressed')==='true');"
                    + "    posMs=parseMmSs(tCur?tCur.textContent:'');durMs=parseMmSs(tDur?tDur.textContent:'')||(tEl?0:268000);"
                    + "    th=document.documentElement.getAttribute('data-theme')||'auto';ac=document.documentElement.getAttribute('data-accent')||'blue';"
                    + "  }"
                    + "  var k=(p?'1':'0')+'|'+(loading?'1':'0')+'|'+(hasTrack?'1':'0')+'|'+title+'|'+artist+'|'+liked+'|'+shuffle+'|'+th+'|'+ac;"
                    + "  var now=Date.now();"
                    + "  if(!force&&k===last&&(!p||now-lastTs<1800))return;"
                    + "  last=k;lastTs=now;"
                    + "  try{"
                    + "    if(window.BeatnestAndroid.syncWidgetState){"
                    + "      window.BeatnestAndroid.syncWidgetState(JSON.stringify({playing:p,loading:loading,hasTrack:hasTrack,title:title,artist:artist,artUrl:artUrl,liked:liked,shuffle:shuffle,progressMs:posMs,durationMs:durMs,theme:th,accent:ac,quickTracks:quick}));"
                    + "    }else{"
                    + "      window.BeatnestAndroid.setPlaybackState(p,title,artist);"
                    + "    }"
                    + "  }catch(e){}"
                    + "}"
                    + "window.__bnSyncNative=syncPlay;"
                    + "new MutationObserver(function(){syncPlay(true);}).observe(document.body,{attributes:true,attributeFilter:['class']});"
                    + "new MutationObserver(function(){syncPlay(true);}).observe(document.documentElement,{attributes:true,attributeFilter:['data-theme','data-accent']});"
                    + "var mini=document.getElementById('mini');"
                    + "if(mini)new MutationObserver(function(){syncPlay(true);}).observe(mini,{childList:true,subtree:true});"
                    + "var np=document.getElementById('np');"
                    + "if(np)new MutationObserver(function(){syncPlay(false);}).observe(np,{childList:true,subtree:true});"
                    + "setInterval(function(){if(document.body.classList.contains('playing'))syncPlay(false);},2000);"
                    + "setTimeout(function(){syncPlay(true);},350);"
                    + "})();";

    public static boolean dispatchRemoteCommand(String action, @Nullable String trackId, @Nullable String ctx) {
        MainActivity act = activeInstance.get();
        if (act == null || act.isFinishing() || act.isDestroyed() || act.webView == null) {
            return false;
        }
        act.runOnUiThread(() -> {
            if (!act.pageReady) {
                BeatnestStateStore.savePendingCommand(act, action, trackId, ctx);
                return;
            }
            act.executeWidgetActionInWebView(action, trackId, ctx);
        });
        return true;
    }

    public static void dispatchMediaSeek(long posMs) {
        MainActivity act = activeInstance.get();
        if (act == null || act.isFinishing() || act.isDestroyed() || act.webView == null || !act.pageReady) {
            return;
        }
        act.runOnUiThread(() -> {
            if (act.webView != null) {
                act.webView.evaluateJavascript("window.__bnMediaSeek&&window.__bnMediaSeek(" + posMs + ");", null);
            }
        });
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        activeInstance = new WeakReference<>(this);

        rootContainer = new FrameLayout(this);
        rootContainer.setBackgroundColor(Color.parseColor("#090B14"));

        webView = new KeepAliveWebView(this);
        webView.setBackgroundColor(Color.parseColor("#090B14"));
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rootContainer.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        fullscreenContainer = new FrameLayout(this);
        fullscreenContainer.setBackgroundColor(Color.BLACK);
        fullscreenContainer.setVisibility(View.GONE);
        rootContainer.addView(fullscreenContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        setContentView(rootContainer);

        notifPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> {
                    if (granted && playbackServiceActive) {
                        PlaybackService.refreshFromState(this);
                    }
                }
        );

        fileChooserLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (filePathCallback == null) {
                        return;
                    }
                    Uri[] uris = null;
                    if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                        Intent data = result.getData();
                        if (data.getClipData() != null) {
                            int count = data.getClipData().getItemCount();
                            List<Uri> list = new ArrayList<>();
                            for (int i = 0; i < count; i++) {
                                Uri itemUri = data.getClipData().getItemAt(i).getUri();
                                if (itemUri != null) {
                                    list.add(itemUri);
                                }
                            }
                            if (!list.isEmpty()) {
                                uris = list.toArray(new Uri[0]);
                            }
                        } else if (data.getData() != null) {
                            uris = new Uri[]{data.getData()};
                        }
                    }
                    filePathCallback.onReceiveValue(uris);
                    filePathCallback = null;
                }
        );

        configureWebView();
        setupBackNavigation();
        handleIntent(getIntent(), false);

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
        } else {
            webView.loadUrl(APP_URL);
        }

        BeatnestWidgetManager.updateAllWidgets(this);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent, true);
    }

    private void handleIntent(@Nullable Intent intent, boolean immediateIfReady) {
        if (intent == null) return;
        String target = intent.getStringExtra(EXTRA_OPEN_TARGET);
        if (target != null && !target.trim().isEmpty()) {
            pendingOpenTarget = target.trim();
        }
        if (immediateIfReady && pageReady) {
            flushPendingActions();
        }
    }

    private void flushPendingActions() {
        if (!pageReady || webView == null) return;
        if (pendingOpenTarget != null) {
            String target = pendingOpenTarget;
            pendingOpenTarget = null;
            executeOpenTargetInWebView(target);
        }
        BeatnestStateStore.PendingCommand pending = BeatnestStateStore.consumePendingCommand(this);
        if (pending != null) {
            executeWidgetActionInWebView(pending.action, pending.trackId, pending.ctx);
        }
    }

    private void executeOpenTargetInWebView(String target) {
        if (webView == null || target == null) return;
        String js = "window.__bnWidgetCmd&&window.__bnWidgetCmd('open'," + JSONObject.quote(target) + ");";
        webView.evaluateJavascript(js, null);
    }

    private void executeWidgetActionInWebView(String action, @Nullable String trackId, @Nullable String ctx) {
        if (webView == null || action == null) return;
        String cmd;
        if (BeatnestActionReceiver.ACTION_TOGGLE_PLAY.equals(action)) cmd = "toggle";
        else if (BeatnestActionReceiver.ACTION_PLAY.equals(action)) cmd = "play";
        else if (BeatnestActionReceiver.ACTION_PAUSE.equals(action) || BeatnestActionReceiver.ACTION_STOP_PLAYBACK.equals(action)) cmd = "pause";
        else if (BeatnestActionReceiver.ACTION_NEXT.equals(action)) cmd = "next";
        else if (BeatnestActionReceiver.ACTION_PREV.equals(action)) cmd = "prev";
        else if (BeatnestActionReceiver.ACTION_TOGGLE_LIKE.equals(action)) cmd = "like";
        else if (BeatnestActionReceiver.ACTION_TOGGLE_SHUFFLE.equals(action)) cmd = "shuffle";
        else if (BeatnestActionReceiver.ACTION_PLAY_TRACK.equals(action)) cmd = "playTrack";
        else return;

        String js = "window.__bnWidgetCmd&&window.__bnWidgetCmd("
                + JSONObject.quote(cmd) + ","
                + JSONObject.quote(trackId != null ? trackId : "") + ","
                + JSONObject.quote(ctx != null ? ctx : "starter") + ");";
        webView.evaluateJavascript(js, null);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setSupportMultipleWindows(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);

        String ua = settings.getUserAgentString();
        if (ua != null) {
            settings.setUserAgentString(ua.replace("; wv", ""));
        }

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        webView.addJavascriptInterface(new BeatnestBridge(), "BeatnestAndroid");

        webView.setWebViewClient(new WebViewClient() {
            @Nullable
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri url = request.getUrl();
                if (url != null
                        && "https".equalsIgnoreCase(url.getScheme())
                        && APP_HOST.equalsIgnoreCase(url.getHost())) {
                    String path = url.getPath();
                    if (path == null
                            || "/Beatnest".equals(path)
                            || "/Beatnest/".equals(path)
                            || "/Beatnest/index.html".equals(path)) {
                        try {
                            InputStream is = getAssets().open("index.html");
                            Map<String, String> headers = new HashMap<>();
                            headers.put("Cache-Control", "no-store");
                            return new WebResourceResponse("text/html", "UTF-8", 200, "OK", headers, is);
                        } catch (IOException ignored) {
                        }
                    } else if (path.startsWith("/Beatnest/__native_dl/")) {
                        String rawId = path.substring("/Beatnest/__native_dl/".length());
                        String safeId = rawId.replaceAll("[^a-zA-Z0-9_-]", "");
                        if (!safeId.isEmpty()) {
                            File f = new File(getCacheDir(), "bn_dl_" + safeId);
                            if (f.exists() && f.length() > 0) {
                                try {
                                    String mime = url.getQueryParameter("m");
                                    if (mime == null || mime.trim().isEmpty()) {
                                        mime = "audio/mp4";
                                    }
                                    Map<String, String> headers = new HashMap<>();
                                    headers.put("Cache-Control", "no-store");
                                    headers.put("Access-Control-Allow-Origin", "*");
                                    return new WebResourceResponse(mime, null, 200, "OK", headers, new FileInputStream(f));
                                } catch (IOException ignored) {
                                }
                            }
                        }
                    }
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleUriNavigation(request.getUrl(), request.isForMainFrame());
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (url != null && url.startsWith("https://" + APP_HOST)) {
                    pageReady = true;
                    view.evaluateJavascript(ANDROID_HOOK_JS, null);
                    flushPendingActions();
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public Bitmap getDefaultVideoPoster() {
                return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
            }

            @Override
            public boolean onShowFileChooser(
                    WebView view,
                    ValueCallback<Uri[]> callback,
                    FileChooserParams fileChooserParams
            ) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                    filePathCallback = null;
                }
                filePathCallback = callback;

                Intent intent = fileChooserParams.createIntent();
                if (fileChooserParams.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) {
                    intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                }
                try {
                    fileChooserLauncher.launch(Intent.createChooser(intent, "Choose audio files"));
                } catch (ActivityNotFoundException e) {
                    filePathCallback = null;
                    Toast.makeText(MainActivity.this, "No file picker found on device.", Toast.LENGTH_SHORT).show();
                    return false;
                }
                return true;
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null) {
                    onHideCustomView();
                    return;
                }
                customView = view;
                customViewCallback = callback;
                fullscreenContainer.addView(view, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                ));
                fullscreenContainer.setVisibility(View.VISIBLE);
                webView.setVisibility(View.GONE);
            }

            @Override
            public void onHideCustomView() {
                hideCustomView();
            }

            @Override
            public boolean onCreateWindow(
                    WebView view,
                    boolean isDialog,
                    boolean isUserGesture,
                    Message resultMsg
            ) {
                WebView.HitTestResult hit = view.getHitTestResult();
                if (hit != null && hit.getExtra() != null
                        && (hit.getType() == WebView.HitTestResult.SRC_ANCHOR_TYPE
                        || hit.getType() == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)) {
                    if (handleExternalOnly(Uri.parse(hit.getExtra()))) {
                        return false;
                    }
                }

                WebView child = new WebView(MainActivity.this);
                WebSettings cs = child.getSettings();
                cs.setJavaScriptEnabled(true);
                cs.setDomStorageEnabled(true);
                cs.setDatabaseEnabled(true);
                cs.setSupportMultipleWindows(true);
                cs.setJavaScriptCanOpenWindowsAutomatically(true);
                String childUa = cs.getUserAgentString();
                if (childUa != null) {
                    cs.setUserAgentString(childUa.replace("; wv", ""));
                }
                CookieManager.getInstance().setAcceptThirdPartyCookies(child, true);

                Dialog dialog = new Dialog(MainActivity.this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
                dialog.setContentView(child);
                dialog.setOnDismissListener(d -> {
                    child.stopLoading();
                    child.destroy();
                });

                child.setWebViewClient(new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                        Uri u = req.getUrl();
                        if (handleExternalOnly(u)) {
                            v.stopLoading();
                            v.destroy();
                            if (dialog.isShowing()) {
                                dialog.dismiss();
                            }
                            return true;
                        }
                        return false;
                    }

                    @Override
                    public void onPageStarted(WebView v, String url, Bitmap favicon) {
                        super.onPageStarted(v, url, favicon);
                        if (!isFinishing() && !dialog.isShowing()) {
                            dialog.show();
                        }
                    }
                });

                child.setWebChromeClient(new WebChromeClient() {
                    @Override
                    public void onCloseWindow(WebView window) {
                        if (dialog.isShowing()) {
                            dialog.dismiss();
                        }
                    }
                });

                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(child);
                resultMsg.sendToTarget();
                return true;
            }
        });
    }

    private void hideCustomView() {
        if (customView == null) {
            return;
        }
        fullscreenContainer.removeView(customView);
        fullscreenContainer.setVisibility(View.GONE);
        webView.setVisibility(View.VISIBLE);
        customView = null;
        if (customViewCallback != null) {
            customViewCallback.onCustomViewHidden();
            customViewCallback = null;
        }
    }

    private boolean handleExternalOnly(@Nullable Uri uri) {
        if (uri == null) {
            return false;
        }
        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase() : "";
        String host = uri.getHost() != null ? uri.getHost().toLowerCase() : "";
        String full = uri.toString();

        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            openExternalUri(uri);
            return true;
        }
        if ("wa.me".equals(host)
                || "api.whatsapp.com".equals(host)
                || host.endsWith(".whatsapp.com")
                || (("www.youtube.com".equals(host) || "m.youtube.com".equals(host) || "youtu.be".equals(host))
                && !full.contains("/embed/"))) {
            openExternalUri(uri);
            return true;
        }
        return false;
    }

    private boolean handleUriNavigation(@Nullable Uri uri, boolean isMainFrame) {
        if (uri == null) {
            return false;
        }
        if (handleExternalOnly(uri)) {
            return true;
        }
        String host = uri.getHost() != null ? uri.getHost().toLowerCase() : "";
        if (APP_HOST.equals(host)
                || "accounts.google.com".equals(host)
                || "exmmusic.firebaseapp.com".equals(host)
                || host.endsWith(".youtube.com")
                || "youtube.com".equals(host)
                || host.endsWith(".ytimg.com")) {
            return false;
        }
        if (isMainFrame) {
            openExternalUri(uri);
            return true;
        }
        return false;
    }

    private void openExternalUri(Uri uri) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No app available to open this link.", Toast.LENGTH_SHORT).show();
        }
    }

    private void setupBackNavigation() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (customView != null) {
                    hideCustomView();
                    return;
                }
                String js = "(function(){"
                        + "var s=document.getElementById('sheet');"
                        + "if(s&&!s.hidden){document.dispatchEvent(new KeyboardEvent('keydown',{key:'Escape'}));return 'handled';}"
                        + "var np=document.getElementById('np');"
                        + "if(np&&np.classList.contains('open')){document.dispatchEvent(new KeyboardEvent('keydown',{key:'Escape'}));return 'handled';}"
                        + "return document.body.classList.contains('playing')?'playing':'idle';"
                        + "})()";
                webView.evaluateJavascript(js, value -> {
                    if ("\"handled\"".equals(value)) {
                        return;
                    }
                    if ("\"playing\"".equals(value)) {
                        moveTaskToBack(true);
                        return;
                    }
                    if (webView.canGoBack()) {
                        webView.goBack();
                        return;
                    }
                    long now = System.currentTimeMillis();
                    if (now - lastBackPressMs < 2000L) {
                        finish();
                    } else {
                        lastBackPressMs = now;
                        Toast.makeText(MainActivity.this, "Press back again to exit", Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private void ensureNotificationPermissionOnFirstPlay() {
        if (notifPrompted || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        notifPrompted = true;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            try {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            } catch (Exception ignored) {
            }
        }
    }

    private void updatePlaybackService(
            boolean playing,
            boolean loading,
            boolean hasTrack,
            String title,
            String artist,
            @Nullable String artUrl,
            long posMs,
            long durMs
    ) {
        if (webView != null) {
            webView.keepAlive = playing || loading;
        }
        if (playing || loading || (hasTrack && playbackServiceActive)) {
            if (playing) {
                ensureNotificationPermissionOnFirstPlay();
            }
            boolean wasActive = playbackServiceActive;
            playbackServiceActive = true;
            Intent i = new Intent(this, PlaybackService.class);
            i.setAction((playing || loading) ? PlaybackService.ACTION_START : PlaybackService.ACTION_PAUSE);
            i.putExtra(PlaybackService.EXTRA_TITLE, title);
            i.putExtra(PlaybackService.EXTRA_ARTIST, artist);
            if (artUrl != null) {
                i.putExtra(PlaybackService.EXTRA_ART_URL, artUrl);
            }
            i.putExtra(PlaybackService.EXTRA_POS_MS, posMs);
            i.putExtra(PlaybackService.EXTRA_DUR_MS, durMs);
            i.putExtra(PlaybackService.EXTRA_LOADING, loading);
            try {
                if (!wasActive) {
                    ContextCompat.startForegroundService(this, i);
                } else {
                    startService(i);
                }
            } catch (Throwable t) {
                try {
                    ContextCompat.startForegroundService(this, i);
                } catch (Throwable ignored) {
                }
            }
        } else if (playbackServiceActive) {
            playbackServiceActive = false;
            Intent i = new Intent(this, PlaybackService.class);
            i.setAction(PlaybackService.ACTION_STOP);
            try {
                startService(i);
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) {
            webView.saveState(outState);
        }
    }

    @Override
    protected void onDestroy() {
        if (activeInstance.get() == this) {
            activeInstance.clear();
        }
        if (playbackServiceActive) {
            playbackServiceActive = false;
            stopService(new Intent(this, PlaybackService.class));
        }
        BeatnestStateStore.updateBasicPlayback(this, false, null, null);
        BeatnestWidgetManager.updateAllWidgets(this);
        if (webView != null) {
            webView.keepAlive = false;
            webView.destroy();
        }
        super.onDestroy();
    }

    public class BeatnestBridge {
        @JavascriptInterface
        public void share(String title, String text, String url) {
            runOnUiThread(() -> {
                Intent shareIntent = new Intent(Intent.ACTION_SEND);
                shareIntent.setType("text/plain");
                shareIntent.putExtra(Intent.EXTRA_SUBJECT, title);
                String body = (text != null && !text.isEmpty() ? text + "\n" : "") + (url != null ? url : APP_URL);
                shareIntent.putExtra(Intent.EXTRA_TEXT, body);
                startActivity(Intent.createChooser(shareIntent, "Share via"));
            });
        }

        @JavascriptInterface
        public void setPlaybackState(boolean playing, String title, String artist) {
            runOnUiThread(() -> {
                BeatnestStateStore.updateBasicPlayback(MainActivity.this, playing, title, artist);
                updatePlaybackService(playing, false, playing, title, artist, null, 0L, 0L);
                BeatnestWidgetManager.updateAllWidgets(MainActivity.this);
            });
        }

        @JavascriptInterface
        public void syncWidgetState(String jsonState) {
            runOnUiThread(() -> {
                BeatnestStateStore.WidgetState state = BeatnestStateStore.saveFromJson(MainActivity.this, jsonState);
                boolean loading = false;
                boolean hasTrack = state.playing;
                try {
                    JSONObject j = new JSONObject(jsonState);
                    loading = j.optBoolean("loading", false);
                    hasTrack = j.optBoolean("hasTrack", state.playing);
                } catch (Exception ignored) {
                }
                updatePlaybackService(state.playing, loading, hasTrack, state.title, state.artist, state.artUrl, state.progressMs, state.durationMs);
                BeatnestWidgetManager.updateAllWidgets(MainActivity.this);
            });
        }

        @JavascriptInterface
        public boolean canPinWidgets() {
            return BeatnestWidgetManager.canPinWidgets(MainActivity.this);
        }

        @JavascriptInterface
        public boolean pinWidget(String type) {
            boolean ok = BeatnestWidgetManager.pinWidget(MainActivity.this, type);
            runOnUiThread(() -> {
                if (ok) {
                    Toast.makeText(MainActivity.this, "Home screen par widget add confirm karein!", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(MainActivity.this, "Home screen ko long-press karke Widgets → BEATNEST chunein.", Toast.LENGTH_LONG).show();
                }
            });
            return ok;
        }

        @JavascriptInterface
        public void downloadAudio(String reqId, String urlStr) {
            if (reqId == null || urlStr == null || (!urlStr.startsWith("https://") && !urlStr.startsWith("http://"))) {
                runNativeDlJs("window.__bnNativeDlErr&&window.__bnNativeDlErr(" + JSONObject.quote(reqId != null ? reqId : "") + ",'Invalid URL');");
                return;
            }
            String safeId = reqId.replaceAll("[^a-zA-Z0-9_-]", "");
            if (safeId.isEmpty()) {
                runNativeDlJs("window.__bnNativeDlErr&&window.__bnNativeDlErr(" + JSONObject.quote(reqId) + ",'Invalid ID');");
                return;
            }
            DL_POOL.execute(() -> {
                HttpURLConnection conn = null;
                try {
                    cleanOldDownloadCache();
                    String curUrl = urlStr;
                    for (int hop = 0; hop < 6; hop++) {
                        conn = (HttpURLConnection) new URL(curUrl).openConnection();
                        conn.setConnectTimeout(12000);
                        conn.setReadTimeout(45000);
                        conn.setInstanceFollowRedirects(false);
                        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 BEATNEST/8.1");
                        int code = conn.getResponseCode();
                        if (code >= 300 && code < 400) {
                            String loc = conn.getHeaderField("Location");
                            conn.disconnect();
                            if (loc == null || loc.isEmpty()) throw new IOException("Empty redirect");
                            curUrl = new URL(new URL(curUrl), loc).toString();
                            continue;
                        }
                        if (code < 200 || code >= 300) {
                            throw new IOException("HTTP " + code);
                        }
                        break;
                    }
                    if (conn == null) throw new IOException("Connection failed");

                    String rawCt = conn.getContentType();
                    String lowCt = rawCt != null ? rawCt.toLowerCase() : "";
                    if (lowCt.contains("html") || lowCt.contains("json") || lowCt.contains("text/plain")) {
                        throw new IOException("Non-audio response: " + lowCt);
                    }
                    String mime = normalizeAudioMime(rawCt, curUrl);
                    int total = conn.getContentLength();
                    File outFile = new File(getCacheDir(), "bn_dl_" + safeId);
                    long got = 0;
                    int lastPct = 0;
                    try (InputStream is = conn.getInputStream();
                         FileOutputStream fos = new FileOutputStream(outFile)) {
                        byte[] buf = new byte[16384];
                        int read;
                        while ((read = is.read(buf)) != -1) {
                            if (got == 0 && read >= 5) {
                                String head = new String(buf, 0, Math.min(32, read)).trim();
                                if (head.startsWith("<") || head.toLowerCase().startsWith("{\"error")) {
                                    throw new IOException("Invalid audio payload");
                                }
                            }
                            got += read;
                            if (got > 45L * 1024L * 1024L) {
                                throw new IOException("File too large");
                            }
                            fos.write(buf, 0, read);
                            if (total > 0) {
                                int pct = (int) Math.min(98, (got * 100L) / total);
                                if (pct - lastPct >= 4) {
                                    lastPct = pct;
                                    runNativeDlJs("window.__bnNativeDlProg&&window.__bnNativeDlProg(" + JSONObject.quote(reqId) + "," + pct + ");");
                                }
                            }
                        }
                    }
                    if (outFile.length() < 8192) {
                        //noinspection ResultOfMethodCallIgnored
                        outFile.delete();
                        throw new IOException("Audio response too small");
                    }
                    String localUrl = "https://" + APP_HOST + "/Beatnest/__native_dl/" + safeId + "?m=" + Uri.encode(mime);
                    runNativeDlJs("window.__bnNativeDlDone&&window.__bnNativeDlDone("
                            + JSONObject.quote(reqId) + ","
                            + JSONObject.quote(localUrl) + ","
                            + JSONObject.quote(mime) + ");");
                } catch (Exception e) {
                    runNativeDlJs("window.__bnNativeDlErr&&window.__bnNativeDlErr("
                            + JSONObject.quote(reqId) + ","
                            + JSONObject.quote(String.valueOf(e.getMessage())) + ");");
                } finally {
                    if (conn != null) conn.disconnect();
                }
            });
        }

        @JavascriptInterface
        public boolean beginExport(String exportId) {
            String safeId = exportId != null ? exportId.replaceAll("[^a-zA-Z0-9_-]", "") : "";
            if (safeId.isEmpty()) return false;
            File tmp = new File(getCacheDir(), "bn_exp_" + safeId);
            if (tmp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
            return true;
        }

        @JavascriptInterface
        public boolean appendExportChunk(String exportId, String b64Chunk) {
            String safeId = exportId != null ? exportId.replaceAll("[^a-zA-Z0-9_-]", "") : "";
            if (safeId.isEmpty() || b64Chunk == null) return false;
            File tmp = new File(getCacheDir(), "bn_exp_" + safeId);
            try (FileOutputStream fos = new FileOutputStream(tmp, true)) {
                byte[] bytes = Base64.decode(b64Chunk, Base64.DEFAULT);
                fos.write(bytes);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public String finishExport(String exportId, String fileName, String mime) {
            String safeId = exportId != null ? exportId.replaceAll("[^a-zA-Z0-9_-]", "") : "";
            File tmp = new File(getCacheDir(), "bn_exp_" + safeId);
            if (safeId.isEmpty() || !tmp.exists() || tmp.length() < 4096) return "";
            String cleanName = (fileName != null ? fileName : "beatnest_song.mp3")
                    .replaceAll("[\\\\/:*?\"<>|]+", "_")
                    .trim();
            if (cleanName.isEmpty()) cleanName = "beatnest_song.mp3";
            String safeMime = (mime != null && !mime.trim().isEmpty()) ? mime.trim() : "audio/mpeg";
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Audio.Media.DISPLAY_NAME, cleanName);
                    cv.put(MediaStore.Audio.Media.MIME_TYPE, safeMime);
                    cv.put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/Beatnest");
                    cv.put(MediaStore.Audio.Media.IS_MUSIC, 1);
                    cv.put(MediaStore.Audio.Media.IS_PENDING, 1);
                    Uri itemUri = getContentResolver().insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), cv);
                    if (itemUri == null) return "";
                    try (InputStream in = new FileInputStream(tmp);
                         OutputStream out = getContentResolver().openOutputStream(itemUri)) {
                        if (out == null) return "";
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                    }
                    cv.clear();
                    cv.put(MediaStore.Audio.Media.IS_PENDING, 0);
                    getContentResolver().update(itemUri, cv, null, null);
                    return "Music/Beatnest/" + cleanName;
                } else {
                    File dir = getExternalFilesDir(Environment.DIRECTORY_MUSIC);
                    if (dir != null && (dir.exists() || dir.mkdirs())) {
                        File dest = new File(dir, cleanName);
                        try (InputStream in = new FileInputStream(tmp);
                             FileOutputStream out = new FileOutputStream(dest)) {
                            byte[] buf = new byte[16384];
                            int n;
                            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                        }
                        return dest.getAbsolutePath();
                    }
                }
            } catch (Exception ignored) {
            } finally {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
            return "";
        }

        private void runNativeDlJs(String js) {
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed() && webView != null) {
                    webView.evaluateJavascript(js, null);
                }
            });
        }

        private String normalizeAudioMime(@Nullable String rawCt, String url) {
            String s = ((rawCt != null ? rawCt : "") + " " + url).toLowerCase();
            if (s.contains("mpeg") || s.contains(".mp3") || s.contains("mp3")) return "audio/mpeg";
            if (s.contains("ogg")) return "audio/ogg";
            if (s.contains("webm")) return "audio/webm";
            return "audio/mp4";
        }

        private void cleanOldDownloadCache() {
            File[] files = getCacheDir().listFiles();
            if (files == null) return;
            long cutoff = System.currentTimeMillis() - 15 * 60 * 1000L;
            for (File f : files) {
                String n = f.getName();
                if ((n.startsWith("bn_dl_") || n.startsWith("bn_exp_")) && f.lastModified() < cutoff) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        }
    }
}
