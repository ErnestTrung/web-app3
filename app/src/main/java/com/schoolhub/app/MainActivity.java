package com.schoolhub.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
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

    private float startX = 0f;
    private float startY = 0f;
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

        // Disable nested scrolling to avoid conflicts with our manual scroll handling
        webView.setNestedScrollingEnabled(false);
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

        webView.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    startX = event.getX();
                    startY = event.getY();
                    // Ask the webpage if the touch landed inside a scroll container
                    String js = "(function(){" +
                            "  var el = document.elementFromPoint(" + event.getX() / getResources().getDisplayMetrics().density + "," + event.getY() / getResources().getDisplayMetrics().density + ");" +
                            "  while(el) {" +
                            "    if(el.scrollHeight > el.clientHeight || el.scrollWidth > el.clientWidth) {" +
                            "      Android.setSwipeEnabled(false); return;" +
                            "    }" +
                            "    el = el.parentElement;" +
                            "  }" +
                            "  Android.setSwipeEnabled(true);" +
                            "})();";
                    webView.evaluateJavascript(js, null);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    swipeRefresh.setEnabled(!webView.canScrollVertically(-1) && webView.getScrollY() <= 0);
                    break;
            }
            return false;
        });

        webView.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void setSwipeEnabled(boolean enabled) {
                runOnUiThread(() -> swipeRefresh.setEnabled(enabled));
            }
        }, "Android");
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

            // Inject a blocking style tag as early as possible so the
            // navbar/sidebar never renders at full height before our JS runs.
            String earlyJs =
                    "(function(){" +
                            "  var s=document.getElementById('__sh_early');" +
                            "  if(s) return;" +
                            "  s=document.createElement('style');" +
                            "  s.id='__sh_early';" +
                            "  s.innerHTML=" +
                            "    '.navbar,.cmc-breadcrumb,.sidebar-top,.sidebar-menu," +
                            "     .sidebar-menu-item,.sidebar-menu-sub,.header,#header," +
                            "     .cmc-header,.main-header,.top-bar,[role=banner]" +
                            "     {display:none!important;height:0!important;max-height:0!important;" +
                            "      overflow:hidden!important;margin:0!important;padding:0!important;}';" +
                            "  (document.head||document.documentElement).appendChild(s);" +
                            "})();";
            view.evaluateJavascript(earlyJs, null);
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
            // Override CSS variables at root — fixes hundreds of elements at once
            ":root{" +
            "--dask-blue:#4F8EF7!important;" +        // was #223771
            "--orange:#F97316!important;" +            // was #f8843d
            "--light-gray:#111827!important;" +        // was #f0f3fd
            "--light-blue:#1a2235!important;" +        // was #b2c2f0
            "--light-blue-text:#8896B3!important;" +   // was #96aae0
            "--light-blue-bg:#1E293B!important;" +     // was #3c5398
            "--sub-menu-text:#818CF8!important;" +     // was #5a7adb
            "--green:#34D399!important;" +
            "--red:#F87171!important;" +
            "}" +

            // Base - Ensure no top padding/margin is pushing content down
            "html,body{background:#0A0F1E!important;color:#EEF2FF!important;margin:0!important;padding:0!important;height:auto!important;min-height:100%!important}" +
//            "form,#form1,.wrapper,#ctl00_divContent,.main-content,.cmc-page{background-color:#0A0F1E!important;margin:0!important;padding:0!important;height:auto!important;min-height:100%!important;display:block!important}" +
//            ".cmc-page{color:#EEF2FF!important}" +

            // Navbar & Sidebar (hidden — we use bottom nav) - force zero dimensions
