package com.uni404.speechkit

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import android.graphics.Color as AColor
import com.uni404.speechkit.ui.BackgroundCanvas
import com.uni404.speechkit.ui.ClipScreen
import com.uni404.speechkit.ui.HistorySheet
import com.uni404.speechkit.ui.HudTopBar
import com.uni404.speechkit.ui.LocalSpec
import com.uni404.speechkit.ui.ModeSwitcher
import com.uni404.speechkit.ui.SettingsSheet
import com.uni404.speechkit.ui.SetupScreen
import com.uni404.speechkit.ui.SpeakScreen
import com.uni404.speechkit.ui.SpeechKitTheme
import com.uni404.speechkit.ui.TextScreen
import com.uni404.speechkit.ui.c

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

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
            LaunchedEffect(vm.busy) {
                if (vm.busy) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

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
    LaunchedEffect(vm.toast) {
        vm.toast?.let { snack.showSnackbar(it); vm.toast = null }
    }
    val spec = LocalSpec.current
    Box(Modifier.fillMaxSize().background(spec.background.c())) {
        BackgroundCanvas(vm)
        if (!vm.modelsReady) {
            Box(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp)) { SetupScreen(vm) }
        } else {
            // imePadding lifts the card's bottom buttons above the keyboard.
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                HudTopBar(vm)
                Surface(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp),
                    shape = MaterialTheme.shapes.large,
                    color = spec.surface.c().copy(alpha = 0.86f),
                    border = BorderStroke(1.dp, spec.accent.c().copy(alpha = 0.45f)),
                ) {
                    // Swipe between modes too, except in Clip where dragging moves the trim handles.
                    val pager = rememberPagerState(initialPage = vm.mode.ordinal) { Mode.entries.size }
                    LaunchedEffect(vm.mode) {
                        if (pager.currentPage != vm.mode.ordinal) pager.animateScrollToPage(vm.mode.ordinal)
                    }
                    LaunchedEffect(pager.settledPage) {
                        val m = Mode.entries[pager.settledPage]
                        if (vm.mode != m) vm.mode = m
                    }
                    HorizontalPager(
                        state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 0, key = { it },
                        userScrollEnabled = vm.mode != Mode.CLIP,
                    ) { page ->
                        Box(Modifier.fillMaxSize().padding(12.dp)) {
                            when (Mode.entries[page]) {
                                Mode.SPEAK -> SpeakScreen(vm)
                                Mode.CLIP -> ClipScreen(vm)
                                Mode.TEXT -> TextScreen(vm)
                            }
                        }
                    }
                }
                // The switcher hides while typing so the keyboard leaves room for the text.
                if (!WindowInsets.isImeVisible) Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    ModeSwitcher(vm)
                }
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).systemBarsPadding().padding(bottom = 64.dp))
    }
    if (vm.showHistory) HistorySheet(vm) { vm.showHistory = false }
    if (vm.showSettings) SettingsSheet(vm) { vm.showSettings = false }
}

fun buildLabel(): String = "SpeechKit 404 · build ${BuildConfig.BUILD_NUMBER} · ${BuildConfig.GIT_SHA}"

