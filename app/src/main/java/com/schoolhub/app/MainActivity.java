package com.schoolhub.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Bundle;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.bottomnavigation.BottomNavigationView;

public class MainActivity extends AppCompatActivity {

    private static final String URL_HOME = "https://iu.cmcu.edu.vn/congthongtin/Index.aspx#";

    // JS that reads the sidebar at runtime and fires the correct onclick
    // We find each link by its stable href="#anchor" and call its onclick directly.
    // Falls back to clicking the element if onclick isn't found.
    private static final String JS_NAV_TEMPLATE =
        "(function(){" +
        "  var el = document.querySelector('a[href=\"%s\"]');" +
        "  if (!el) { console.warn('SchoolHub: nav element not found for %s'); return; }" +
        "  var oc = el.getAttribute('onclick');" +
        "  if (oc) { eval(oc); } else { el.click(); }" +
        "})();";

    // Stable href anchors — these never change
    private static final String ANCHOR_HOME     = "#";         // home uses the accordion click
    private static final String ANCHOR_GRADES   = "#diemhoc";
    private static final String ANCHOR_SCHEDULE = "#lichhoc";
    private static final String ANCHOR_FINANCE  = "#tinhhinhhocphi";
    private static final String ANCHOR_PROFILE  = "#hoso";

    // Home is special — click the sidebar header which always has class refeshtrangchu
    private static final String JS_HOME =
        "(function(){" +
        "  var el = document.querySelector('.refeshtrangchu a');" +
        "  if (el) { el.click(); } else {" +
        "    var h = document.querySelector('.sidebar-menu-header[href=\"#\"]');" +
        "    if (h) h.click();" +
        "  }" +
        "})();";

    private WebView webView;
    private ProgressBar progressBar;
    private SwipeRefreshLayout swipeRefresh;
    private BottomNavigationView bottomNav;
    private View offlineView;
    private boolean isLoggedIn = false;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        webView      = findViewById(R.id.webView);
        progressBar  = findViewById(R.id.progressBar);
        swipeRefresh = findViewById(R.id.swipeRefresh);
        bottomNav    = findViewById(R.id.bottomNav);
        offlineView  = findViewById(R.id.offlineView);

        setupWebView();
        setupBottomNav();
        setupSwipeRefresh();

        findViewById(R.id.retryBtn).setOnClickListener(v -> {
            if (isOnline()) {
                offlineView.setVisibility(View.GONE);
                webView.setVisibility(View.VISIBLE);
                webView.loadUrl(URL_HOME);
            } else {
                Toast.makeText(this, "Vẫn chưa có kết nối mạng", Toast.LENGTH_SHORT).show();
            }
        });

        if (isOnline()) {
            webView.loadUrl(URL_HOME);
        } else {
            showOffline();
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setTextZoom(100);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(webView, true);

        settings.setUserAgentString(
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"
        );

        webView.setWebViewClient(new SchoolWebViewClient());
        webView.setWebChromeClient(new SchoolWebChromeClient());
    }

    private void setupBottomNav() {
        setNavEnabled(false);

        bottomNav.setOnItemSelectedListener(item -> {
            if (!isLoggedIn) {
                Toast.makeText(this, "Vui lòng đăng nhập trước", Toast.LENGTH_SHORT).show();
                return false;
            }
            int id = item.getItemId();
            if      (id == R.id.nav_home)     injectNav(JS_HOME);
            else if (id == R.id.nav_grades)   injectNav(navJs(ANCHOR_GRADES));
            else if (id == R.id.nav_schedule) injectNav(navJs(ANCHOR_SCHEDULE));
            else if (id == R.id.nav_finance)  injectNav(navJs(ANCHOR_FINANCE));
            else if (id == R.id.nav_profile)  injectNav(navJs(ANCHOR_PROFILE));
            return true;
        });
    }

    // Build a JS snippet that finds the sidebar link by its stable href and fires its onclick
    private String navJs(String anchor) {
        return String.format(JS_NAV_TEMPLATE, anchor, anchor);
    }

    private void setupSwipeRefresh() {
        swipeRefresh.setColorSchemeColors(getColor(R.color.accent));
        swipeRefresh.setProgressBackgroundColorSchemeColor(getColor(R.color.surface));
        swipeRefresh.setOnRefreshListener(() -> webView.reload());
        swipeRefresh.setOnChildScrollUpCallback((parent, child) -> child.canScrollVertically(-1));
    }

    private void injectNav(String js) {
        if (isOnline()) webView.evaluateJavascript(js, null);
        else showOffline();
    }

    private void setNavEnabled(boolean enabled) {
        bottomNav.setAlpha(enabled ? 1f : 0.4f);
    }

    private void showOffline() {
        webView.setVisibility(View.GONE);
        offlineView.setVisibility(View.VISIBLE);
    }

