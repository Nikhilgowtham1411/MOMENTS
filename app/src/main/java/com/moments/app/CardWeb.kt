package com.moments.app

import android.annotation.SuppressLint
import android.app.Activity
import android.net.Uri
import android.util.Base64
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader

private fun hex(c: Long) = "#%06X".format(c and 0xFFFFFF)

/** The card editor (assets/card.html). With [who] set it shows another person's card, read only. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CardWeb(store: Store, who: Person?, onActivity: () -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var files by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var editing by remember { mutableStateOf(false) }
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        files?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(if (r.resultCode == Activity.RESULT_OK) Activity.RESULT_OK else r.resultCode, r.data))
        files = null
    }
    // While the editor is open, Back closes the editor before it leaves the screen.
    BackHandler(editing) { web?.evaluateJavascript("window.__moments.back()", null) }
    DisposableEffect(Unit) { onDispose { files?.onReceiveValue(null); web?.destroy(); web = null } }

    val url = remember {
        val b = Uri.parse("https://appassets.androidplatform.net/assets/card.html").buildUpon()
        if (who == null) b.appendQueryParameter("name", store.card.name)
            .appendQueryParameter("following", "${store.following.size}").appendQueryParameter("met", "${store.met}")
        else b.appendQueryParameter("who", who.name).appendQueryParameter("name", who.name).appendQueryParameter("vibe", who.card.vibe).appendQueryParameter("tags", who.card.tags)
            .appendQueryParameter("c1", hex(who.card.bgColors[0])).appendQueryParameter("c2", hex(who.card.bgColors[1])).appendQueryParameter("c3", hex(who.card.bgColors[2]))
        b.build().toString()
    }

    AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
        val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(ctx)).build()
        WebView(ctx).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.setSupportZoom(false)
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    if (who != null || store.pic.isEmpty()) return
                    val data = runCatching {
                        val out = java.io.ByteArrayOutputStream()
                        loadBitmap(store.pic, 600)!!.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, out)
                        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                    }.getOrNull() ?: return
                    view.evaluateJavascript("window.__moments && window.__moments.setAvatar('data:image/jpeg;base64,$data')", null)
                }
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) = loader.shouldInterceptRequest(request.url)
                // The bridge below must only ever see the bundled page.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            }
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(v: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                    files?.onReceiveValue(null)
                    files = callback
                    return runCatching { chooser.launch(params.createIntent()); true }.getOrElse { files = null; false }
                }
            }
            if (who != null) addJavascriptInterface(object {
                @JavascriptInterface fun photo(): String = runCatching {
                    "data:image/jpeg;base64," + Base64.encodeToString(java.io.File(who.card.photo).readBytes(), Base64.NO_WRAP)
                }.getOrDefault("")
            }, "MomentsPeer")
            if (who == null) addJavascriptInterface(object {
                @JavascriptInterface fun sync(a: String, b: String, c: String, photo: String) {
                    post {
                        runCatching {
                            val colors = listOf(a, b, c).map { android.graphics.Color.parseColor(it).toLong() and 0xFFFFFFFFL }
                            val bytes = if (photo.isEmpty()) null else Base64.decode(photo.substringAfter(','), Base64.DEFAULT)
                            store.syncCard(colors, bytes)
                        }
                    }
                }
                @JavascriptInterface fun activity() { post { onActivity() } }
                @JavascriptInterface fun editing(on: Boolean) { post { editing = on } }
            }, "MomentsNative")
            loadUrl(url)
            web = this
        }
    })
}
