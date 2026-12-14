package dev.huiai.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowInsets;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedDispatcher;

public class MainActivity extends Activity {
    private FrameLayout root;
    private WebView browser;
    private String site;
    private static final int CHOOSE_DOCUMENT = 42;
    private ValueCallback<Uri[]> pendingUpload;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(246, 247, 244));
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets space = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(space.left, space.top, space.right, space.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleBack);
        }
        site = BuildConfig.SITE.isEmpty() ? getPreferences(MODE_PRIVATE).getString("site", "") : BuildConfig.SITE;
        if (site.isEmpty()) showSetup("");
        else if (BuildConfig.DEBUG && site.equals("http://127.0.0.1:8081")) openSite(site);
        else openSite(Site.origin(site));
    }

    private void showSetup(String error) {
        destroyBrowser();
        root.removeAllViews();
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setGravity(Gravity.CENTER_VERTICAL);
        int gap = (int) (24 * getResources().getDisplayMetrics().density);
        form.setPadding(gap, gap, gap, gap);
        TextView title = new TextView(this);
        title.setText("HUI-AI");
        title.setTextSize(32);
        title.setTextColor(Color.rgb(33, 87, 72));
        form.addView(title);
        TextView prompt = new TextView(this);
        prompt.setText(error.isEmpty() ? "输入已部署的 HUI-AI 网站地址" : error);
        prompt.setPadding(0, gap, 0, gap);
        form.addView(prompt);
        EditText address = new EditText(this);
        address.setSingleLine(true);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setHint("https://ai.example.com");
        address.setText(site);
        address.setEnabled(BuildConfig.SITE.isEmpty());
        form.addView(address);
        Button connect = new Button(this);
        connect.setText(error.isEmpty() ? "连接" : "重新连接");
        connect.setOnClickListener(view -> {
            try {
                openSite(Site.origin(address.getText().toString()));
            } catch (IllegalArgumentException invalid) {
                address.setError("请输入 HTTPS 域名，可带端口，请勿填写路径或参数");
            }
        });
        form.addView(connect);
        if (BuildConfig.DEBUG && BuildConfig.SITE.isEmpty()) {
            Button usb = new Button(this);
            usb.setText("USB 调试连接本机 8081");
            usb.setOnClickListener(view -> openSite("http://127.0.0.1:8081"));
            form.addView(usb);
        }
        scroll.addView(form);
        root.addView(scroll);
    }

    private void openSite(String origin) {
        site = origin;
        root.removeAllViews();
        browser = new WebView(this);
        WebSettings settings = browser.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        CookieManager.getInstance().setAcceptThirdPartyCookies(browser, false);
        browser.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (view != browser || pendingUpload != null) return false;
                Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                try {
                    pendingUpload = callback;
                    startActivityForResult(picker, CHOOSE_DOCUMENT);
                    return true;
                } catch (ActivityNotFoundException unavailable) {
                    pendingUpload = null;
                    return false;
                }
            }
        });
        browser.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri url = request.getUrl();
                if (site.equals(url.getScheme() + "://" + url.getEncodedAuthority())) return false;
                if (!"https".equalsIgnoreCase(url.getScheme())) return true;
                if (request.isForMainFrame() && request.hasGesture()) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, url));
                    } catch (ActivityNotFoundException ignored) {
                        Toast.makeText(MainActivity.this, "请安装浏览器后打开链接", Toast.LENGTH_SHORT).show();
                    }
                }
                return true;
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (view == browser && request.isForMainFrame()) showSetup("无法连接，请检查网络和网站地址");
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
                if (view == browser && request.isForMainFrame()) showSetup("网站访问失败，HTTP " + response.getStatusCode());
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (view == browser && BuildConfig.SITE.isEmpty() && url.startsWith(site + "/")) {
                    getPreferences(MODE_PRIVATE).edit().putString("site", site).apply();
                }
            }
        });
        root.addView(browser);
        browser.loadUrl(site + "/");
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    private void handleBack() {
        if (browser == null) {
            finish();
            return;
        }
        WebView current = browser;
        current.evaluateJavascript("(() => { const el = document.querySelector('dialog[open] .dialog-actions button') || document.querySelector('.kb header button, "
            + ".sidebar[data-open=true] .drawer-close'); if (!el) return false; el.click(); return true; })()", handled -> {
            if (current != browser || "true".equals(handled) || isFinishing()) return;
            if (browser.canGoBack()) browser.goBack();
            else if (BuildConfig.SITE.isEmpty()) {
                new AlertDialog.Builder(this).setTitle("HUI-AI")
                    .setPositiveButton("退出", (dialog, which) -> finish())
                    .setNeutralButton("切换网站", (dialog, which) -> showSetup(""))
                    .setNegativeButton("取消", null).show();
            } else finish();
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != CHOOSE_DOCUMENT || pendingUpload == null) return;
        Uri uri = resultCode == RESULT_OK && data != null ? data.getData() : null;
        ValueCallback<Uri[]> callback = pendingUpload;
        pendingUpload = null;
        callback.onReceiveValue(uri != null && "content".equals(uri.getScheme()) ? new Uri[]{uri} : null);
    }

    private void destroyBrowser() {
        if (pendingUpload != null) {
            pendingUpload.onReceiveValue(null);
            pendingUpload = null;
        }
        if (browser == null) return;
        WebView previous = browser;
        browser = null;
        root.removeView(previous);
        previous.destroy();
    }

    @Override
    protected void onDestroy() {
        destroyBrowser();
        super.onDestroy();
    }
}