    private boolean isOnline() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo info = cm.getActiveNetworkInfo();
        return info != null && info.isConnected();
    }

    private class SchoolWebViewClient extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            String url = request.getUrl().toString();
            if (url.contains("login.microsoftonline.com") || url.contains("login.microsoft.com")) {
                view.loadUrl(url);
                return true;
            }
            return false;
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            super.onPageStarted(view, url, favicon);
            progressBar.setVisibility(View.VISIBLE);
            swipeRefresh.setRefreshing(false);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            super.onPageFinished(view, url);
            progressBar.setVisibility(View.GONE);
            swipeRefresh.setRefreshing(false);
            CookieManager.getInstance().flush();

            boolean onPortal = url.contains("iu.cmcu.edu.vn/congthongtin")
                            && !url.contains("login.aspx")
                            && !url.contains("microsoftonline.com");

            if (onPortal && !isLoggedIn) {
                isLoggedIn = true;
                setNavEnabled(true);
            } else if (!onPortal && url.contains("login")) {
                isLoggedIn = false;
                setNavEnabled(false);
                bottomNav.setSelectedItemId(R.id.nav_home);
            }

            injectDarkMode(view);
        }

        @Override
        public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
            if (!isOnline()) showOffline();
        }
    }

    private class SchoolWebChromeClient extends WebChromeClient {
        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            progressBar.setProgress(newProgress);
            progressBar.setVisibility(newProgress == 100 ? View.GONE : View.VISIBLE);
            if (newProgress == 100) {
                injectDarkMode(view);
            }
        }
    }

    private void injectDarkMode(WebView view) {
        String css =
            "body,html{background-color:#0A0F1E!important;color:#EEF2FF!important;min-height:101vh!important;height:auto!important;overflow:visible!important}" +
            "a{color:#4F8EF7!important}" +
            ".sidebar,.sidebar-menu{background:#111827!important;border-color:rgba(255,255,255,0.07)!important}" +
            ".sidebar-menu-item a,.sidebar-menu-header{color:#8896B3!important}" +
            ".sidebar-menu-item.active>a,.sidebar-menu-item a:hover{color:#4F8EF7!important;background:rgba(79,142,247,0.1)!important}" +
            ".content-wrapper,#main-content,#content,.main-content,.wrapper,.container-fluid,.main,.page-content,.main-panel,.m-content,.m-portlet__body{background:#0A0F1E!important;height:auto!important;overflow:visible!important;min-height:100%}" +
            "section,main,article,form{overflow:visible!important;height:auto!important}" +
            ".card,.panel,.box{background:#111827!important;border-color:rgba(255,255,255,0.07)!important;border-radius:10px!important}" +
            ".card-header,.panel-heading{background:#1a2235!important;border-color:rgba(255,255,255,0.07)!important;color:#EEF2FF!important}" +
            "table{border-color:rgba(255,255,255,0.08)!important}" +
            "th{background:#1E293B!important;color:#EEF2FF!important}" +
            "td{background:#111827!important;color:#EEF2FF!important;border-color:rgba(255,255,255,0.06)!important}" +
            "tr:nth-child(even) td{background:#1a2235!important}" +
            "input,select,textarea{background:#1E293B!important;color:#EEF2FF!important;border:1px solid rgba(255,255,255,0.12)!important;border-radius:6px!important}" +
            ".btn-primary{background:#4F8EF7!important;border-color:#4F8EF7!important}" +
            ".navbar,header{background:#111827!important;border-color:rgba(255,255,255,0.07)!important}" +
            "::-webkit-scrollbar{width:4px;height:4px;background:transparent}" +
            "::-webkit-scrollbar-thumb{background:rgba(255,255,255,0.15);border-radius:4px}" +
            ".lich-canhan,.calendar-week-table,.one-door{overflow-x:auto!important;-webkit-overflow-scrolling:touch!important;display:block!important;width:100%!important}" +
            ".datebody,.date-body{overflow-x:auto!important;-webkit-overflow-scrolling:touch!important}" +
            ".day-of-week{min-width:110px!important}" +
            ".hour-row{min-width:110px!important}" +
            ".date-header{overflow-x:auto!important;display:flex!important}" +
            ".sidebar,.main-sidebar,.left-sidebar{display:none!important}" +
            ".content-wrapper,.main-content,.wrapper{margin-left:0!important;padding-left:8px!important;padding-right:8px!important;width:100%!important}" +
            ".day-of-week,.hour-row{min-width:130px!important;width:130px!important}" +
            ".date-header .date{font-size:11px!important;font-weight:600!important;text-align:center!important;padding:4px 2px!important;color:#8896B3!important}" +
            ".date-header .date.active,.date-header .date.today{color:#4F8EF7!important;font-weight:700!important}" +
            ".task{border-radius:8px!important;padding:6px 8px!important;overflow:hidden!important;box-sizing:border-box!important;width:calc(100% - 4px)!important;cursor:pointer!important}" +
            ".btnLichHoc{background:#1a3a5c!important;border-left:3px solid #4F8EF7!important}" +
            ".btnLichHoc .task-header{display:none!important}" +
            ".btnLichHoc .task-description{display:flex!important;flex-direction:column!important;gap:2px!important;font-size:11px!important;line-height:1.4!important;color:#EEF2FF!important}" +
            ".btnLichThi{background:#3b1a1a!important;border-left:3px solid #F87171!important}" +
            ".btnLichThi .task-header .text .title{font-size:11px!important;font-weight:600!important;color:#FCA5A5!important;display:block!important;white-space:normal!important;line-height:1.3!important}" +
            ".btnLichThi .task-header .text .task-date{font-size:10px!important;color:#FDA4AF!important;margin-top:2px!important}" +
            ".btnLichThi .task-description{font-size:10px!important;color:#FCA5A5!important;margin-top:3px!important;opacity:0.85!important}" +
            ".eval{display:none!important}" +
            ".task-description{white-space:normal!important;word-break:break-word!important;overflow:visible!important;height:auto!important;max-height:none!important}" +
            ".task-header{margin-bottom:3px!important}";

        String js = "(function(){" +
            "var s=document.getElementById('__sh_dark');" +
            "if(!s){s=document.createElement('style');s.id='__sh_dark';document.head.appendChild(s);}" +
            "s.innerHTML='" + css.replace("'", "\\'") + "';" +
            "})()";
        view.evaluateJavascript(js, null);
    }

    @Override
    public void onBackPressed() {
        if (webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override protected void onPause()  { super.onPause();  webView.onPause(); }
    @Override protected void onResume() { super.onResume(); webView.onResume(); }
}
