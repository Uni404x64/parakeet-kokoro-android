package com.uni404.speechkit.edge.fetch

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/** What the hidden browser read off a page. */
class WebPage(val title: String, val url: String, val text: String, val links: List<PageLink>, val hasPassword: Boolean)

/**
 * The hidden in-app browser for read and links. It lives in a 1-pixel overlay window over the
 * current app (so pages lay out and run their scripts), with cookies kept between fetches so a
 * sign-in done once stays signed in. [show] turns the same browser into a sheet over the current
 * app, to sign in or clear a human check, with Grab and Hide at the top. Main thread only.
 *
 * Every page the browser itself goes to (the first one, each redirect, each link tapped in the
 * sheet) must be https:// and not this phone or the local network: other schemes are refused
 * outright, and a host is looked up before the browser may load it.
 */
@SuppressLint("SetJavaScriptEnabled")
class WebReader(private val ctx: Context, private val wm: WindowManager, onGrab: () -> Unit, onHide: () -> Unit) {
    private val web = WebView(ctx)
    private val label = TextView(ctx)
    private val bar = LinearLayout(ctx)
    private val root = LinearLayout(ctx)
    private val lp = WindowManager.LayoutParams(
        1, 1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        HIDDEN_FLAGS, PixelFormat.TRANSLUCENT,
    )
    private var attached = false
    var shown = false; private set

    /** Hosts already looked up and found public, so redirects and taps don't wait twice. */
    private val okHosts = ConcurrentHashMap<String, Boolean>()
    private var done: CompletableDeferred<String?>? = null
    /** Why the browser refused to go somewhere, for the bundle. */
    @Volatile var refused: String? = null; private set
    @Volatile var httpError: Int? = null; private set
    private val nudge = Channel<Unit>(Channel.CONFLATED)

