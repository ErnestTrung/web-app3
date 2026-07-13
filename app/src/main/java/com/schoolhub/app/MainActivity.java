package com.schoolhub.app;

import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.bottomnavigation.BottomNavigationView;

public class MainActivity extends AppCompatActivity {

    private static final String URL_HOME = "https://iu.cmcu.edu.vn/congthongtin/Index.aspx#";
    private static final int TIMETABLE_POLL_INTERVAL_MS = 250;
    private static final int TIMETABLE_MAX_POLL_ATTEMPTS = 32;

    private static final String JS_NAV_TEMPLATE =
            "(function(){" +
                    "  var el = document.querySelector('a[href=\"%s\"]');" +
                    "  if (!el) { console.warn('SchoolHub: nav element not found for %s'); return; }" +
                    "  var oc = el.getAttribute('onclick');" +
                    "  if (oc) { eval(oc); } else { el.click(); }" +
                    "})();";

    private static final String ANCHOR_HOME     = "#";
    private static final String ANCHOR_GRADES   = "#diemhoc";
    private static final String ANCHOR_SCHEDULE = "#lichhoc";
    private static final String ANCHOR_FINANCE  = "#tinhhinhhocphi";
    private static final String ANCHOR_PROFILE  = "#hoso";

    private static final String JS_HOME =
            "(function(){" +
                    "  var el = document.querySelector('.refeshtrangchu a');" +
                    "  if (el) { el.click(); } else {" +
                    "    var h = document.querySelector('.sidebar-menu-header[href=\"#\"]');" +
                    "    if (h) h.click();" +
                    "  }" +
                    "})();";

    private AccessibleWebView webView;
    private ProgressBar progressBar;
    private SwipeRefreshLayout swipeRefresh;
    private BottomNavigationView bottomNav;
    private View offlineView;
    private boolean isLoggedIn = false;

    // Ensures we navigate to home exactly once on first portal load, so the
    // SPA does not restore whatever section it was on when the app last closed.
    private boolean initialNavDone = false;
    private int timetableRequestGeneration = 0;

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
        setupBackNavigation();

        findViewById(R.id.retryBtn).setOnClickListener(v -> {
            if (isOnline()) {
                offlineView.setVisibility(View.GONE);
                webView.setVisibility(View.VISIBLE);
                webView.loadUrl(URL_HOME);
            } else {
                Toast.makeText(this, R.string.still_offline, Toast.LENGTH_SHORT).show();
            }
        });