//            ".navbar,.cmc-breadcrumb,.sidebar-top,.sidebar-menu,.sidebar-menu-item,.sidebar-menu-sub,.header,#header,.cmc-header,.main-header,.top-bar{display:none!important;width:0!important;height:0!important;margin:0!important;padding:0!important;border:0!important;visibility:hidden!important;position:absolute!important;overflow:hidden!important}" +
//            "*[style*='position:fixed']{position:relative!important;top:auto!important;left:auto!important;right:auto!important;}" +
//            ".navbar,.cmc-header,.main-header,.top-bar,.header,#header{position:static!important;top:0!important;height:0!important;max-height:0!important;overflow:hidden!important;}" +
//            "*[style*='position:sticky']{position:relative!important;top:auto!important;}" +
//            "[role='banner']{display:none!important;}" +
//            ".table-content{width:100%!important;padding:8px!important}" +
//            // After your existing navbar/sidebar hide block (around line 270), add:
//            ".left-sidebar{display:none!important;width:0!important;max-width:0!important;}" +
//            ".content-page{margin-left:0!important;padding-left:0!important;width:100%!important;max-width:100%!important;left:0!important;}" +
//            "#main-content-wrapper{margin-left:0!important;padding-left:0!important;width:100%!important;}" +

            // Main content area
            ".box-shadow{background:#111827!important;box-shadow:0 0 20px rgba(0,0,0,0.5)!important;border-radius:10px!important}" +
            ".dashboad-item-box{background:#111827!important;border-color:rgba(79,142,247,0.3)!important}" +
            ".cmc-con-before{background:transparent!important}" +
            ".cmc-breadcrumb{background:#111827!important}" +
            ".cmc-breadcrumb ul li,.cmc-breadcrumb ul li a{color:#8896B3!important}" +
            ".cmc-breadcrumb ul li:last-child{color:#4F8EF7!important;font-weight:600!important}" +
            ".cmc-main-title,.table-title{color:#EEF2FF!important}" +

            // Tables
            "table{background:transparent!important}" +
            "thead,thead tr{background:transparent!important}" +
            "th{background:#1E293B!important;color:#EEF2FF!important;border-color:rgba(255,255,255,0.08)!important}" +
            "td{background:#111827!important;color:#EEF2FF!important;border-color:rgba(255,255,255,0.06)!important}" +
            "tr:nth-child(even) td{background:#162032!important}" +
            "tr:hover td{background:#1a2e4a!important}" +
            ".bg-f1,.bg-f4,.bg-f9,.bg-aa,.bg-e1{background:#1a2235!important}" +

            // Cards / panels
            ".card,.panel,.well{background:#111827!important;border-color:rgba(255,255,255,0.07)!important;color:#EEF2FF!important}" +
            ".card-header,.panel-heading{background:#1a2235!important;border-color:rgba(255,255,255,0.07)!important;color:#EEF2FF!important}" +
            ".block-label{color:#fff!important}" +  // bg handled via --orange var override

            // Modals
            ".modal-content,.modal-header,.modal-footer,.modal-body{background:#111827!important;color:#EEF2FF!important;border-color:rgba(255,255,255,0.08)!important}" +
            ".modal-title{color:#EEF2FF!important}" +
            ".modal-header .btn-close{filter:invert(1)!important}" +
            ".title-center-line span{background:#111827!important;color:#EEF2FF!important}" +

            // Inputs
            "input,select,textarea,.form-control,.form-select,.search-form{background:#1E293B!important;color:#EEF2FF!important;border-color:rgba(255,255,255,0.12)!important}" +
            "input::placeholder{color:#4A5568!important}" +
            "select option{background:#1E293B!important;color:#EEF2FF!important}" +
            ".form-check-input{background-color:#1E293B!important;border-color:#4F8EF7!important}" +
            ".select2-selection,.select2-container .select2-selection--single{background:#1E293B!important;border-color:rgba(255,255,255,0.12)!important;color:#EEF2FF!important}" +
            ".select2-dropdown,.select2-results{background:#1E293B!important;border-color:rgba(255,255,255,0.12)!important;color:#EEF2FF!important}" +
            ".select2-results__option--highlighted{background:#4F8EF7!important}" +

            // Buttons
            ".btn{border-color:rgba(255,255,255,0.12)!important}" +
            ".btn-cmc,.btn-dask-blue,.btn-login,.btn-orange{background:#4F8EF7!important;color:#fff!important;border-color:#4F8EF7!important}" +
            ".btn-outline-dask-blue{color:#4F8EF7!important;border-color:#4F8EF7!important;background:transparent!important}" +
            ".btn-outline-orange{color:#F97316!important;border-color:#F97316!important;background:transparent!important}" +
            ".btn-white,.btn-light-blue{background:#1E293B!important;color:#EEF2FF!important;border-color:rgba(255,255,255,0.12)!important}" +
            ".btn-g-inlist{background:#1E293B!important;color:#8896B3!important}" +

            // Accordion
            ".accordion-item,.accordion-button{background:#111827!important;color:#EEF2FF!important;border-color:rgba(255,255,255,0.07)!important}" +
            ".accordion-button:not(.collapsed){background:#1a2235!important;color:#4F8EF7!important}" +
            ".transcrip-accordion .accordion-item .header:not(.collapsed){background:#1a2235!important;color:#4F8EF7!important}" +

            // Tabs
            ".nav-link{color:#8896B3!important}" +
            ".nav-link.active,.nav-link:hover{color:#F97316!important}" +
            ".tabs-scores .nav-link.active{background:#111827!important;border-color:rgba(255,255,255,0.07)!important rgba(255,255,255,0.07)!important #0A0F1E!important}" +

            // Hardcoded white backgrounds from specific components
            ".finance-dashboard-item,.classroom-button,.box-filter,.money-class-detail," +
            ".search-term .search-form,.cmc-breadcrumb,.bg-classroom,.bg-classroom-2{background:#111827!important;color:#EEF2FF!important}" +
            ".finace-total,.cmc-question-item{background:#1a2235!important}" +
            ".classroom-button{border-color:#1a2235!important}" +
            ".cmc-con-before{background:transparent!important}" +

            // Finance status badges
            ".finance-startus{background:#1E293B!important}" +
            ".finance-startus::before{border-left-color:#1E293B!important}" +
            ".finance-startus.complate{background:#065f46!important}" +
            ".finance-startus.complate::before{border-left-color:#065f46!important}" +
            ".finance-startus.debt{background:#7f1d1d!important}" +
            ".finance-startus.debt::before{border-left-color:#7f1d1d!important}" +
            ".finance-startus.residual{background:#1e3a5f!important}" +
            ".finance-startus.residual::before{border-left-color:#1e3a5f!important}" +

            // Paging / misc utility
            ".color-66,.text-66{color:#8896B3!important}" +
            ".color-dask-blue{color:#4F8EF7!important}" +
            ".color-orange{color:#F97316!important}" +
            ".border-dask-blue{border-color:#4F8EF7!important}" +
            ".bg-dask-blue{background-color:#1a2e4a!important}" +
            ".bg-f1{background:#1a2235!important}" +
            "hr{border-color:rgba(255,255,255,0.08)!important}" +
            ".border-e1,.border-cc,.border-r-cc{border-color:rgba(255,255,255,0.08)!important}" +

            // Scrollbars
            "::-webkit-scrollbar{width:4px;height:4px;background:transparent}" +
            "::-webkit-scrollbar-thumb{background:rgba(255,255,255,0.15);border-radius:4px}" +
            "::-webkit-scrollbar-track{background:transparent}" +

            // ── Timetable ──
            ".lich-canhan,.one-door{overflow-x:auto!important;overflow-y:visible!important;-webkit-overflow-scrolling:touch!important;width:100%!important;display:block!important;height:auto!important}" +
            ".calendar-week-table{min-width:820px!important;padding:8px!important}" +
            ".date-header{background:#111827!important;border-bottom:1px solid rgba(255,255,255,0.1)!important;padding-right:0!important}" +
            ".date-header .day{font-size:18px!important;color:#EEF2FF!important;line-height:22px!important}" +
            ".date-header .text{font-size:11px!important;color:#8896B3!important;padding-bottom:6px!important}" +
            ".date-body{background:#0A0F1E!important}" +
            ".hour-row{border-bottom:1px solid rgba(255,255,255,0.04)!important;background:transparent!important}" +
            ".hour-row::before{background-color:rgba(255,255,255,0.05)!important}" +
            ".hour-row::after{background-color:rgba(255,255,255,0.07)!important}" +
            ".date .hour-row{color:#4A5568!important;font-size:11px!important;font-weight:500!important}" +
            ".day-of-week{background:transparent!important}" +
            ".day-of-week::after{background-color:rgba(255,255,255,0.07)!important}" +
            ".btnLichHoc{background:#1a3a5c!important;border-radius:6px!important;border:1px solid rgba(79,142,247,0.35)!important;border-left:3px solid #4F8EF7!important}" +
            ".btnLichHoc .task-header{display:none!important}" +
            ".btnLichHoc .task-description{background:transparent!important;color:#CBD5E1!important;font-size:10px!important;line-height:1.4!important;height:100%!important;max-height:none!important;-webkit-line-clamp:unset!important;overflow:visible!important;padding:5px!important;display:flex!important;flex-direction:column!important;align-items:flex-start!important;justify-content:flex-start!important;word-break:break-word!important}" +
            ".btnLichThi{background:#2d1515!important;border-radius:6px!important;border:1px solid rgba(248,113,113,0.35)!important;border-left:3px solid #F87171!important}" +
            ".btnLichThi .task-header{background:transparent!important;color:#FCA5A5!important;max-height:none!important}" +
            ".btnLichThi .task-header .title{font-size:10px!important;font-weight:600!important;color:#FCA5A5!important;-webkit-line-clamp:3!important;white-space:normal!important}" +
            ".btnLichThi .task-header .task-date{font-size:10px!important;color:#FDA4AF!important;line-height:1.3!important}" +
            ".btnLichThi .task-description{background:transparent!important;color:#FCA5A5!important;font-size:10px!important;-webkit-line-clamp:unset!important;overflow:visible!important;height:auto!important;padding:3px 5px!important;word-break:break-word!important}" +
            ".eval,.student-num{display:none!important}";

        String js = "(function(){" +
            "var s=document.getElementById('__sh_dark');" +
            "if(!s){s=document.createElement('style');s.id='__sh_dark';document.head.appendChild(s);}" +
            "s.innerHTML='" + css.replace("'", "\\'") + "';" +
            
            // Flatten nested scroll containers to ensure 'scrollY' works correctly
