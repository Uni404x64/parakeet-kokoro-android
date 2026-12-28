package com.uni404.speechkit.edge.fetch

import android.content.Context
import android.view.WindowManager
import android.webkit.CookieManager
import com.uni404.speechkit.CrashLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs the reviewed list, one item after another, and builds the bundle. A failed item says why
 * and the next one runs. Lives in the Edge Dictation service, so closing the drawer doesn't stop
 * it: only [cancel] does. [tell] puts a short line beside the Edge Tab when the drawer is closed.
 */
class WebFetch(
    private val ctx: Context,
    private val wm: WindowManager,
    private val scope: CoroutineScope,
    val ui: FetchUi,
    private val drawerOpen: () -> Boolean,
    private val tell: (String) -> Unit,
) {
    private var job: Job? = null
    private var reader: WebReader? = null
    private var waiting: CompletableDeferred<Boolean>? = null

    val running: Boolean get() = job?.isActive == true

    fun start(items: List<FetchItem>) {
        if (running) return
        val todo = items.filter { it.allowed }
        if (todo.isEmpty()) { ui.note = "Nothing to fetch: every link here is blocked."; return }
        ui.running = true; ui.log = emptyList(); ui.note = null; ui.needsYou = null; ui.pasteStuck = false
        job = scope.launch {
            val sb = StringBuilder(FetchText.HEAD).append("\n\n")
            var done = 0
            var cancelled = false
            try {
                for ((i, item) in todo.withIndex()) {
                    if (!isActive) break
                    ui.progress = "${i + 1} of ${todo.size}: ${item.what.key} ${item.url}"
                    val (title, body, ok) = try {
                        one(item)
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        if (t !is FetchBlocked && t !is java.io.IOException) CrashLog.error(ctx, "Edge Fetch", t)
                        Triple(item.url, "Couldn't fetch: ${t.message ?: t.javaClass.simpleName}", false)
                    }
                    sb.append(FetchText.header(item.what, title, item.url)).append('\n').append(body.trimEnd()).append("\n\n")
                    done++
                    ui.log = ui.log + ((if (ok) "✓ " else "✗ ") + "${item.what.key}: " + title.take(80) + if (ok) " (${body.length} chars)" else ". " + body.removePrefix("Couldn't fetch: ").take(120))
                }
            } catch (c: CancellationException) {
                cancelled = true
            } finally {
                withContext(NonCancellable) {
                    if (cancelled) sb.append("[Cancelled after $done of ${todo.size}]\n")
                    if (done > 0) { ui.bundle = sb.toString().trimEnd() + "\n"; ui.bundleItems = done }
                    ui.running = false; ui.progress = null; ui.needsYou = null
                    closeReader()
                    val line = if (cancelled) "Fetch cancelled. $done of ${todo.size} done." else "Fetched ${todo.size}: ${ui.bundle?.length ?: 0} chars ready to paste."
                    ui.note = line
                    if (!drawerOpen()) tell(line + if (done > 0) " Open the Edge Drawer to paste." else "")
                }
            }
        }
    }

    fun cancel() { job?.cancel(); waiting?.complete(false) }

    /** Show: the hidden browser as a sheet over the current app. */
    fun show() {
        val r = reader ?: return
        r.show(); ui.showing = true
    }

    fun hide() { reader?.hide(); ui.showing = false }

    /** Grab: take the page as it is now and carry on. */
    fun grab() {
        hide()
        waiting?.complete(true) ?: reader?.nudge()
    }

    /** Skip the page that's waiting for the person. */
    fun skip() { hide(); waiting?.complete(false) }

    fun destroy() { cancel(); closeReader() }

    private fun closeReader() {
        reader?.destroy(); reader = null; ui.showing = false
    }

    private fun reader(): WebReader = reader ?: WebReader(ctx, wm, onGrab = { grab() }, onHide = { hide() }).also { reader = it }

    /** One item: its header title, its text, and whether it worked. */
    private suspend fun one(item: FetchItem): Triple<String, String, Boolean> {
        withContext(Dispatchers.IO) { FetchGuard.resolvePublic(item.url) }?.let { throw FetchBlocked(it) }
        return when (item.what) {
            FetchDo.FILES -> files(item)
            FetchDo.READ -> FetchText.rawOf(item.url)?.let { raw(item, it) } ?: page(item, withText = true)
            FetchDo.LINKS -> page(item, withText = false)
        }
    }

    private suspend fun files(item: FetchItem): Triple<String, String, Boolean> {
        val (owner, repo) = FetchText.repoOf(item.url) ?: throw FetchBlocked("files works on github.com repo addresses only; use links or read for other sites")
        val name = "$owner/$repo"
        val r = withContext(Dispatchers.IO) {
            DirectGet.get(FetchText.treeApi(owner, repo), null, "application/vnd.github+json") { !scopeActive() }
        }
        return when (r.code) {
            200 -> {
                val list = withContext(Dispatchers.Default) { FetchText.fileList(String(r.body, Charsets.UTF_8), owner, repo) }
                Triple(name, FetchText.slice(list, item.from, FetchDo.FILES, item.url), true)
            }
            401, 403, 404, 429 -> Triple(name, FetchText.repoUnreachable(r.code, owner, repo), false)
            else -> Triple(name, "Couldn't fetch: GitHub answered ${r.code}", false)
        }
    }

    private suspend fun raw(item: FetchItem, rawUrl: String): Triple<String, String, Boolean> {
        val name = item.url.substringAfterLast('/').substringBefore('?')
        val cookie = runCatching { CookieManager.getInstance().getCookie("https://github.com") }.getOrNull()
        val r = withContext(Dispatchers.IO) { DirectGet.get(rawUrl, cookie, null) { !scopeActive() } }
        if (r.code >= 400) {
            val hint = if (r.code == 404) " The file or repo may be private: Show a github.com page, sign in, then fetch again." else ""
            return Triple(name, "Couldn't fetch: GitHub answered ${r.code}.$hint", false)
        }
        if (!DirectGet.isText(r.type, r.body)) {
            return Triple(name, "Not a text file (${r.type ?: "unknown type"}, ${r.body.size} bytes), so it was skipped.", false)
        }
        val text = withContext(Dispatchers.Default) { String(r.body, Charsets.UTF_8) }
        val cut = if (r.cut) "\n[Only the first ${DirectGet.MAX_BYTES / (1 shl 20)} MB of this file was downloaded]" else ""
        return Triple(name, FetchText.slice(text, item.from, FetchDo.READ, item.url) + cut, true)
    }

    private suspend fun page(item: FetchItem, withText: Boolean): Triple<String, String, Boolean> {
        val r = reader()
        r.setLabel(item.url)
        val err = r.load(item.url)
        if (err != null && err != WebReader.TIMEOUT) {
            r.refused?.let { throw FetchBlocked(it) }
            throw FetchBlocked(err)
        }
        r.settle()
        var p = r.page()
        if (err == WebReader.TIMEOUT || FetchText.looksStuck(p.title, p.text, p.hasPassword)) {
            // A sign-in or a human check, probably: the person clears it in the sheet, then Grab.
            val line = "This page may need you (sign-in or a check). Tap Show, then Grab."
            ui.needsYou = line
            r.setLabel("Sign in or clear the check, then tap Grab.")
            if (!drawerOpen()) tell("$line It's in the Edge Drawer's Fetch view.")
            val d = CompletableDeferred<Boolean>()
            waiting = d
            val choice = withTimeoutOrNull(WAIT_FOR_PERSON_MS) { d.await() } ?: true
            waiting = null
            ui.needsYou = null
            hide()
            if (!choice) return Triple(p.title.ifEmpty { item.url }, "Couldn't fetch: skipped (it wanted a sign-in or a check).", false)
            r.settle(maxMs = 6_000)
            p = r.page()
        }
        val title = p.title.ifEmpty { item.url }
        val sb = StringBuilder()
        if (p.url.isNotEmpty() && p.url != item.url) sb.append("(Now at ").append(p.url).append(")\n")
        r.httpError?.let { sb.append("(The site answered HTTP ").append(it).append(")\n") }
        val links = FetchText.cleanLinks(p.links, p.url.ifEmpty { item.url })
        if (withText) {
            sb.append(FetchText.slice(p.text, item.from, FetchDo.READ, item.url))
            if (item.from == 0) sb.append("\n\n").append(FetchText.linkList(links))
        } else sb.append(FetchText.linkList(links))
        return Triple(title, sb.toString(), true)
    }

    private fun scopeActive() = job?.isActive == true

    companion object {
        const val WAIT_FOR_PERSON_MS = 10 * 60_000L
    }
}
