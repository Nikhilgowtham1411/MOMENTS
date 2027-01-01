package com.moments.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONTokener
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume

/** The cover picture of a shared Instagram post or reel. Only the picture is kept, never the video. */
object Covers {
    private const val PHONE = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
    private val oneAtATime = Mutex()
    /** Links that gave no picture; tried again the next time the app starts. */
    private val none = HashSet<String>()

    private fun file(ctx: Context, link: String) = instagram.find(link)?.let { File(ctx.filesDir, "cover_${it.groupValues[2]}.jpg") }

    fun cached(ctx: Context, link: String): String = file(ctx, link)?.takeIf { it.exists() }?.absolutePath.orEmpty()

    suspend fun get(ctx: Context, link: String): String {
        val target = file(ctx, link) ?: return ""
        return oneAtATime.withLock {
            if (target.exists()) return@withLock target.absolutePath
            if (link in none) return@withLock ""
            val m = instagram.find(link)!!
            val kind = if (m.groupValues[1] == "p") "p" else "reel"
            val page = "https://www.instagram.com/$kind/${m.groupValues[2]}/"
            val saved = withContext(Dispatchers.IO) {
                save(match(page, "facebookexternalhit/1.1", "property=\"og:image\"\\s+content=\"([^\"]+)\""), target) ||
                    save(match(page + "embed/captioned/", PHONE, "class=\"EmbeddedMediaImage\"[^>]*?\\ssrc=\"([^\"]+)\""), target)
            } || fromScreen(ctx.applicationContext, page + "embed/").let { found -> withContext(Dispatchers.IO) { save(found, target) } }
            if (saved) target.absolutePath else { none.add(link); "" }
        }
    }

    private fun open(url: String, agent: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8000; readTimeout = 8000
        setRequestProperty("User-Agent", agent)
    }

    private fun match(url: String, agent: String, pattern: String): String = runCatching {
        val c = open(url, agent)
        try {
            if (c.responseCode != 200) "" else Regex(pattern).find(c.inputStream.bufferedReader().readText())?.groupValues?.get(1).orEmpty()
        } finally { c.disconnect() }
    }.getOrDefault("")

    /** Takes a picture from Instagram's own image servers only. */
    private fun save(found: String, target: File): Boolean = runCatching {
        val url = found.replace("&amp;", "&")
        val host = if (url.startsWith("https://")) URL(url).host else ""
        if (!host.endsWith(".cdninstagram.com") && !host.endsWith(".fbcdn.net")) return false
        val c = open(url, PHONE)
        val bytes = try { if (c.responseCode == 200) c.inputStream.readBytes() else return false } finally { c.disconnect() }
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        if (size.outWidth < 100) return false
        target.writeBytes(bytes)
        true
    }.getOrDefault(false)

    /** When the page's text has no picture, loads it unseen and asks what it drew. */
    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun fromScreen(ctx: Context, url: String): String = withContext(Dispatchers.Main) {
        val web = runCatching { WebView(ctx) }.getOrNull() ?: return@withContext ""
        try {
            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            web.settings.userAgentString = PHONE
            web.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            }
            web.loadUrl(url)
            var found = ""
            var tries = 0
            while (found.isEmpty() && tries++ < 20) {
                delay(500)
                found = suspendCancellableCoroutine { done ->
                    web.evaluateJavascript("(function(){var i=document.querySelector('img.EmbeddedMediaImage');if(i)return i.src;var v=document.querySelector('video[poster]');return v?v.poster:''})()") { r ->
                        done.resume(runCatching { JSONTokener(r).nextValue() as? String }.getOrNull().orEmpty())
                    }
                }
            }
            found
        } finally { web.destroy() }
    }
}

/** The saved cover of [link], fetched the first time it is needed; empty while there is none. */
@Composable
fun rememberCover(link: String): String {
    val ctx = LocalContext.current.applicationContext
    return produceState(Covers.cached(ctx, link), link) { if (value.isEmpty() && link.isNotEmpty()) value = Covers.get(ctx, link) }.value
}