    init {
        val dm = ctx.resources.displayMetrics
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            setGeolocationEnabled(false)
        }
        web.settings.offscreenPreRaster = true
        web.setDownloadListener { _, _, _, _, _ -> } // downloads are never started
        web.webViewClient = Client()
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.BLACK)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setBackgroundColor(Color.rgb(0x1c, 0x1f, 0x26))
        val pad = (8 * dm.density).toInt()
        bar.setPadding(pad, pad, pad, pad)
        label.setTextColor(Color.WHITE)
        label.maxLines = 2
        label.text = "Sign in or clear the check, then tap Grab."
        bar.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(Button(ctx).apply { text = "Grab"; setOnClickListener { onGrab() } })
        bar.addView(Button(ctx).apply { text = "Hide"; setOnClickListener { onHide() } })
        bar.visibility = View.GONE
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // Hidden: a phone-sized page in a 1-pixel window, so the text lays out as it would on screen.
        root.addView(web, LinearLayout.LayoutParams(dm.widthPixels, dm.heightPixels))
        // As a sheet: clear of the status bar, the navigation bar and the keyboard.
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.ime())
            if (shown) v.setPadding(0, bars.top, 0, bars.bottom) else v.setPadding(0, 0, 0, 0)
            insets
        }
        lp.alpha = 0f
        lp.gravity = Gravity.TOP or Gravity.START
        wm.addView(root, lp)
        attached = true
    }

    /** The browser as a sheet over the current app, with the keyboard available. */
    fun show() {
        if (shown || !attached) return
        shown = true
        bar.visibility = View.VISIBLE
        web.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        lp.width = WindowManager.LayoutParams.MATCH_PARENT
        lp.height = WindowManager.LayoutParams.MATCH_PARENT
        lp.alpha = 1f
        lp.flags = SHOWN_FLAGS
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        runCatching { wm.updateViewLayout(root, lp) }
        root.requestApplyInsets()
    }

    fun hide() {
        if (!shown || !attached) return
        shown = false
        bar.visibility = View.GONE
        val dm = ctx.resources.displayMetrics
        web.layoutParams = LinearLayout.LayoutParams(dm.widthPixels, dm.heightPixels)
        lp.width = 1; lp.height = 1; lp.alpha = 0f
        lp.flags = HIDDEN_FLAGS
        root.setPadding(0, 0, 0, 0)
        runCatching { wm.updateViewLayout(root, lp) }
    }

    fun setLabel(text: String) { label.text = text }

    fun destroy() {
        runCatching { CookieManager.getInstance().flush() }
        if (attached) runCatching { wm.removeViewImmediate(root) }
        attached = false
        runCatching { web.stopLoading(); web.destroy() }
    }

    fun stop() = runCatching { web.stopLoading() }

    /** Wakes a [load] or [settle] early (the person tapped Grab). */
    fun nudge() { nudge.trySend(Unit) }

    /**
     * Opens [url] (already checked by the caller) and waits for it to finish loading, up to
     * [timeoutMs]. Null when it loaded; else why not ("timeout" when it never finished).
     */
    suspend fun load(url: String, timeoutMs: Long = 30_000): String? {
        refused = null; httpError = null
        while (nudge.tryReceive().isSuccess) Unit
        val d = CompletableDeferred<String?>()
        done = d
        runCatching { java.net.URI(url).host?.lowercase()?.let { okHosts[it] = true } }
        web.loadUrl(url)
        val r = withTimeoutOrNull(timeoutMs) {
            select<String?> {
                d.onAwait { it }
                nudge.onReceive { null }
            }
        } ?: TIMEOUT
        done = null
        return refused ?: r
    }

    /** Waits until the page's text stops growing for [stableMs], at most [maxMs]. */
    suspend fun settle(stableMs: Long = 1500, maxMs: Long = 12_000) {
        var last = -1
        var since = System.currentTimeMillis()
        val end = System.currentTimeMillis() + maxMs
        while (System.currentTimeMillis() < end) {
            val n = eval("(document.body?document.body.innerText.length:0)").toIntOrNull() ?: 0
            val now = System.currentTimeMillis()
            if (n != last) { last = n; since = now } else if (now - since >= stableMs) return
            val waited = withTimeoutOrNull(300) { nudge.receive() }
            if (waited != null) return
        }
    }

    /** The page's title, address, visible text and links, as the browser shows them now. */
    suspend fun page(): WebPage {
        val raw = eval(READ_JS)
        val s = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull() ?: return WebPage("", web.url.orEmpty(), "", emptyList(), false)
        val o = withContext(Dispatchers.Default) { JSONObject(s) }
        val arr = o.optJSONArray("l")
        val links = ArrayList<PageLink>()
        if (arr != null) for (i in 0 until arr.length()) {
            val p = arr.optJSONArray(i) ?: continue
            links += PageLink(p.optString(0), p.optString(1))
        }
        return WebPage(o.optString("t"), o.optString("u"), o.optString("b"), links, o.optBoolean("pw"))
    }

    private suspend fun eval(js: String): String = suspendCancellableCoroutine { c ->
        runCatching { web.evaluateJavascript(js) { r -> if (c.isActive) c.resume(r ?: "") } }
            .onFailure { if (c.isActive) c.resume("") }
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            val url = request.url.toString()
            FetchGuard.problem(url)?.let { refuse(it); return true }
            val host = request.url.host?.lowercase() ?: return true
            if (okHosts[host] == true) return false
            // Look the new host up off the main thread, then go there only if it's public.
            Thread {
                val why = FetchGuard.resolvePublic(url)
                view.post {
                    if (why != null) refuse(why) else { okHosts[host] = true; view.loadUrl(url) }
                }
            }.start()
            return true
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (!request.isForMainFrame) return null
            val url = request.url.toString()
            val host = request.url.host?.lowercase()
            val why = FetchGuard.problem(url) ?: if (host != null && okHosts[host] == true) null else FetchGuard.resolvePublic(url)
            if (why == null) { host?.let { okHosts[it] = true }; return null }
            view.post { refuse(why) }
            return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), "Blocked: $why".byteInputStream())
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            label.text = url ?: ""
        }

        override fun onPageFinished(view: WebView, url: String?) {
            runCatching { CookieManager.getInstance().flush() }
            done?.complete(null)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) done?.complete("The page didn't load (${error.description})")
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
            if (request.isForMainFrame) httpError = errorResponse.statusCode
        }
    }

    private fun refuse(why: String) {
        refused = why
        runCatching { web.stopLoading() }
        done?.complete(why)
    }

    companion object {
        const val TIMEOUT = "timeout"
        private const val HIDDEN_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        private const val SHOWN_FLAGS = 0

        /** Title, address, rendered text and https links, as one JSON string. */
        private const val READ_JS = """(function(){var b=document.body?document.body.innerText:'';if(b.length>20000000)b=b.slice(0,20000000);var ls=[];var a=document.querySelectorAll('a[href]');for(var i=0;i<a.length&&ls.length<3000;i++){var h=a[i].href;if(h&&h.indexOf('https://')===0){var t=(a[i].innerText||a[i].getAttribute('aria-label')||a[i].title||'').trim().slice(0,200);ls.push([t,h]);}}return JSON.stringify({t:document.title||'',u:location.href,b:b,l:ls,pw:!!document.querySelector('input[type=password]')});})()"""
    }
}
