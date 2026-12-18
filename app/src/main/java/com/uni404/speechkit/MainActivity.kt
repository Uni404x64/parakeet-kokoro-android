package com.uni404.speechkit

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.saveable.rememberSaveable
import android.graphics.Color as AColor
import com.uni404.speechkit.ui.FilesScreen
import com.uni404.speechkit.ui.HistoryScreen
import com.uni404.speechkit.ui.LiveScreen
import com.uni404.speechkit.ui.SetupScreen
import com.uni404.speechkit.ui.SpeakScreen
import com.uni404.speechkit.ui.SpeechKitTheme
import com.uni404.speechkit.ui.SettingsScreen
import com.uni404.speechkit.ui.YouTubeScreen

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

private fun Tab.icon() = when (this) {
    Tab.SPEAK -> Icons.Filled.RecordVoiceOver
    Tab.FILES -> Icons.Filled.AudioFile
    Tab.YOUTUBE -> Icons.Filled.PlayCircle
    Tab.LIVE -> Icons.Filled.Mic
    Tab.HISTORY -> Icons.Filled.History
    Tab.SETTINGS -> Icons.Filled.Settings
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Root(vm: AppViewModel) {
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(vm.toast) {
        vm.toast?.let { snack.showSnackbar(it); vm.toast = null }
    }
    val ready = vm.modelsReady
    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        topBar = { BuildMark() },
        bottomBar = {
            if (ready) NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = vm.tab == t,
                        onClick = { vm.tab = t },
                        icon = { Icon(t.icon(), null) },
                        label = { Text(t.label, maxLines = 1) },
                        alwaysShowLabel = true,
                    )
                }
            }
        },
    ) { pad ->
        // Each tab keeps its own scroll position.
        val scrolls = rememberSaveable(saver = scrollMapSaver) { HashMap<Tab, ScrollState>() }
        fun scroll(t: Tab) = scrolls.getOrPut(t) { ScrollState(0) }
        // imePadding lifts the bottom docks above the keyboard.
        Box(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad).imePadding()) {
            if (!ready) Box(Modifier.fillMaxSize().verticalScroll(scroll(Tab.SETTINGS)).padding(16.dp)) { SetupScreen(vm) }
            else {
                // Swipe left or right to change tabs; the bottom bar and the pager stay in step.
                val pager = rememberPagerState(initialPage = vm.tab.ordinal) { Tab.entries.size }
                LaunchedEffect(vm.tab) {
                    if (pager.currentPage != vm.tab.ordinal) pager.animateScrollToPage(vm.tab.ordinal)
                }
                LaunchedEffect(pager.settledPage) {
                    val t = Tab.entries[pager.settledPage]
                    if (vm.tab != t) vm.tab = t
                }
                HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 0, key = { it }) { page ->
                    when (Tab.entries[page]) {
                        Tab.SPEAK -> SpeakScreen(vm)
                        Tab.FILES -> FilesScreen(vm, scroll(Tab.FILES))
                        Tab.YOUTUBE -> YouTubeScreen(vm, scroll(Tab.YOUTUBE))
                        Tab.LIVE -> LiveScreen(vm, scroll(Tab.LIVE))
                        Tab.HISTORY -> HistoryScreen(vm)
                        Tab.SETTINGS -> SettingsScreen(vm, scroll(Tab.SETTINGS))
                    }
                }
            }
        }
    }
}

/** Small muted build label at the top, so testers always know which build they're on. */
@Composable
private fun BuildMark() {
    androidx.compose.foundation.layout.Box(
        Modifier.fillMaxWidth().windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.statusBars),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        Text(
            buildLabel(),
            fontSize = 10.sp,
            color = androidx.compose.material3.MaterialTheme.colorScheme.onBackground.copy(alpha = 0.45f),
            maxLines = 1,
        )
    }
}

fun buildLabel(): String = "SpeechKit 404 · build ${BuildConfig.BUILD_NUMBER} · ${BuildConfig.GIT_SHA}"

private val scrollMapSaver = androidx.compose.runtime.saveable.Saver<HashMap<Tab, ScrollState>, List<Int>>(
    save = { m -> Tab.entries.map { m[it]?.value ?: 0 } },
    restore = { l -> HashMap<Tab, ScrollState>().apply { Tab.entries.forEachIndexed { i, t -> put(t, ScrollState(l.getOrElse(i) { 0 })) } } },
)
