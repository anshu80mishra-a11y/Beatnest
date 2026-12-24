package com.beatnest.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Message;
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

import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends AppCompatActivity {

    public static final String EXTRA_OPEN_TARGET = "open_target";
    public static final String EXTRA_FROM_WIDGET_CMD = "from_widget_cmd";

    private static final String APP_HOST = "anshu80mishra-a11y.github.io";
    private static final String APP_URL = "https://" + APP_HOST + "/Beatnest/";

    private static volatile WeakReference<MainActivity> activeInstance = new WeakReference<>(null);

    private WebView webView;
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
                    + "var last='';"
                    + "function syncPlay(){"
                    + "  if(window.__bnFullWidgetSync)return;"
                    + "  var p=document.body.classList.contains('playing');"
                    + "  var tEl=document.querySelector('#mini .meta b');"
                    + "  var aEl=document.querySelector('#mini .meta small');"
                    + "  var t=tEl?tEl.textContent:'';"
                    + "  var a=aEl?aEl.textContent:'';"
                    + "  var k=(p?'1':'0')+'|'+t+'|'+a;"
                    + "  if(k===last)return;"
                    + "  last=k;"
                    + "  try{window.BeatnestAndroid.setPlaybackState(p,t,a);}catch(e){}"
                    + "}"
                    + "new MutationObserver(syncPlay).observe(document.body,{attributes:true,attributeFilter:['class']});"
                    + "var mini=document.getElementById('mini');"
                    + "if(mini)new MutationObserver(syncPlay).observe(mini,{childList:true,subtree:true});"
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

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        activeInstance = new WeakReference<>(this);

        rootContainer = new FrameLayout(this);
        rootContainer.setBackgroundColor(Color.parseColor("#090B14"));

        webView = new WebView(this);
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

    private void updatePlaybackService(boolean playing, String title, String artist, @Nullable String artUrl) {
        if (playing) {
            ensureNotificationPermissionOnFirstPlay();
            playbackServiceActive = true;
            Intent i = new Intent(this, PlaybackService.class);
            i.setAction(PlaybackService.ACTION_START);
            i.putExtra(PlaybackService.EXTRA_TITLE, title);
            i.putExtra(PlaybackService.EXTRA_ARTIST, artist);
            if (artUrl != null) {
                i.putExtra(PlaybackService.EXTRA_ART_URL, artUrl);
            }
            try {
                ContextCompat.startForegroundService(this, i);
            } catch (Throwable ignored) {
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
                updatePlaybackService(playing, title, artist, null);
                BeatnestWidgetManager.updateAllWidgets(MainActivity.this);
            });
        }

        @JavascriptInterface
        public void syncWidgetState(String jsonState) {
            runOnUiThread(() -> {
                BeatnestStateStore.WidgetState state = BeatnestStateStore.saveFromJson(MainActivity.this, jsonState);
                updatePlaybackService(state.playing, state.title, state.artist, state.artUrl);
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
    }
}
