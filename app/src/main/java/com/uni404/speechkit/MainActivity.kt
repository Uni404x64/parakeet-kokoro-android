package com.uni404.speechkit

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import android.graphics.Color as AColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import com.uni404.speechkit.ui.BackgroundCanvas
import com.uni404.speechkit.ui.ClipScreen
import com.uni404.speechkit.ui.HistorySheet
import com.uni404.speechkit.ui.HudTopBar
import com.uni404.speechkit.ui.LocalSpec
import com.uni404.speechkit.ui.HudStrip
import com.uni404.speechkit.ui.pitchTint
import com.uni404.speechkit.audio.Telemetry
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import com.uni404.speechkit.ui.SettingsPage
import com.uni404.speechkit.ui.SetupScreen
import com.uni404.speechkit.ui.SpeakScreen
import com.uni404.speechkit.ui.SpeechKitTheme
import com.uni404.speechkit.ui.TextScreen
import com.uni404.speechkit.ui.c

class MainActivity : ComponentActivity() {
    companion object {
        /** From the share router: what to do with the shared item without asking. */
        const val EXTRA_DIRECT = "com.uni404.speechkit.DIRECT"
        const val DIRECT_CLIP = "clip"
        const val DIRECT_READ = "read"
    }

    private val vm: AppViewModel by viewModels()
    private var askedNotifications = false
    // Android 13+: the running-session notification needs this. A "no" changes nothing else:
    // dictation, read-aloud and downloads still run, just without the notification.
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) vm.handleIntent(intent)
        setContent {
            val dark = vm.theme.dark
            LaunchedEffect(dark) {
                // light icons on a dark theme, dark icons on a light one
                val style = if (dark) SystemBarStyle.dark(AColor.TRANSPARENT)
                else SystemBarStyle.light(AColor.TRANSPARENT, AColor.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            SpeechKitTheme(vm.theme) { Root(vm) }
            // Watching a video keeps the screen on too, like any video player.
            val keepOn = vm.busy || (vm.clipPlaying && vm.clipHasVideo)
            LaunchedEffect(keepOn) {
                if (keepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        // Ask for notifications the first time a session starts, not at launch.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                SessionWork.state.collect { w ->
                    if (w.any && !askedNotifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) {
                        askedNotifications = true
                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }
        }
    }

    // The HUD meter only runs while the app is on screen; audio work doesn't depend on it.
    override fun onStart() { super.onStart(); vm.telemetry.visible = true; SessionWork.appVisible = true; vm.refreshHistory(); vm.refreshClipCache() }
    override fun onStop() { vm.telemetry.visible = false; SessionWork.appVisible = false; super.onStop() }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        vm.handleIntent(intent)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Root(vm: AppViewModel) {
    val snack = remember { SnackbarHostState() }
    val shareCtx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(vm.shareRequest) {
        // A finished share-action notification's Share button: hand the text to Android's share sheet.
        val t = vm.shareRequest ?: return@LaunchedEffect
        vm.shareRequest = null
        com.uni404.speechkit.ui.shareText(shareCtx, t)
    }
    LaunchedEffect(vm.toast) {
        vm.toast?.let { snack.showSnackbar(it); vm.toast = null }
    }
    val spec = LocalSpec.current
    // One pager state for the pages and the tab pill, so the pill slides with a swipe.
    val pager = rememberPagerState(initialPage = vm.mode.ordinal) { Mode.entries.size }
    // Bare icons (History, Settings, Copy...) take LocalContentColor, which defaults to black.
    // Give the whole screen the theme's text color so they show on every theme.
    CompositionLocalProvider(LocalContentColor provides spec.text.c(), com.uni404.speechkit.ui.LocalSurfaceAlpha provides vm.surfaceAlpha) {
    Box(Modifier.fillMaxSize().background(spec.background.c())) {
        BackgroundCanvas(vm)
        // While Settings is open only the background sits behind it, so Panel opacity shows on its own.
        if (vm.showSettings && vm.modelsReady) {
        } else if (!vm.modelsReady) {
            Box(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp)) { SetupScreen(vm) }
        } else {
            // imePadding lifts the card's bottom buttons above the keyboard. The card reaches
            // the bottom edge, so each mode's main buttons sit at thumb height.
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                HudTopBar(vm, position = { pager.currentPage + pager.currentPageOffsetFraction })
                HudStrip(vm, onTap = { vm.showTelemetry = !vm.showTelemetry })
                val cardShape = MaterialTheme.shapes.large
                val hsv = remember { FloatArray(3) }
                Surface(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 2.dp, bottom = 8.dp)
                        // Live mic: the card's edge glows with your voice (drawn only, no recomposition).
                        .drawWithContent {
                            drawContent()
                            val t = vm.telemetry
                            if (t.source.value == Telemetry.Source.MIC) {
                                val l = t.level.floatValue
                                if (l > 0.03f) drawOutline(
                                    cardShape.createOutline(size, layoutDirection, this),
                                    color = pitchTint(spec.accent.c(), t.pitchShift.floatValue, hsv).copy(alpha = (l * 0.8f).coerceAtMost(0.8f)),
                                    style = Stroke((1f + l * 2.5f).dp.toPx()),
                                )
                            }
                        },
                    shape = MaterialTheme.shapes.large,
                    color = spec.surface.c().copy(alpha = 0.86f * vm.surfaceAlpha.cards),
                    contentColor = spec.text.c(),
                    border = BorderStroke(1.dp, spec.accent.c().copy(alpha = 0.45f)),
                ) {
                    ModePager(vm, pager)
                }
            }
        }
        // Settings: a full page over the app; Back closes it.
        if (vm.showSettings) SettingsPage(vm) { vm.showSettings = false }
        // Clip's Watch mode: the file full screen, over everything.
        else if (vm.clipWatching && vm.clipPlayer != null && vm.mode == Mode.CLIP) com.uni404.speechkit.ui.WatchScreen(vm)
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).systemBarsPadding().imePadding().padding(bottom = 76.dp))
    }
    }
    // Clip's player never keeps playing behind another mode (its page now stays composed).
    LaunchedEffect(vm.mode) { if (vm.mode != Mode.CLIP) { vm.clipPlayer?.pause(); vm.clipWatching = false } }
    if (vm.showHistory) HistorySheet(vm) { vm.showHistory = false }
}

