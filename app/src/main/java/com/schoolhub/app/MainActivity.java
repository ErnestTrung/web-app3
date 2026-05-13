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
        webView.setNestedScrollingEnabled(true);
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
        
        // Disable SwipeRefresh by default, only enable it when we are likely at the top
        // This prevents it from hijacking scrolls in the middle of the page
        swipeRefresh.setEnabled(true);
        
        swipeRefresh.setOnChildScrollUpCallback((parent, child) -> {
            // canScrollVertically(-1) checks if the view can be scrolled up (i.e., there is content above)
            // If it can scroll up, we return true to DISALLOW the swipe-to-refresh gesture.
            return webView.canScrollVertically(-1) || webView.getScrollY() > 0;
        });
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
                // Force dark backgrounds everywhere aggressively
                "*, *::before, *::after{box-sizing:border-box!important}" +
                        "body,html{background:#0A0F1E!important;color:#EEF2FF!important;min-height:101vh!important;height:auto!important;overflow:visible!important}" +
                        "div,section,article,main,aside,header,footer,nav,form,li,ul,ol,span,p,h1,h2,h3,h4,h5,h6{color:inherit!important}" +
                        // White/light backgrounds → dark
                        // Inline white bg override removed - was breaking overlay display:none //
                        // Global surface overrides
                        ".card,.panel,.box,.well,.alert,.list-group-item,.dropdown-menu,.popover,.tooltip-inner,.modal-content,.nav,.navbar,.breadcrumb,.page-header,.jumbotron,.thumbnail{background:#111827!important;border-color:rgba(255,255,255,0.08)!important;color:#EEF2FF!important}" +
                        ".card-body,.card-footer,.panel-body,.panel-footer{background:#111827!important;color:#EEF2FF!important}" +
                        ".card-header,.panel-heading{background:#1a2235!important;border-color:rgba(255,255,255,0.08)!important;color:#EEF2FF!important}" +
                        // Tables
                        "table,thead,tbody,tfoot,tr,th,td{background-color:#111827!important;color:#EEF2FF!important;border-color:rgba(255,255,255,0.08)!important}" +
                        "tr:nth-child(even) td,tr:nth-child(even) th{background-color:#1a2235!important}" +
                        "th{background-color:#1E293B!important;font-weight:600!important}" +
                        // Inputs
                        "input,select,textarea,button.btn-default,.form-control{background:#1E293B!important;color:#EEF2FF!important;border:1px solid rgba(255,255,255,0.12)!important;border-radius:6px!important}" +
                        "input::placeholder,textarea::placeholder{color:#4A5568!important}" +
                        ".btn-primary,.btn-info{background:#4F8EF7!important;border-color:#4F8EF7!important;color:#fff!important}" +
                        ".btn-danger{background:#F87171!important;border-color:#F87171!important;color:#fff!important}" +
                        ".btn-success{background:#34D399!important;border-color:#34D399!important;color:#fff!important}" +
                        // Nav/sidebar
                        ".sidebar,.main-sidebar,.left-sidebar{display:none!important}" +
                        ".content-wrapper,.main-content,.wrapper,.container-fluid,.page-content{margin-left:0!important;padding-left:6px!important;padding-right:6px!important;width:100%!important;background:#0A0F1E!important;color:#EEF2FF!important}" +
                        ".navbar,header,.topbar,.header{background:#111827!important;border-color:rgba(255,255,255,0.07)!important;color:#EEF2FF!important}" +
                        ".navbar-brand,.nav-link,.navbar-nav .nav-item a{color:#EEF2FF!important}" +
                        ".breadcrumb,.breadcrumb-item,.breadcrumb-item a{background:transparent!important;color:#8896B3!important}" +
                        ".breadcrumb-item.active{color:#4F8EF7!important}" +
                        // Links
                        "a{color:#4F8EF7!important}" +
                        "a:hover{color:#818CF8!important}" +
                        // Scrollbars
                        "::-webkit-scrollbar{width:4px;height:4px;background:transparent}" +
                        "::-webkit-scrollbar-thumb{background:rgba(255,255,255,0.15);border-radius:4px}" +
                        // ── Timetable: outer scroll container ──
                        ".lich-canhan,.one-door,.register-school{overflow-x:auto!important;-webkit-overflow-scrolling:touch!important;width:100%!important;display:block!important}" +
                        // Make the week table wide enough for 7 cols + time col at readable size
                        ".calendar-week-table{min-width:820px!important;padding:8px!important}" +
                        // Date header row
                        ".date-header{background:#111827!important;border-bottom:1px solid rgba(255,255,255,0.1)!important;padding-right:0!important}" +
                        ".date-header .day{font-size:18px!important;color:#EEF2FF!important;line-height:22px!important}" +
                        ".date-header .text{font-size:11px!important;color:#8896B3!important;padding-bottom:6px!important}" +
                        // Date body: keep the site's own height/scroll, just fix colors
                        ".date-body{background:#0A0F1E!important;border-color:rgba(255,255,255,0.06)!important}" +
                        ".date-body::-webkit-scrollbar-track{background:#111827!important}" +
                        ".date-body::-webkit-scrollbar-thumb{background:#334155!important}" +
                        // Hour rows and grid lines
                        ".hour-row{border-bottom:1px solid rgba(255,255,255,0.04)!important;background:transparent!important}" +
                        ".hour-row::before{background-color:rgba(255,255,255,0.05)!important}" +
                        ".hour-row::after{background-color:rgba(255,255,255,0.07)!important}" +
                        ".date .hour-row{color:#4A5568!important;font-size:11px!important;font-weight:500!important}" +
                        // Day columns
                        ".day-of-week{background:transparent!important}" +
                        ".day-of-week::after{background-color:rgba(255,255,255,0.07)!important}" +
                        // ── Task blocks: normal class (btnLichHoc) ──
                        ".btnLichHoc{background:#1a3a5c!important;border-radius:6px!important;border:1px solid rgba(79,142,247,0.35)!important;border-left:3px solid #4F8EF7!important}" +
                        // task-header for classes: hide it (no useful info, description has everything)
                        ".btnLichHoc .task-header{display:none!important}" +
                        // task-description: override the hardcoded white bg — this was the white box
                        ".btnLichHoc .task-description{background:transparent!important;color:#CBD5E1!important;font-size:10px!important;line-height:1.4!important;height:100%!important;max-height:none!important;-webkit-line-clamp:unset!important;overflow:visible!important;padding:5px!important;display:flex!important;flex-direction:column!important;align-items:flex-start!important;justify-content:flex-start!important;word-break:break-word!important}" +
                        // ── Task blocks: exam (btnLichThi) ──
                        ".btnLichThi{background:#2d1515!important;border-radius:6px!important;border:1px solid rgba(248,113,113,0.35)!important;border-left:3px solid #F87171!important}" +
                        ".btnLichThi .task-header{background:transparent!important;color:#FCA5A5!important;max-height:none!important}" +
                        ".btnLichThi .task-header .title{font-size:10px!important;font-weight:600!important;color:#FCA5A5!important;-webkit-line-clamp:3!important;white-space:normal!important}" +
                        ".btnLichThi .task-header .task-date{font-size:10px!important;color:#FDA4AF!important;line-height:1.3!important}" +
                        ".btnLichThi .task-description{background:transparent!important;color:#FCA5A5!important;font-size:10px!important;-webkit-line-clamp:unset!important;overflow:visible!important;height:auto!important;padding:3px 5px!important;word-break:break-word!important}" +
                        // Hide eval widget and student count badge
                        ".eval,.student-num{display:none!important}";

        String js = "(function(){" +
            "var s=document.getElementById('__sh_dark');" +
            "if(!s){s=document.createElement('style');s.id='__sh_dark';document.head.appendChild(s);}" +
            "s.innerHTML='" + css.replace("'", "\\'") + "';" +
            "var rows=document.querySelectorAll('.hour-row');" +
            "rows.forEach(function(r){" +
            "  if(!r.querySelector('.task')){" +
            "    r.style.setProperty('height','18px','important');" +
            "    r.style.setProperty('min-height','18px','important');" +
            "    r.style.setProperty('overflow','hidden','important');" +
            "  } else {" +
            "    r.style.setProperty('min-height','80px','important');" +
            "  }" +
            "});" +
            "setTimeout(function(){" +
            "  document.querySelectorAll('.overlay').forEach(function(el){" +
            "    if(el.style.display!=='none' && el.querySelector('.spinner,.loading')){" +
            "      el.style.setProperty('display','none','important');" +
            "    }" +
            "  });" +
            "},3000);" +
            "})()";
        view.evaluateJavascript(js, null);

        // Hide any loading overlays the site may have left visible
        String hideOverlayJs = "(function(){" +
            "var overlays = document.querySelectorAll('.overlay,.loading,.loader,.loading-overlay,.page-loader,.spinner-overlay,.modal-loading');" +
            "overlays.forEach(function(el){" +
            "  if(!el.classList.contains('__sh_keep')) el.style.setProperty('display','none','important');" +
            "});" +
            "})()";
        view.evaluateJavascript(hideOverlayJs, null);

        // Set viewport so the page scales to fit the screen width by default
        // This helps the timetable show more columns without needing to scroll
        String viewportJs = "(function(){" +
            "var m=document.querySelector('meta[name=viewport]');" +
            "if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}" +
            "m.content='width=device-width,initial-scale=1.0,maximum-scale=3.0,user-scalable=yes';" +
            "})()";
        view.evaluateJavascript(viewportJs, null);
    }

    @Override
    public void onBackPressed() {
        if (webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override protected void onPause()  { super.onPause();  webView.onPause(); }
    @Override protected void onResume() { super.onResume(); webView.onResume(); }
}
