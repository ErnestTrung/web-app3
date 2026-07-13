package com.schoolhub.app;

import android.content.Context;
import android.util.AttributeSet;
import android.webkit.WebView;

/** WebView with an explicit accessibility click contract for its touch listener. */
public final class AccessibleWebView extends WebView {
    public AccessibleWebView(Context context) {
        super(context);
    }

    public AccessibleWebView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public AccessibleWebView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
