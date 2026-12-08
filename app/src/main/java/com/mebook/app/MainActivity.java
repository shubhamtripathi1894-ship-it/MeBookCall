package com.mebook.app;

import android.Manifest;
import android.app.Dialog;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Message;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    private WebView webView;
    private Dialog activeAuthDialog;
    private ValueCallback<Uri[]> uploadMessage;
    private GeolocationPermissions.Callback geoCallback;
    private String geoOrigin;

    private static final int FILECHOOSER_RESULTCODE = 1;
    private static final int PERMISSION_REQ_CODE = 101;
    private static final int GEO_PERMISSION_REQ_CODE = 102;

    private String cleanBrowserUserAgent(String ua) {
        if (ua == null) return "";
        return ua.replace("; wv", "").replaceAll("Version/\\d+\\.\\d+\\s*", "");
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        requestAllAppPermissions();

        if (Build.VERSION.SDK_INT >= 34) {
            SharedPreferences sp = getSharedPreferences("mebook_prefs", MODE_PRIVATE);
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && !nm.canUseFullScreenIntent() && !sp.getBoolean("asked_fsi", false)) {
                sp.edit().putBoolean("asked_fsi", true).apply();
                try {
                    startActivity(new Intent("android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT", Uri.parse("package:" + getPackageName())));
                } catch (Exception ignored) {}
            }
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#171208"));

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#0D0A04"));
        root.addView(webView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().setStatusBarColor(Color.parseColor("#171208"));
            getWindow().setNavigationBarColor(Color.parseColor("#171208"));
        }
        WindowInsetsControllerCompat insetsController = new WindowInsetsControllerCompat(getWindow(), root);
        insetsController.setAppearanceLightStatusBars(false);
        insetsController.setAppearanceLightNavigationBars(false);

        // Status bar, Notch aur Navigation bar se takrane se bachane ke liye Safe Padding:
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, windowInsets) -> {
            Insets sysBars = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout()
            );
            Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            int bottom = Math.max(sysBars.bottom, ime.bottom);
            v.setPadding(sysBars.left, sysBars.top, sysBars.right, bottom);
            return WindowInsetsCompat.CONSUMED;
        });

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setGeolocationEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        }

        settings.setUserAgentString(cleanBrowserUserAgent(settings.getUserAgentString()));

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cm.setAcceptThirdPartyCookies(webView, true);
        }

        webView.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void setCurrentUserUid(String uid) {
                if (uid == null || uid.isEmpty()) return;
                getSharedPreferences("mebook_prefs", MODE_PRIVATE).edit().putString("uid", uid).apply();
                runOnUiThread(() -> {
                    if (activeAuthDialog != null && activeAuthDialog.isShowing()) {
                        try { activeAuthDialog.dismiss(); } catch (Exception ignored) {}
                        activeAuthDialog = null;
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        try { CookieManager.getInstance().flush(); } catch (Exception ignored) {}
                    }
                });
                pushTokenToWeb();
            }

            @JavascriptInterface
            public int getVersionCode() {
                return 8;
            }
        }, "MeBookAndroid");

        webView.setDownloadListener((url, userAgent, contentDisposition, mimetype, contentLength) -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Exception ignored) {}
        });

        webView.setWebViewClient(new WebViewClient() {
            private boolean handleUrl(String url) {
                if (url == null) return false;
                if (url.toLowerCase().contains(".pdf")) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                        return true;
                    } catch (Exception ignored) {}
                }
                if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("file://")) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception ignored) {}
                return true;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleUrl(request.getUrl().toString());
            }

            @SuppressWarnings("deprecation")
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrl(url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    try { CookieManager.getInstance().flush(); } catch (Exception ignored) {}
                }
                if (url != null && url.contains("mebook-rho.vercel.app")) {
                    pushTokenToWeb();
                    injectAuthFix(view);
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                if (req != null && req.isForMainFrame()) {
                    String html = "<html><body style='background:#0d0a04;color:#fff8e6;font-family:system-ui;display:flex;flex-direction:column;align-items:center;justify-content:center;height:100vh;text-align:center'>"
                        + "<h2 style='color:#f5d76e'>MeBook</h2><p>Please check your internet connection and tap Retry.</p>"
                        + "<button onclick=\"location.href='https://mebook-rho.vercel.app/'\" style='background:#f5d76e;color:#1a1200;border:0;padding:12px 24px;border-radius:12px;font-weight:700;font-size:15px'>Retry</button></body></html>";
                    view.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
                }
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    recreate();
                    return true;
                }
                return false;
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(() -> request.grant(request.getResources()));
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(final String origin, final GeolocationPermissions.Callback callback) {
                runOnUiThread(() -> {
                    boolean hasFine = ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
                    boolean hasCoarse = ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
                    if (hasFine || hasCoarse) {
                        callback.invoke(origin, true, false);
                    } else {
                        geoOrigin = origin;
                        geoCallback = callback;
                        ActivityCompat.requestPermissions(MainActivity.this,
                                new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                                GEO_PERMISSION_REQ_CODE);
                    }
                });
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> filePathCallback, FileChooserParams fileChooserParams) {
                if (uploadMessage != null) {
                    uploadMessage.onReceiveValue(null);
                }
                uploadMessage = filePathCallback;
                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                String[] accepts = fileChooserParams != null ? fileChooserParams.getAcceptTypes() : null;
                if (accepts != null && accepts.length == 1 && "image/*".equals(accepts[0])) {
                    intent.setType("image/*");
                } else {
                    intent.setType("*/*");
                    intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*", "application/pdf"});
                }
                try {
                    startActivityForResult(Intent.createChooser(intent, "Select Photo, Video or PDF"), FILECHOOSER_RESULTCODE);
                } catch (Exception e) {
                    uploadMessage = null;
                    return false;
                }
                return true;
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                WebView popView = new WebView(MainActivity.this);
                popView.setBackgroundColor(Color.parseColor("#0D0A04"));
                WebSettings popSettings = popView.getSettings();
                popSettings.setJavaScriptEnabled(true);
                popSettings.setDomStorageEnabled(true);
                popSettings.setDatabaseEnabled(true);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    popSettings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
                }
                popSettings.setSupportMultipleWindows(false);
                popSettings.setJavaScriptCanOpenWindowsAutomatically(true);
                popSettings.setUserAgentString(cleanBrowserUserAgent(popSettings.getUserAgentString()));

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    cm.setAcceptThirdPartyCookies(popView, true);
                }

                LinearLayout box = new LinearLayout(MainActivity.this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setBackgroundColor(Color.parseColor("#171208"));

                ViewCompat.setOnApplyWindowInsetsListener(box, (v, windowInsets) -> {
                    Insets sb = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                    Insets im = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
                    v.setPadding(sb.left, sb.top, sb.right, Math.max(sb.bottom, im.bottom));
                    return WindowInsetsCompat.CONSUMED;
                });

                LinearLayout bar = new LinearLayout(MainActivity.this);
                bar.setOrientation(LinearLayout.HORIZONTAL);
                bar.setBackgroundColor(Color.parseColor("#171208"));
                bar.setPadding(24, 18, 24, 18);
                bar.setGravity(Gravity.CENTER_VERTICAL);

                TextView title = new TextView(MainActivity.this);
                title.setText("MeBook Secure Login");
                title.setTextColor(Color.parseColor("#F5D76E"));
                title.setTextSize(15);
                bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                Button closeBtn = new Button(MainActivity.this);
                closeBtn.setText("Close");
                closeBtn.setTextColor(Color.WHITE);
                closeBtn.setBackgroundColor(Color.parseColor("#A83232"));
                bar.addView(closeBtn);

                box.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                box.addView(popView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

                final Dialog dialog = new Dialog(MainActivity.this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
                dialog.setContentView(box);
                activeAuthDialog = dialog;
                dialog.setOnDismissListener(d -> {
                    if (activeAuthDialog == dialog) activeAuthDialog = null;
                    try { popView.stopLoading(); popView.destroy(); } catch (Exception ignored) {}
                });
                closeBtn.setOnClickListener(v -> {
                    if (dialog.isShowing()) dialog.dismiss();
                });
                dialog.show();

                popView.setDownloadListener((url, userAgent, contentDisposition, mimetype, contentLength) -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) {}
                });

                popView.setWebChromeClient(new WebChromeClient() {
                    @Override
                    public void onCloseWindow(WebView window) {
                        if (dialog.isShowing()) dialog.dismiss();
                    }
                });

                popView.setWebViewClient(new WebViewClient() {
                    private boolean hasVisitedAuth = false;

                    @Override
                    public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                        String u = req.getUrl().toString();
                        if (u.startsWith("tel:") || u.startsWith("mailto:") || u.startsWith("whatsapp:") || u.toLowerCase().contains(".pdf")) {
                            try {
                                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u)));
                                if (dialog.isShowing()) dialog.dismiss();
                                return true;
                            } catch (Exception ignored) {}
                        }
                        return false;
                    }

                    @Override
                    public void onPageStarted(WebView v, String url, Bitmap favicon) {
                        super.onPageStarted(v, url, favicon);
                        if (url != null && (url.contains("accounts.google.") || url.contains("google.com/signin") || url.contains("facebook.com") || url.contains("fb.com"))) {
                            hasVisitedAuth = true;
                        }
                        if (hasVisitedAuth && url != null && url.contains("/__/auth/handler")) {
                            runOnUiThread(() -> title.setText("Completing login, please wait..."));
                        }
                    }

                    @Override
                    public void onPageFinished(WebView v, String url) {
                        super.onPageFinished(v, url);
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                            try { CookieManager.getInstance().flush(); } catch (Exception ignored) {}
                        }
                        if (hasVisitedAuth && url != null && url.contains("mebook-rho.vercel.app")) {
                            if (dialog.isShowing()) dialog.dismiss();
                        }
                    }
                });

                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(popView);
                resultMsg.sendToTarget();
                return true;
            }
        });

        String startUrl = "https://mebook-rho.vercel.app/";
        String openChat = getIntent().getStringExtra("openChat");
        String acceptCall = getIntent().getStringExtra("acceptCall");
        if ((openChat != null && !openChat.isEmpty()) || (acceptCall != null && !acceptCall.isEmpty())) {
            startUrl += "?openChat=" + Uri.encode(openChat != null ? openChat : "")
                      + "&acceptCall=" + Uri.encode(acceptCall != null ? acceptCall : "");
        }
        webView.loadUrl(startUrl);
    }

    private void injectAuthFix(WebView view) {
        String js = "(function(){"
            + "if(window._mbNativeAuthFix)return;window._mbNativeAuthFix=true;"
            + "if(typeof auth!=='undefined'&&auth){"
            + "  auth.getRedirectResult().then(function(r){if(r&&r.user&&typeof showUp==='function')showUp(100,'Welcome!');}).catch(function(e){var er=document.getElementById('err');if(er&&e&&e.message)er.innerText=e.message;});"
            + "  window.loginGoogle=function(){var er=document.getElementById('err');if(er)er.innerText='Opening Google Sign-In...';var p=new firebase.auth.GoogleAuthProvider();p.setCustomParameters({prompt:'select_account'});auth.signInWithRedirect(p).catch(function(e){if(er)er.innerText=e.message;});};"
            + "  window.loginFacebook=function(){var er=document.getElementById('err');if(er)er.innerText='Opening Facebook Sign-In...';auth.signInWithRedirect(new firebase.auth.FacebookAuthProvider()).catch(function(e){if(er)er.innerText=e.message;});};"
            + "}"
            + "function addEmailBox(){"
            + "  if(typeof user!=='undefined'&&user)return;"
            + "  var er=document.getElementById('err');if(!er||document.getElementById('mbNativeEmailBox'))return;"
            + "  var card=er.closest('.card')||er.parentElement;if(!card)return;"
            + "  var d=document.createElement('div');d.id='mbNativeEmailBox';"
            + "  d.style.cssText='margin-top:12px;padding-top:12px;border-top:1px solid #2b220d';"
            + "  d.innerHTML='<div style=\"font-size:13px;font-weight:700;color:#f5d76e;margin-bottom:6px\">Email & Password Login</div>'"
            + "    +'<input id=\"mbEmIn\" type=\"email\" placeholder=\"Email\">'"
            + "    +'<input id=\"mbPwIn\" type=\"password\" placeholder=\"Password (min 6 chars)\">'"
            + "    +'<div style=\"display:flex;gap:8px;margin-top:10px\">'"
            + "    +'<button type=\"button\" id=\"mbEmBtn1\" class=\"gold\" style=\"margin-top:0;flex:1\">Sign In</button>'"
            + "    +'<button type=\"button\" id=\"mbEmBtn2\" class=\"out\" style=\"margin-top:0;flex:1\">Create Account</button></div>';"
            + "  card.appendChild(d);"
            + "  document.getElementById('mbEmBtn1').onclick=function(){var em=(document.getElementById('mbEmIn').value||'').trim(),pw=document.getElementById('mbPwIn').value||'';if(!em||!pw){er.innerText='Enter email and password';return;}er.innerText='Signing in...';auth.signInWithEmailAndPassword(em,pw).catch(function(e){er.innerText=e.message;});};"
            + "  document.getElementById('mbEmBtn2').onclick=function(){var em=(document.getElementById('mbEmIn').value||'').trim(),pw=document.getElementById('mbPwIn').value||'';if(!em||pw.length<6){er.innerText='Enter email & min 6-char password';return;}er.innerText='Creating account...';auth.createUserWithEmailAndPassword(em,pw).catch(function(e){er.innerText=e.message;});};"
            + "}"
            + "addEmailBox();setInterval(addEmailBox,700);"
            + "})();";
        view.evaluateJavascript(js, null);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            try { CookieManager.getInstance().flush(); } catch (Exception ignored) {}
        }
    }

    private void pushTokenToWeb() {
        try {
            Class<?> fmClass = Class.forName("com.google.firebase.messaging.FirebaseMessaging");
            Object fmInstance = fmClass.getMethod("getInstance").invoke(null);
            Object taskObj = fmClass.getMethod("getToken").invoke(fmInstance);
            Class<?> taskClass = Class.forName("com.google.android.gms.tasks.Task");
            Class<?> listenerClass = Class.forName("com.google.android.gms.tasks.OnCompleteListener");
            Object proxy = Proxy.newProxyInstance(
                listenerClass.getClassLoader(),
                new Class<?>[]{listenerClass},
                (p, method, args) -> {
                    if ("onComplete".equals(method.getName()) && args != null && args.length > 0) {
                        Object task = args[0];
                        boolean ok = Boolean.TRUE.equals(taskClass.getMethod("isSuccessful").invoke(task));
                        if (ok) {
                            Object res = taskClass.getMethod("getResult").invoke(task);
                            String token = res != null ? res.toString() : "";
                            if (!token.isEmpty()) {
                                getSharedPreferences("mebook_prefs", MODE_PRIVATE).edit().putString("fcm_token", token).apply();
                                runOnUiThread(() -> {
                                    if (webView != null) {
                                        webView.evaluateJavascript("if(window.onAndroidFcmToken){window.onAndroidFcmToken('" + token + "');}", null);
                                    }
                                });
                            }
                        }
                    }
                    return null;
                }
            );
            taskClass.getMethod("addOnCompleteListener", listenerClass).invoke(taskObj, proxy);
        } catch (Exception ignored) {}
    }

    private void requestAllAppPermissions() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return;
        List<String> needed = new ArrayList<>();
        String[] perms = new String[]{
                Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.MODIFY_AUDIO_SETTINGS,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
        };
        for (String p : perms) {
            if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED) {
                needed.add(p);
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            String notif = "android.permission.POST_NOTIFICATIONS";
            if (ContextCompat.checkSelfPermission(this, notif) != PackageManager.PERMISSION_GRANTED) {
                needed.add(notif);
            }
        }
        if (!needed.isEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toArray(new String[0]), PERMISSION_REQ_CODE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == GEO_PERMISSION_REQ_CODE && geoCallback != null) {
            boolean granted = false;
            for (int res : grantResults) {
                if (res == PackageManager.PERMISSION_GRANTED) {
                    granted = true;
                    break;
                }
            }
            geoCallback.invoke(geoOrigin, granted, false);
            geoCallback = null;
            geoOrigin = null;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILECHOOSER_RESULTCODE) {
            if (uploadMessage == null) return;
            Uri[] results = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
            if (results == null && resultCode == RESULT_OK && data != null) {
                if (data.getData() != null) {
                    results = new Uri[]{data.getData()};
                } else if (data.getClipData() != null) {
                    int count = data.getClipData().getItemCount();
                    results = new Uri[count];
                    for (int i = 0; i < count; i++) {
                        results[i] = data.getClipData().getItemAt(i).getUri();
                    }
                }
            }
            uploadMessage.onReceiveValue(results);
            uploadMessage = null;
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String openChat = intent.getStringExtra("openChat");
        String acceptCall = intent.getStringExtra("acceptCall");
        if (webView != null && ((openChat != null && !openChat.isEmpty()) || (acceptCall != null && !acceptCall.isEmpty()))) {
            String oc = openChat != null ? openChat : "";
            String ac = acceptCall != null ? acceptCall : "";
            webView.evaluateJavascript("if(window.handleNativeAction){window.handleNativeAction('" + oc + "','" + ac + "');}", null);
        }
    }

    @Override
    public void onBackPressed() {
        if (activeAuthDialog != null && activeAuthDialog.isShowing()) {
            activeAuthDialog.dismiss();
        } else if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