        if (savedInstanceState != null && webView.restoreState(savedInstanceState) != null) {
            return;
        }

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
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setTextZoom(100);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new SchoolWebViewClient());
        webView.setWebChromeClient(new SchoolWebChromeClient());
        webView.setNestedScrollingEnabled(false);
    }

    private void setupBottomNav() {
        setNavEnabled(false);

        bottomNav.setOnItemSelectedListener(item -> {
            if (!isLoggedIn) {
                Toast.makeText(this, R.string.login_required, Toast.LENGTH_SHORT).show();
                return false;
            }
            int id = item.getItemId();
            // When leaving the schedule tab, tear down the custom overlay so
            // the native dark-mode skin is visible on all other pages.
            if (id != R.id.nav_schedule) {
                removeTimetableOverlay();
                cancelTimetableWork();
            }
            if      (id == R.id.nav_home)     injectNav(JS_HOME);
            else if (id == R.id.nav_grades)   injectNav(navJs(ANCHOR_GRADES));
            else if (id == R.id.nav_schedule) {
                injectNav(navJs(ANCHOR_SCHEDULE));
                // Poll until the site's AJAX render finishes, then build the overlay.
                int generation = beginTimetableWork();
                webView.postDelayed(() -> waitForTasksThenOverlay(webView, generation, 0), 300);
                monitorTimetableRebuild(webView, generation);
            }
            else if (id == R.id.nav_finance)  injectNav(navJs(ANCHOR_FINANCE));
            else if (id == R.id.nav_profile)  injectNav(navJs(ANCHOR_PROFILE));
            return true;
        });
    }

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
                    String js = "(function(){" +
                            "  var el = document.elementFromPoint(" + event.getX() / getResources().getDisplayMetrics().density + "," + event.getY() / getResources().getDisplayMetrics().density + ");" +
                            "  while(el) {" +
                            "    if(el.scrollHeight > el.clientHeight || el.scrollWidth > el.clientWidth) {" +
                            "      return false;" +
                            "    }" +
                            "    el = el.parentElement;" +
                            "  }" +
                            "  return true;" +
                            "})();";
                    webView.evaluateJavascript(js, value ->
                            swipeRefresh.setEnabled("true".equals(value)));
                    break;
                case MotionEvent.ACTION_UP:
                    v.performClick();
                case MotionEvent.ACTION_CANCEL:
                    swipeRefresh.setEnabled(!webView.canScrollVertically(-1) && webView.getScrollY() <= 0);
                    break;
            }
            return false;
        });

    }

    private void setupBackNavigation() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack();
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });
    }

    private void injectNav(String js) {
        if (!isOnline()) {
            showOffline();
            return;
        }
        if (PortalUrlPolicy.isAuthenticatedPortalUrl(webView.getUrl())) {
            webView.evaluateJavascript(js, null);
        }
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
        NetworkCapabilities capabilities = cm.getNetworkCapabilities(cm.getActiveNetwork());
        return capabilities != null
                && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    // ─── Timetable overlay ───────────────────────────────────────────────────
    // Instead of restyling the existing grid we hide it entirely and build a
    // fresh vertical day-view on top, populated by scraping the same DOM data
    // the site already rendered.  This keeps us independent of the site's
    // markup and gives us full control over the look.

    private void removeTimetableOverlay() {
        webView.evaluateJavascript(
                "(function(){" +
                        "  var o = document.getElementById('__sh_overlay');" +
                        "  if (o) o.remove();" +
                        "  var w = document.querySelector('.lich-canhan');" +
                        "  if (w) w.style.removeProperty('display');" +
                        "})();",
                null
        );
    }

    /**
     * Scrapes class data from the existing .btnLichHoc/.task elements that the
     * site has already rendered, then builds the custom dark-glass day-view UI
     * as a full-page overlay div (id="__sh_overlay") positioned over .lich-canhan.
     *
     * Data extraction strategy:
     *   - Walk every .day-of-week column (index = day-of-week, 0=Mon…6=Sun)
     *   - For each .task inside that column read:
     *       subject  → .title text
     *       time     → .task-date text  ("13:00 - 15:40 (Tiết 7-9)")
     *       color    → inline background-color style
     *       teacher  → .task-description text (site puts teacher/room there)
     *   - Collect the date strings from .date-header .day-of-week .day
     *   - Find which column carries today's date to pre-select it
     */
    private int beginTimetableWork() {
        return ++timetableRequestGeneration;
    }

    private void cancelTimetableWork() {
        timetableRequestGeneration++;
    }

    private boolean isScheduleActive(WebView view, int generation) {
        return generation == timetableRequestGeneration
                && bottomNav.getSelectedItemId() == R.id.nav_schedule
                && PortalUrlPolicy.isPortalUrl(view.getUrl());
    }

    /**
     * Polls the portal DOM until its AJAX timetable render is ready. This keeps
     * the original adaptive timing without exposing a JavaScript interface to
     * every frame in the WebView.
     */
    private void waitForTasksThenOverlay(WebView view, int generation, int attempt) {
        if (!isScheduleActive(view, generation)) return;

        view.evaluateJavascript(
                "Boolean(document.querySelector('.date-body .task'))",
                ready -> {
                    if (!isScheduleActive(view, generation)) return;
                    if ("true".equals(ready) || attempt >= TIMETABLE_MAX_POLL_ATTEMPTS) {
                        view.postDelayed(() -> {
                            if (isScheduleActive(view, generation)) injectTimetableOverlay(view);
                        }, 150);
                    } else {
                        view.postDelayed(
                                () -> waitForTasksThenOverlay(view, generation, attempt + 1),
                                TIMETABLE_POLL_INTERVAL_MS);
                    }
                });
    }

    /** Watches for week-arrow redraws requested by the injected timetable UI. */
    private void monitorTimetableRebuild(WebView view, int generation) {
        if (!isScheduleActive(view, generation)) return;

        view.evaluateJavascript(
                "(function(){var rebuild=window.__shTimetableNeedsRebuild===true;"
                        + "window.__shTimetableNeedsRebuild=false;return rebuild;})()",
                rebuild -> {
                    if (!isScheduleActive(view, generation)) return;
                    if ("true".equals(rebuild)) {
                        waitForTasksThenOverlay(view, generation, 0);
                    }
                    view.postDelayed(
                            () -> monitorTimetableRebuild(view, generation),
                            TIMETABLE_POLL_INTERVAL_MS);
                });
    }

    private void injectTimetableOverlay(WebView view) {
        if (!PortalUrlPolicy.isAuthenticatedPortalUrl(view.getUrl())) return;
        // language=JavaScript
        String js =

                // ── 1. Collect raw data from the site's DOM ──────────────────────────
                "(function(){" +

                        // Abort silently if the timetable isn't on screen yet
                        "var lichCanhan = document.querySelector('.lich-canhan');" +
                        "if (!lichCanhan) return;" +

                        // Hide the original grid so only our overlay is visible
                        "lichCanhan.style.display = 'none';" +

                        // Remove any previous overlay (e.g. after swipe-refresh)
                        "var old = document.getElementById('__sh_overlay');" +
                        "if (old) old.remove();" +

                        // Grab date strings from the header row (Mon…Sun)
                        "var headerCols = document.querySelectorAll('.date-header .day-of-week');" +
                        "var dates = [];" +
                        "headerCols.forEach(function(c){ dates.push(c.querySelector('.day') ? c.querySelector('.day').textContent.trim() : ''); });" +

                        // Determine today — the site marks the column with .today-col
                        "var todayIdx = -1;" +
                        "headerCols.forEach(function(c, i){ if (c.classList.contains('today-col')) todayIdx = i; });" +
                        "if (todayIdx < 0) todayIdx = 0;" +

                        // Walk each day column and harvest task cards
                        "var bodyCols = document.querySelectorAll('.date-body .day-of-week');" +
                        "var weeks = [];" +  // weeks[i] = array of {subject,period,timeStart,timeEnd,color,teacher,room}
                        "bodyCols.forEach(function(col){" +
                        "  var tasks = [];" +
                        "  col.querySelectorAll('.task').forEach(function(t){" +
                        "    var titleEl = t.querySelector('.title');" +
                        "    var dateEl  = t.querySelector('.task-date');" +
                        "    var descEl  = t.querySelector('.task-description');" +
                        "    var subject = titleEl ? titleEl.textContent.trim() : '';" +
                        "    var timeStr = dateEl  ? dateEl.textContent.trim()  : '';" +
                        // The description innerHTML is structured with <br> tags as delimiters:
                        //   "CourseCode-sem-yr(Group).ClassType<br><br><br>Room<br>Teacher<div class=eval>..."
                        // textContent collapses all of that into one unreadable blob, so we use innerHTML
                        // and split on <br> before stripping the remaining tags.
                        "    var rawHtml = descEl ? descEl.innerHTML : '';" +
                        "    rawHtml = rawHtml.replace(/<div[\\s\\S]*/i, '');" +      // drop .eval widget
                        "    var brParts = rawHtml" +
                        "      .split(/<br\\s*\\/?>/i)" +
                        "      .map(function(s){ return s.replace(/<[^>]+>/g,'').trim(); })" +
                        "      .filter(Boolean);" +
                        // brParts[0] = "SubjectCode-sem-yr(Group).ClassType"
                        // brParts[1] = Room  (e.g. "VPC2-502", "GDTC1")
                        // brParts[2] = Teacher (may be absent for PE / some classes)
                        "    var codeLine  = brParts[0] || '';" +
                        "    var room      = brParts[1] || '';" +
                        "    var teacher   = brParts[2] || '';" +
                        // Extract group and classType from the code line: "...(Group).ClassType"
                        "    var group = '', classType = '';" +
                        "    var grpM = codeLine.match(/\\(([^)]+)\\)\\.?(.*)$/);" +
                        "    if (grpM) { group = grpM[1]; classType = grpM[2].trim(); }" +
                        // Raw color from inline style e.g. "background-color: rgb(212,159,58)"
                        "    var rawStyle   = t.getAttribute('style') || '';" +
                        "    var colorMatch = rawStyle.match(/background-color\\s*:\\s*([^;!]+)/);" +
                        "    var color      = colorMatch ? colorMatch[1].trim() : '#2f55a4';" +
                        "    var colorProbe = document.createElement('span');" +
                        "    colorProbe.style.color = color;" +
                        "    color = colorProbe.style.color || '#2f55a4';" +
                        // Parse "13:00 - 15:40 (Tiết 7-9)"
                        "    var timeStart = '', timeEnd = '', period = '';" +
                        "    var tm = timeStr.match(/([\\d:]+)\\s*-\\s*([\\d:]+)\\s*\\(([^)]+)\\)/);" +
                        "    if (tm){ timeStart=tm[1]; timeEnd=tm[2]; period=tm[3].trim(); }" +
                        "    if (subject) tasks.push({subject:subject,period:period,timeStart:timeStart,timeEnd:timeEnd,color:color,group:group,classType:classType,teacher:teacher,room:room});" +
                        "  });" +
                        "  weeks.push(tasks);" +
                        "});" +

                        // Also scrape the "no detail" course list
                        "var noDetailItems = [];" +
                        "document.querySelectorAll('#tblTKBKhongLichChiTiet tbody tr').forEach(function(tr){" +
                        "  var code = tr.querySelector('td');" +
                        "  if (code) noDetailItems.push(code.textContent.trim());" +
                        "});" +

                        // ── 2. Build the overlay HTML ─────────────────────────────────────────
                        "var overlay = document.createElement('div');" +
                        "overlay.id = '__sh_overlay';" +

                        // Inject the stylesheet once
                        "var styleEl = document.createElement('style');" +
                        "styleEl.textContent = " +
                        "  '@import url(\\'https://fonts.googleapis.com/css2?family=DM+Sans:wght@400;500;600&family=DM+Mono:wght@400;500&display=swap\\');'" +
                        "  + ':root{'" +
                        "  + '--sh-bg:#0d1117;--sh-surface:#161b26;--sh-surface2:#1e2535;--sh-surface3:#252e42;'" +
                        "  + '--sh-accent:#4a7cf7;--sh-accent2:#6b96ff;'" +
                        "  + '--sh-text:#e8edf8;--sh-muted:#7a8aaa;--sh-muted2:#4a566e;'" +
                        "  + '--sh-border:rgba(255,255,255,0.08);--sh-border2:rgba(255,255,255,0.14);'" +
                        "  + '--sh-glass:rgba(255,255,255,0.06);--sh-gb:rgba(255,255,255,0.13);'" +
                        "  + '--sh-r:14px;'" +
                        "  + '}'" +
                        "  + '#__sh_overlay{position:relative;width:100%;min-height:100vh;background:var(--sh-bg);font-family:\\'DM Sans\\',sans-serif;font-size:14px;color:var(--sh-text);-webkit-font-smoothing:antialiased}'" +
                        "  + '#__sh_overlay *{box-sizing:border-box;margin:0;padding:0}'" +
                        // Section header
                        "  + '.sh-section-bar{padding:16px 16px 4px;display:flex;align-items:center;justify-content:space-between}'" +
                        "  + '.sh-section-left{display:flex;align-items:center;gap:8px;font-size:15px;font-weight:600;color:var(--sh-text)}'" +
                        "  + '.sh-section-left svg{color:var(--sh-accent2)}'" +
                        "  + '.sh-week-arrows{display:flex;gap:6px}'" +
                        "  + '.sh-arrow-btn{background:var(--sh-glass);border:1px solid var(--sh-gb);border-radius:9px;width:30px;height:30px;display:flex;align-items:center;justify-content:center;cursor:pointer;color:var(--sh-muted);font-size:16px;line-height:1;user-select:none}'" +
                        "  + '.sh-arrow-btn:hover{background:var(--sh-surface3);color:var(--sh-text)}'" +
                        "  + '.sh-week-label{padding:4px 16px 14px;font-size:12px;color:var(--sh-muted);font-family:\\'DM Mono\\',monospace}'" +
                        // Day pills
                        "  + '.sh-pills{display:flex;gap:7px;padding:0 16px 18px;overflow-x:auto;scrollbar-width:none;-webkit-overflow-scrolling:touch}'" +
                        "  + '.sh-pills::-webkit-scrollbar{display:none}'" +
                        "  + '.sh-pill{flex-shrink:0;display:flex;flex-direction:column;align-items:center;gap:3px;padding:9px 11px 8px;border-radius:16px;border:1px solid var(--sh-gb);background:var(--sh-glass);cursor:pointer;min-width:46px;-webkit-backdrop-filter:blur(8px);backdrop-filter:blur(8px)}'" +
                        "  + '.sh-pill:hover{background:rgba(255,255,255,0.10);border-color:rgba(255,255,255,0.22)}'" +
                        "  + '.sh-pill .sh-dow{font-size:10px;font-weight:600;letter-spacing:.6px;color:var(--sh-muted);text-transform:uppercase}'" +
                        "  + '.sh-pill .sh-num{font-size:19px;font-weight:600;color:var(--sh-text);font-family:\\'DM Mono\\',monospace;line-height:1}'" +
                        "  + '.sh-pill .sh-dot{width:5px;height:5px;border-radius:50%;background:var(--sh-muted2);margin-top:1px;opacity:0}'" +
                        "  + '.sh-pill.sh-has .sh-dot{opacity:1;background:var(--sh-accent2)}'" +
                        "  + '.sh-pill.sh-today{background:linear-gradient(160deg,rgba(74,124,247,0.28),rgba(74,124,247,0.12));border-color:rgba(74,124,247,0.55)}'" +
                        "  + '.sh-pill.sh-today .sh-dow{color:var(--sh-accent2)}'" +
                        "  + '.sh-pill.sh-today .sh-num{color:#fff}'" +
                        "  + '.sh-pill.sh-today .sh-dot{background:var(--sh-accent2)}'" +
                        "  + '.sh-pill.sh-sel:not(.sh-today){background:rgba(255,255,255,0.11);border-color:rgba(255,255,255,0.28)}'" +
                        "  + '.sh-pill.sh-sel .sh-dow{color:var(--sh-text)}'" +
                        // Schedule cards
                        "  + '.sh-schedule{padding:0 16px 20px}'" +
                        "  + '.sh-block{display:flex;gap:10px;margin-bottom:10px;align-items:stretch}'" +
                        "  + '.sh-time-col{width:42px;flex-shrink:0;display:flex;flex-direction:column;align-items:flex-end;padding-top:5px;gap:2px}'" +
                        "  + '.sh-t{font-size:11px;font-weight:500;color:var(--sh-muted);font-family:\\'DM Mono\\',monospace;white-space:nowrap}'" +
                        "  + '.sh-t2{font-size:10px;color:var(--sh-muted2);font-family:\\'DM Mono\\',monospace}'" +
                        "  + '.sh-card{flex:1;border-radius:var(--sh-r);padding:13px 15px;position:relative;overflow:hidden;cursor:pointer;border:1px solid rgba(255,255,255,0.10)}'" +
                        "  + '.sh-card:hover{border-color:rgba(255,255,255,0.20)}'" +
                        "  + '.sh-gloss{position:absolute;top:0;left:0;right:0;height:50%;background:linear-gradient(180deg,rgba(255,255,255,0.08),rgba(255,255,255,0));border-radius:var(--sh-r) var(--sh-r) 0 0;pointer-events:none}'" +
                        "  + '.sh-stripe{position:absolute;left:0;top:0;bottom:0;width:4px;background:rgba(255,255,255,0.25);border-radius:4px 0 0 4px}'" +
                        "  + '.sh-subject{font-size:14px;font-weight:600;color:#fff;line-height:1.35;margin-bottom:8px;padding-right:4px}'" +
                        "  + '.sh-meta{display:flex;gap:6px;flex-wrap:wrap}'" +
                        "  + '.sh-badge{background:rgba(0,0,0,0.22);border:1px solid rgba(255,255,255,0.16);color:rgba(255,255,255,0.88);font-size:10px;font-weight:600;padding:3px 9px;border-radius:20px;display:flex;align-items:center;gap:4px;letter-spacing:.2px}'" +
                        "  + '.sh-teacher{font-size:11px;color:rgba(255,255,255,0.62);margin-top:8px;font-weight:500}'" +
                        "  + '.sh-empty{text-align:center;padding:52px 0 32px;color:var(--sh-muted)}'" +
                        "  + '.sh-empty-icon{font-size:38px;color:var(--sh-muted2);margin-bottom:12px}'" +
                        // No-detail section
                        "  + '.sh-no-detail{margin:4px 16px 24px;border-radius:var(--sh-r);border:1px dashed var(--sh-border2);padding:13px 16px;background:rgba(255,255,255,0.03)}'" +
                        "  + '.sh-nd-title{font-size:11px;font-weight:600;color:var(--sh-muted);margin-bottom:9px;letter-spacing:.5px;text-transform:uppercase}'" +
                        "  + '.sh-nd-item{font-size:13px;color:var(--sh-accent2);font-weight:500;padding:6px 0;border-bottom:1px solid var(--sh-border)}'" +
                        "  + '.sh-nd-item:last-child{border:none;padding-bottom:0}';" +
                        "document.head.appendChild(styleEl);" +

                        // ── 3. Encode data as JSON and embed into the overlay's dataset ───────
                        "overlay.dataset.weeks = JSON.stringify(weeks);" +
                        "overlay.dataset.dates = JSON.stringify(dates);" +
                        "overlay.dataset.today = String(todayIdx);" +
                        "overlay.dataset.nodetail = JSON.stringify(noDetailItems);" +

                        // ── 4. Render initial HTML (section bar + pills + schedule) ───────────
                        "function buildDayLabel(dateStr) {" +
                        "  var m = dateStr.match(/(\\d+)\\/(\\d+)\\/(\\d+)/);" +
                        "  if (!m) return dateStr;" +
                        "  var months = ['tháng 1','tháng 2','tháng 3','tháng 4','tháng 5','tháng 6','tháng 7','tháng 8','tháng 9','tháng 10','tháng 11','tháng 12'];" +
                        "  return m[1] + ' ' + months[parseInt(m[2],10)-1] + ' ' + m[3];" +
                        "}" +
                        "var DOW_SHORT = ['CN','T2','T3','T4','T5','T6','T7'];" +
                        // Map column index (0=Mon…6=Sun) to display weekday abbreviation
                        // The site's columns run Mon(0)…Sun(6), matching JS Date.getDay() shifted by -1
                        "var DOW_LABELS = ['T2','T3','T4','T5','T6','T7','CN'];" +

                        "function getNum(dateStr){ var m=dateStr.match(/(\\d+)\\//); return m?m[1]:''; }" +

                        "function esc(value) {" +
                        "  return String(value == null ? '' : value)" +
                        "    .replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;')" +
                        "    .replace(/\"/g,'&quot;').replace(/'/g,'&#39;');" +
                        "}" +

                        "function renderPills(sel) {" +
                        "  var html = '<div class=\"sh-pills\" id=\"sh-pills\">';" +
                        "  dates.forEach(function(d, i){" +
                        "    var has    = weeks[i] && weeks[i].length > 0;" +
                        "    var today  = i === todayIdx;" +
                        "    var isSelc = i === sel;" +
                        "    var cls    = 'sh-pill' + (has?' sh-has':'') + (today?' sh-today':'') + (isSelc?' sh-sel':'');" +
                        "    html += '<div class=\"'+cls+'\" data-idx=\"'+i+'\">';" +
                        "    html += '<span class=\"sh-dow\">'+DOW_LABELS[i]+'</span>';" +
                        "    html += '<span class=\"sh-num\">'+esc(getNum(d))+'</span>';" +
                        "    html += '<span class=\"sh-dot\"></span>';" +
                        "    html += '</div>';" +
                        "  });" +
                        "  html += '</div>';" +
                        "  return html;" +
                        "}" +

                        "function renderSchedule(sel) {" +
                        "  var tasks = (weeks[sel] || []);" +
                        "  if (!tasks.length) {" +
                        "    return '<div class=\"sh-schedule\"><div class=\"sh-empty\"><div class=\"sh-empty-icon\">☕</div><div>Không có lịch học hôm nay</div></div></div>';" +
                        "  }" +
                        "  var html = '<div class=\"sh-schedule\">';" +
                        "  tasks.forEach(function(c){" +
                        "    html += '<div class=\"sh-block\">';" +
                        "    html += '<div class=\"sh-time-col\"><span class=\"sh-t\">'+esc(c.timeStart)+'</span><span class=\"sh-t2\">'+esc(c.timeEnd)+'</span></div>';" +
                        "    html += '<div class=\"sh-card\" style=\"background:'+esc(c.color)+'\">';" +
                        "    html += '<div class=\"sh-gloss\"></div><div class=\"sh-stripe\"></div>';" +
                        "    html += '<div class=\"sh-subject\">'+esc(c.subject)+'</div>';" +
                        "    html += '<div class=\"sh-meta\">';" +
                        "    if (c.period) html += '<span class=\"sh-badge\">⏱ '+esc(c.period)+'</span>';" +
                        "    if (c.room)   html += '<span class=\"sh-badge\">📍 '+esc(c.room)+'</span>';" +
                        "    html += '</div>';" +
                        "    if (c.teacher) html += '<div class=\"sh-teacher\">👤 '+esc(c.teacher)+'</div>';" +
                        "    html += '</div></div>';" +
                        "  });" +
                        "  html += '</div>';" +
                        "  return html;" +
                        "}" +

                        "function renderNoDetail() {" +
                        "  if (!noDetailItems.length) return '';" +
                        "  var html = '<div class=\"sh-no-detail\">';" +
                        "  html += '<div class=\"sh-nd-title\">Lớp học phần (không có lịch chi tiết)</div>';" +
                        "  noDetailItems.forEach(function(it){ html += '<div class=\"sh-nd-item\">'+esc(it)+'</div>'; });" +
                        "  html += '</div>';" +
                        "  return html;" +
                        "}" +

                        // Week label: "18 – 24 tháng 5, 2026"
                        "function weekLabel() {" +
                        "  if (!dates.length) return '';" +
                        "  var first = dates[0], last = dates[dates.length-1];" +
                        "  var mf=first.match(/(\\d+)\\/(\\d+)\\/(\\d+)/), ml=last.match(/(\\d+)\\/(\\d+)\\/(\\d+)/);" +
                        "  if (!mf||!ml) return '';" +
                        "  var months=['tháng 1','tháng 2','tháng 3','tháng 4','tháng 5','tháng 6','tháng 7','tháng 8','tháng 9','tháng 10','tháng 11','tháng 12'];" +
                        "  return mf[1]+' – '+ml[1]+' '+months[parseInt(ml[2],10)-1]+', '+ml[3];" +
                        "}" +

                        "function buildOverlay(sel) {" +
                        "  return '<div class=\"sh-section-bar\">' +" +
                        "    '<div class=\"sh-section-left\">📅 Lịch cá nhân</div>' +" +
                        "    '<div class=\"sh-week-arrows\">' +" +
                        "      '<div class=\"sh-arrow-btn\" id=\"sh-prev\">‹</div>' +" +
                        "      '<div class=\"sh-arrow-btn\" id=\"sh-next\">›</div>' +" +
                        "    '</div>' +" +
                        "  '</div>' +" +
                        "  '<div class=\"sh-week-label\">'+weekLabel()+'</div>' +" +
                        "  renderPills(sel) +" +
                        "  renderSchedule(sel) +" +
                        "  renderNoDetail();" +
                        "}" +

                        "var selectedIdx = todayIdx;" +
                        "overlay.innerHTML = buildOverlay(selectedIdx);" +

                        // Insert right after .lich-canhan in the DOM (same parent)
                        "lichCanhan.parentNode.insertBefore(overlay, lichCanhan.nextSibling);" +

                        // ── 5. Wire up interactivity ──────────────────────────────────────────

                        // Helper: parse "DD/MM/YYYY" from the date-header columns into a Date.
                        // The header stores dates like "18/05/2026".
                        "function parseHeaderDate(str) {" +
                        "  var m = str.match(/(\\d+)\\/(\\d+)\\/(\\d+)/);" +
                        "  if (!m) return null;" +
                        "  return new Date(parseInt(m[3],10), parseInt(m[2],10)-1, parseInt(m[1],10));" +
                        "}" +

                        // Helper: format a Date back to "DD/MM/YYYY" to match the li[title] attribute.
                        "function fmtDate(d) {" +
                        "  var dd = String(d.getDate()).padStart(2,'0');" +
                        "  var mm = String(d.getMonth()+1).padStart(2,'0');" +
                        "  return dd+'/'+mm+'/'+d.getFullYear();" +
                        "}" +

                        // Navigate the block-calendar to the week containing targetDate (a Date object).
                        // Strategy:
                        //   1. Look for a li[title=\"DD/MM/YYYY\"] in the currently visible calendar month.
                        //   2. If not found (target week is in a different month), click the .prev or .next
                        //      month arrow on .block-calendar until the li appears, then click it.
                        //   3. Once clicked, the site redraws .lich-canhan; we re-scrape after 900 ms.
                        "function navigateToDate(targetDate, afterMs) {" +
                        "  var titleStr = fmtDate(targetDate);" +
                        "  var li = document.querySelector('.block-calendar ul.days li[title=\"'+titleStr+'\"]');" +
                        "  if (li) {" +
                        "    li.click();" +
                        // After the site redraws, tear down and rebuild our overlay
                        "    setTimeout(function(){" +
                        "      lichCanhan = document.querySelector('.lich-canhan');" +
                        "      if (lichCanhan) {" +
                        "        lichCanhan.style.display = 'none';" +
                        "        overlay.remove();" +
                        // Signal the origin-checked native poller to re-scrape the new week.
                        "        window.__shTimetableNeedsRebuild = true;" +
                        "      }" +
                        "    }, afterMs || 900);" +
                        "    return;" +
                        "  }" +
                        // li not in view — need to flip the block-calendar month first.
                        // Compare target month to the currently displayed month (span#nam / span#thang).
                        "  var curYear  = parseInt(document.getElementById('nam')  ? document.getElementById('nam').title  : new Date().getFullYear(), 10);" +
                        "  var curMonth = parseInt(document.getElementById('thang') ? document.getElementById('thang').title : new Date().getMonth()+1, 10);" +
                        "  var tgtYear  = targetDate.getFullYear();" +
                        "  var tgtMonth = targetDate.getMonth()+1;" +
                        "  var monthDiff = (tgtYear - curYear)*12 + (tgtMonth - curMonth);" +
                        "  var arrowSel  = monthDiff < 0 ? '.block-calendar .prev' : '.block-calendar .next';" +
                        "  var steps     = Math.abs(monthDiff);" +
                        "  function flipMonth(remaining) {" +
                        "    if (remaining <= 0) {" +
                        "      setTimeout(function(){ navigateToDate(targetDate, afterMs); }, 300);" +
                        "      return;" +
                        "    }" +
                        "    var arrow = document.querySelector(arrowSel);" +
                        "    if (arrow) {" +
                        "      arrow.click();" +
                        "      setTimeout(function(){ flipMonth(remaining - 1); }, 350);" +
                        "    }" +
                        "  }" +
                        "  flipMonth(steps);" +
                        "}" +

                        "overlay.addEventListener('click', function(e) {" +
                        "  var pill = e.target.closest('.sh-pill');" +
                        "  if (pill) {" +
                        "    selectedIdx = parseInt(pill.dataset.idx, 10);" +
                        "    overlay.innerHTML = buildOverlay(selectedIdx);" +
                        "    return;" +
                        "  }" +

                        // Prev week: first date shown in the header minus 7 days
                        "  if (e.target.closest('#sh-prev')) {" +
                        "    var firstDateStr = dates[0];" +
                        "    var firstDate    = parseHeaderDate(firstDateStr);" +
                        "    if (firstDate) {" +
                        "      firstDate.setDate(firstDate.getDate() - 7);" +
                        "      navigateToDate(firstDate, 900);" +
                        "    }" +
                        "    return;" +
                        "  }" +

                        // Next week: last date shown in the header plus 7 days
                        "  if (e.target.closest('#sh-next')) {" +
                        "    var lastDateStr = dates[dates.length - 1];" +
                        "    var lastDate    = parseHeaderDate(lastDateStr);" +
                        "    if (lastDate) {" +
                        "      lastDate.setDate(lastDate.getDate() + 7);" +
                        "      navigateToDate(lastDate, 900);" +
                        "    }" +
                        "    return;" +
                        "  }" +
                        "});" +

                        "})();";  // end IIFE

        view.evaluateJavascript(js, null);
    }

    // ─── Dark-mode CSS injection (non-schedule pages) ────────────────────────
    // This is the same comprehensive dark-mode skin from before, applied to
    // every page load. On the schedule page it runs first, then
    // injectTimetableOverlay() hides the grid and draws our custom UI over it.

    private void injectDarkMode(WebView view) {
        if (!PortalUrlPolicy.isAuthenticatedPortalUrl(view.getUrl())) return;
        String css =
                ":root{" +
                        "--dask-blue:#4F8EF7!important;" +
                        "--orange:#F97316!important;" +
                        "--light-gray:#111827!important;" +
                        "--light-blue:#1a2235!important;" +
                        "--light-blue-text:#8896B3!important;" +
                        "--light-blue-bg:#1E293B!important;" +
                        "--sub-menu-text:#818CF8!important;" +
                        "--green:#34D399!important;" +
                        "--red:#F87171!important;" +
                        "}" +

                        "html,body{background:#0A0F1E!important;color:#EEF2FF!important;margin:0!important;padding:0!important;height:auto!important;min-height:100%!important}" +
                        ".chatbot-widget{display:none}" +
                        ".zoneTKBKhongLichChiTiet{display:none}" +
                        ".news-search-form{display:none}" +
                        ".block-calendar{display:none}" +
                        ".tkb-khong-lich-chi-tiet{display:none}" +

                        ".box-shadow{background:#111827!important;box-shadow:0 0 20px rgba(0,0,0,0.5)!important;border-radius:10px!important}" +
                        ".dashboad-item-box{background:#111827!important;border-color:rgba(79,142,247,0.3)!important}" +
                        ".cmc-con-before{background:transparent!important}" +
                        ".cmc-breadcrumb{background:#111827!important}" +
                        ".cmc-breadcrumb ul li,.cmc-breadcrumb ul li a{color:#8896B3!important}" +
                        ".cmc-breadcrumb ul li:last-child{color:#4F8EF7!important;font-weight:600!important}" +
                        ".cmc-main-title,.table-title{color:#EEF2FF!important}" +

                        // ── Force horizontal table layout ──────────────────────────────
                        // The site collapses tables into stacked cards on mobile UA:
                        //   • thead/colgroup hidden; .show-in-mobi <em> labels per cell
                        //   • first tbody cell is <th scope="row"> not <td>
                        // Strategy: restore every element to its normal table role,
                        // nuke width/height overrides, hide mobile labels, use
                        // table-layout:auto so the browser sizes columns from content.
                        "table.transcrip-table,table.transcrip-table *{box-sizing:border-box!important}" +
                        // Restore full horizontal table layout overriding the site's mobile
                        // stacked-card CSS. Key facts from the DOM:
                        //   - thead > tr > th[scope=col]  — real header cells (NOT col elements)
                        //   - tbody > tr > th[scope=row]  — STT cell (first col, is a th not td)
                        //   - .show-in-mobi <em> inside each tbody th/td duplicates the label
                        // Do NOT use bare "col" selector — it matches th[scope=col] too!
                        "table.transcrip-table{display:table!important;table-layout:auto!important;" +
                        "border-collapse:collapse!important;width:100%!important}" +
                        "table.transcrip-table colgroup{display:none!important}" +
                        "table.transcrip-table thead{display:table-header-group!important;" +
                        "visibility:visible!important}" +
                        "table.transcrip-table thead tr{display:table-row!important;background:transparent!important}" +
                        "table.transcrip-table tbody{display:table-row-group!important}" +
                        "table.transcrip-table tbody tr{display:table-row!important}" +
                        // All cells: restore table-cell, strip stacked-layout overrides
                        "table.transcrip-table th,table.transcrip-table td{" +
                        "display:table-cell!important;width:auto!important;height:auto!important;" +
                        "float:none!important;clear:none!important;position:static!important;" +
                        "padding:6px 8px!important;white-space:nowrap!important;" +
                        "vertical-align:middle!important;overflow:visible!important}" +
                        // Header row styling
                        "table.transcrip-table thead th{background:#1E293B!important;" +
                        "color:#EEF2FF!important;border:1px solid rgba(255,255,255,0.08)!important;" +
                        "font-weight:600!important}" +
                        // Body cells (both th[scope=row] and td)
                        "table.transcrip-table tbody th,table.transcrip-table tbody td{" +
                        "background:#111827!important;color:#EEF2FF!important;" +
                        "border:1px solid rgba(255,255,255,0.06)!important;font-weight:normal!important}" +
                        "table.transcrip-table tr:nth-child(even) th," +
                        "table.transcrip-table tr:nth-child(even) td{background:#162032!important}" +
                        "table.transcrip-table tr:hover th," +
                        "table.transcrip-table tr:hover td{background:#1a2e4a!important}" +
                        // Hide mobile stacked-card labels entirely
                        ".show-in-mobi{display:none!important}" +
                        // Course-name column (3rd cell = Tên học phần): wrap at word boundaries
                        "table.transcrip-table th:nth-child(3),table.transcrip-table td:nth-child(3){" +
                        "white-space:normal!important;min-width:110px!important;" +
                        "max-width:180px!important;word-break:keep-all!important;" +
                        "overflow-wrap:break-word!important}" +
                        // Scroll wrapper
                        ".accordion-body,.transcrip-table-wrap{" +
                        "overflow-x:auto!important;-webkit-overflow-scrolling:touch!important}" +
                        "table{background:transparent!important}" +
                        "thead,thead tr{background:transparent!important}" +
                        "th{background:#1E293B!important;color:#EEF2FF!important;border-color:rgba(255,255,255,0.08)!important}" +
                        "td{background:#111827!important;color:#EEF2FF!important;border-color:rgba(255,255,255,0.06)!important}" +
                        "tr:nth-child(even) td{background:#162032!important}" +
                        "tr:hover td{background:#1a2e4a!important}" +
                        ".bg-f1,.bg-f4,.bg-f9,.bg-aa,.bg-e1{background:#1a2235!important}" +

                        ".card,.panel,.well{background:#111827!important;border-color:rgba(255,255,255,0.07)!important;color:#EEF2FF!important}" +
                        ".card-header,.panel-heading{background:#1a2235!important;border-color:rgba(255,255,255,0.07)!important;color:#EEF2FF!important}" +
                        ".block-label{color:#fff!important}" +

                        ".modal-content,.modal-header,.modal-footer,.modal-body{background:#111827!important;color:#EEF2FF!important;border-color:rgba(255,255,255,0.08)!important}" +
                        ".modal-title{color:#EEF2FF!important}" +
                        ".modal-header .btn-close{filter:invert(1)!important}" +
                        ".title-center-line span{background:#111827!important;color:#EEF2FF!important}" +

                        "input,select,textarea,.form-control,.form-select,.search-form{background:#1E293B!important;color:#EEF2FF!important;border-color:rgba(255,255,255,0.12)!important}" +
                        "input::placeholder{color:#4A5568!important}" +
                        "select option{background:#1E293B!important;color:#EEF2FF!important}" +
                        ".form-check-input{background-color:#1E293B!important;border-color:#4F8EF7!important}" +
                        ".select2-selection,.select2-container .select2-selection--single{background:#1E293B!important;border-color:rgba(255,255,255,0.12)!important;color:#EEF2FF!important}" +
                        ".select2-dropdown,.select2-results{background:#1E293B!important;border-color:rgba(255,255,255,0.12)!important;color:#EEF2FF!important}" +
                        ".select2-results__option--highlighted{background:#4F8EF7!important}" +

                        ".btn{border-color:rgba(255,255,255,0.12)!important}" +
                        ".btn-cmc,.btn-dask-blue,.btn-login,.btn-orange{background:#4F8EF7!important;color:#fff!important;border-color:#4F8EF7!important}" +
                        ".btn-outline-dask-blue{color:#4F8EF7!important;border-color:#4F8EF7!important;background:transparent!important}" +
                        ".btn-outline-orange{color:#F97316!important;border-color:#F97316!important;background:transparent!important}" +
                        ".btn-white,.btn-light-blue{background:#1E293B!important;color:#EEF2FF!important;border-color:rgba(255,255,255,0.12)!important}" +
                        ".btn-g-inlist{background:#1E293B!important;color:#8896B3!important}" +

                        ".accordion-item,.accordion-button{background:#111827!important;color:#EEF2FF!important;border-color:rgba(255,255,255,0.07)!important}" +
                        ".accordion-button:not(.collapsed){background:#1a2235!important;color:#4F8EF7!important}" +
                        ".transcrip-accordion .accordion-item .header:not(.collapsed){background:#1a2235!important;color:#4F8EF7!important}" +

                        ".nav-link{color:#8896B3!important}" +
                        ".nav-link.active,.nav-link:hover{color:#F97316!important}" +
                        ".tabs-scores .nav-link.active{background:#111827!important;border-color:rgba(255,255,255,0.07)!important rgba(255,255,255,0.07)!important #0A0F1E!important}" +

                        ".finance-dashboard-item,.classroom-button,.box-filter,.money-class-detail," +
                        ".search-term .search-form,.cmc-breadcrumb,.bg-classroom,.bg-classroom-2{background:#111827!important;color:#EEF2FF!important}" +
                        ".finace-total,.cmc-question-item{background:#1a2235!important}" +
                        ".classroom-button{border-color:#1a2235!important}" +

                        ".finance-startus{background:#1E293B!important}" +
                        ".finance-startus::before{border-left-color:#1E293B!important}" +
                        ".finance-startus.complate{background:#065f46!important}" +
                        ".finance-startus.complate::before{border-left-color:#065f46!important}" +
                        ".finance-startus.debt{background:#7f1d1d!important}" +
                        ".finance-startus.debt::before{border-left-color:#7f1d1d!important}" +
                        ".finance-startus.residual{background:#1e3a5f!important}" +
                        ".finance-startus.residual::before{border-left-color:#1e3a5f!important}" +

                        ".color-66,.text-66{color:#8896B3!important}" +
                        ".color-dask-blue{color:#4F8EF7!important}" +
                        ".color-orange{color:#F97316!important}" +
                        ".border-dask-blue{border-color:#4F8EF7!important}" +
                        ".bg-dask-blue{background-color:#1a2e4a!important}" +
                        ".bg-f1{background:#1a2235!important}" +
                        "hr{border-color:rgba(255,255,255,0.08)!important}" +
                        ".border-e1,.border-cc,.border-r-cc{border-color:rgba(255,255,255,0.08)!important}" +

                        "::-webkit-scrollbar{width:4px;height:4px;background:transparent}" +
                        "::-webkit-scrollbar-thumb{background:rgba(255,255,255,0.15);border-radius:4px}" +
                        "::-webkit-scrollbar-track{background:transparent}";

        String js = "(function(){" +
                "var s=document.getElementById('__sh_dark');" +
                "if(!s){s=document.createElement('style');s.id='__sh_dark';document.head.appendChild(s);}" +
                "s.innerHTML='" + css.replace("'", "\\'") + "';" +
                "setTimeout(function(){" +
                "  document.querySelectorAll('.overlay').forEach(function(el){" +
                "    if(el.style.display!=='none' && el.querySelector('.spinner,.loading')){" +
                "      el.style.setProperty('display','none','important');" +
                "    }" +
                "  });" +
                "},3000);" +
                "})()";
        view.evaluateJavascript(js, null);

        String viewportJs = "(function(){" +
                "var m=document.querySelector('meta[name=viewport]');" +
                "if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}" +
                "m.content='width=device-width,initial-scale=1.0,maximum-scale=3.0,user-scalable=yes';" +
                "})()";
        view.evaluateJavascript(viewportJs, null);
    }

    @Override protected void onPause()  { super.onPause();  webView.onPause(); }
    @Override protected void onResume() { super.onResume(); webView.onResume(); }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        webView.saveState(outState);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onDestroy() {
        cancelTimetableWork();
        webView.stopLoading();
        webView.setWebChromeClient(null);
        webView.setWebViewClient(new WebViewClient());
        webView.destroy();
        super.onDestroy();
    }

    private void openExternal(Uri uri) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, R.string.no_app_for_link, Toast.LENGTH_SHORT).show();
        }
    }

    // ─── WebView clients ─────────────────────────────────────────────────────

    private class SchoolWebViewClient extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (!request.isForMainFrame()) return false;
            if (PortalUrlPolicy.isTrustedInternalUrl(request.getUrl().toString())) return false;
            openExternal(request.getUrl());
            return true;
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            super.onPageStarted(view, url, favicon);
            progressBar.setVisibility(View.VISIBLE);
            swipeRefresh.setRefreshing(false);
            // Page is reloading — reset overlay state so it gets rebuilt fresh
            cancelTimetableWork();
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            super.onPageFinished(view, url);
            progressBar.setVisibility(View.GONE);
            swipeRefresh.setRefreshing(false);
            CookieManager.getInstance().flush();

            boolean onPortal = PortalUrlPolicy.isAuthenticatedPortalUrl(url);

            if (onPortal && !isLoggedIn) {
                isLoggedIn = true;
                setNavEnabled(true);
                // The SPA restores its last-visited section from session state.
                // Force it back to home so the user always starts fresh, and
                // so no overlay is expected before it has been explicitly requested.
                if (!initialNavDone) {
                    initialNavDone = true;
                    bottomNav.setSelectedItemId(R.id.nav_home);
                    view.evaluateJavascript(JS_HOME, null);
                }
            } else if (!onPortal && PortalUrlPolicy.isTrustedInternalUrl(url)) {
                // Reset on logout so the next login gets the home redirect again.
                initialNavDone = false;
                isLoggedIn = false;
                setNavEnabled(false);
                bottomNav.setSelectedItemId(R.id.nav_home);
            }

            if (onPortal) {
                offlineView.setVisibility(View.GONE);
                webView.setVisibility(View.VISIBLE);
                injectDarkMode(view);
            }

            // If the schedule tab is currently selected on the portal, wait for
            // the site's AJAX render to finish, then build the overlay.
            boolean onSchedule = onPortal &&
                    bottomNav.getSelectedItemId() == R.id.nav_schedule;
            if (onSchedule) {
                int generation = beginTimetableWork();
                waitForTasksThenOverlay(view, generation, 0);
                monitorTimetableRebuild(view, generation);
            }
        }

        @Override
        public void onReceivedError(
                WebView view, WebResourceRequest request, WebResourceError error) {
            if (request.isForMainFrame() && !isOnline()) showOffline();
        }
    }

    private class SchoolWebChromeClient extends WebChromeClient {
        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            progressBar.setProgress(newProgress);
            progressBar.setVisibility(newProgress == 100 ? View.GONE : View.VISIBLE);
            if (newProgress == 100
                    && PortalUrlPolicy.isAuthenticatedPortalUrl(view.getUrl())) {
                injectDarkMode(view);
            }
        }
    }
}
