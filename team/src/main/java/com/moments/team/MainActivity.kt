package com.moments.team

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

private const val HOME = "https://moments-team.pages.dev/"

/** The team's dashboard as an app. Who may see anything is decided by the server. */
class MainActivity : Activity() {
    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Selfies and mail addresses stay out of screenshots and the recent apps list.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val colour = 0xFF1A0F24.toInt()
        window.decorView.setBackgroundColor(colour)
        web = WebView(this).apply {
            setBackgroundColor(colour)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // Needed for the "are you sure" questions.
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = !request.url.toString().startsWith(HOME)
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (!request.isForMainFrame) return
                    view.loadDataWithBaseURL(HOME, "<body style='background:#1a0f24;color:#fff;font:18px sans-serif;text-align:center;padding-top:40vh'>" +
                        "No internet<br><br><a style='color:#ff6f91' href='$HOME'>Try again</a></body>", "text/html", "utf-8", null)
                }
            }
        }
        setContentView(FrameLayout(this).apply { fitsSystemWindows = true; addView(web) })
        web.loadUrl(HOME)
    }

    override fun onDestroy() { web.destroy(); super.onDestroy() }
}