//            "var flatten = function() {" +
//            "  var targets = ['.wrapper', '.main-content', '#ctl00_divContent', 'form', '.cmc-page', 'body', 'html', '.left-sidebar', '.content-page', '#main-content-wrapper'];" +
//            "  targets.forEach(function(sel) {" +
//            "    var elements = (sel === 'body' || sel === 'html') ? [document[sel]] : document.querySelectorAll(sel);" +
//            "    elements.forEach(function(el) {" +
//            "      if (!el) return;" +
//            "      el.style.setProperty('height', 'auto', 'important');" +
//            "      el.style.setProperty('overflow', 'visible', 'important');" +
//            "      el.style.setProperty('padding-top', '0', 'important');" +
//            "      el.style.setProperty('padding', '0', 'important');" +
//            "      el.style.setProperty('margin-top', '0', 'important');" +
//            "      el.style.setProperty('margin', '0', 'important');" +
//            "    });" +
//            "  });" +
//            "  var fixed = document.querySelectorAll('[style*=\"position:fixed\"],[style*=\"position: fixed\"]');" +
//            "  fixed.forEach(function(el) {" +
//            "    if(el.offsetHeight > 0 && el.offsetHeight < 300) {" +
//            "      el.style.setProperty('display', 'none', 'important');" +
//            "    }" +
//            "  });" +
//            "  window.scrollTo(0,0);" +
//            "  var sidebar = document.querySelector('.left-sidebar');" +
//            "  if(sidebar){" +
//            "    sidebar.style.setProperty('display','none','important');" +
//            "    sidebar.style.setProperty('width','0','important');" +
//            "    sidebar.style.setProperty('max-width','0','important');" +
//            "    sidebar.style.setProperty('overflow','hidden','important');" +
//            "  }" +
//            "  var cp = document.querySelector('.content-page');" +
//            "  if(cp){" +
//            "    cp.style.setProperty('margin-left','0','important');" +
//            "    cp.style.setProperty('padding-left','0','important');" +
//            "    cp.style.setProperty('width','100%','important');" +
//            "  }" +
//            "};" +
//            "flatten();" +
//            "var restoreScroll = function(){" +
//            "  document.querySelectorAll('.lich-canhan,.one-door,.table-responsive,.overflow-auto').forEach(function(el){" +
//            "    el.style.removeProperty('overflow');" +
//            "    el.style.setProperty('overflow-x','auto','important');" +
//            "    el.style.setProperty('overflow-y','visible','important');" +
//            "    el.style.setProperty('height','auto','important');" +
//            "    el.style.setProperty('max-height','none','important');" +
//            "  });" +
//            "};" +
//            "restoreScroll();" +
//            "setTimeout(function(){ flatten(); restoreScroll(); },100);" +
//            "setTimeout(function(){ flatten(); restoreScroll(); },500);" +
//            "setTimeout(function(){ flatten(); restoreScroll(); },2000);" +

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

        // Set viewport so the page scales to fit the screen width by default
        // This helps the timetable show more columns without needing to scroll
        String viewportJs = "(function(){" +
            "var m=document.querySelector('meta[name=viewport]');" +
            "if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}" +
            "m.content='width=device-width,initial-scale=1.0,maximum-scale=3.0,user-scalable=yes';" +
            "})()";
        view.evaluateJavascript(viewportJs, null);
    }

    @Override protected void onPause()  { super.onPause();  webView.onPause(); }
    @Override protected void onResume() { super.onResume(); webView.onResume(); }
}