/**
 * Speak | Clip | Text as swipeable pages, kept in step with vm.mode both ways.
 *
 * A tap sets vm.mode and the pager animates there. A swipe moves the pager and, once it
 * comes to rest, sets vm.mode. Only a scroll the user dragged writes back to vm.mode: a tab
 * animation that a quick second tap cut short also "settles" on a page, and copying that
 * page back used to overwrite the new tap and leave the pager a few percent off a page.
 */
@Composable
private fun ModePager(vm: AppViewModel, pager: PagerState) {
    val scope = rememberCoroutineScope()
    var userSwiped by remember { mutableStateOf(false) }

    LaunchedEffect(pager) {
        pager.interactionSource.interactions.collect { if (it is DragInteraction.Start) userSwiped = true }
    }
    // Tab tap (or any code that sets vm.mode): go there, unless already resting on it.
    LaunchedEffect(vm.mode) {
        val target = vm.mode.ordinal
        if (pager.currentPage == target && abs(pager.currentPageOffsetFraction) < 0.001f) return@LaunchedEffect
        userSwiped = false
        pager.animateScrollToPage(target)
    }
    // Each time scrolling stops: a finished swipe sets the mode, and the pager never rests
    // between pages.
    LaunchedEffect(pager) {
        snapshotFlow { pager.isScrollInProgress }.collectLatest { scrolling ->
            if (scrolling) return@collectLatest
            delay(60) // a drag hands over to its fling here; let that start before judging
            if (pager.isScrollInProgress) return@collectLatest
            if (abs(pager.currentPageOffsetFraction) > 0.001f) {
                val target = if (userSwiped) pager.currentPage else vm.mode.ordinal
                // Own coroutine: the scroll it starts would cancel this collector's block.
                scope.launch { pager.animateScrollToPage(target) }
                return@collectLatest
            }
            if (userSwiped) {
                userSwiped = false
                val m = Mode.entries[pager.currentPage]
                if (vm.mode != m) vm.mode = m
            }
        }
    }
    // Swipe works in every mode. Clip's trim strip consumes its own horizontal drags, so
    // dragging a handle never changes the page. One page either side stays composed so a
    // swipe doesn't rebuild the next screen (and Clip's player) mid-gesture.
    HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { it }) { page ->
        Box(Modifier.fillMaxSize().padding(12.dp)) {
            when (Mode.entries[page]) {
                Mode.SPEAK -> SpeakScreen(vm)
                Mode.CLIP -> ClipScreen(vm)
                Mode.TEXT -> TextScreen(vm)
            }
        }
    }
}

fun buildLabel(): String = "SpeechKit 404 · build ${BuildConfig.BUILD_NUMBER} · ${BuildConfig.GIT_SHA}"

