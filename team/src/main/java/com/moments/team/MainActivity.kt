package com.moments.team

import android.annotation.SuppressLint
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.webkit.JavascriptInterface
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

const val HOME = "https://moments-team.pages.dev/"

/** The team's dashboard as an app. Who may see anything is decided by the server. */
class MainActivity : Activity() {
    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val colour = 0xFF1A0F24.toInt()
        window.decorView.setBackgroundColor(colour)
        web = WebView(this).apply {
            setBackgroundColor(colour)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // Only our own dashboard is ever loaded, so only it can reach this.
            addJavascriptInterface(Bridge(), "Team")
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
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        if (getSharedPreferences("team", Context.MODE_PRIVATE).contains("token")) runCatching { startForegroundService(Intent(this, Watch::class.java)) }
    }

    /** The dashboard hands over its log in, and takes it back on log out. */
    inner class Bridge {
        @JavascriptInterface
        fun token(value: String) {
            val prefs = getSharedPreferences("team", Context.MODE_PRIVATE)
            if (value.isEmpty()) { prefs.edit().remove("token").apply(); stopService(Intent(this@MainActivity, Watch::class.java)); return }
            prefs.edit().putString("token", value).apply()
            runOnUiThread { runCatching { startForegroundService(Intent(this@MainActivity, Watch::class.java)) } }
        }
    }

    override fun onDestroy() { web.destroy(); super.onDestroy() }
}
