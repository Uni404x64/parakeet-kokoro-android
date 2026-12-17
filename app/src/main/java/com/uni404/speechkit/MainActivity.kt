package com.uni404.speechkit

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Palette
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
import com.uni404.speechkit.ui.FilesScreen
import com.uni404.speechkit.ui.HistoryScreen
import com.uni404.speechkit.ui.LiveScreen
import com.uni404.speechkit.ui.SetupScreen
import com.uni404.speechkit.ui.SpeakScreen
import com.uni404.speechkit.ui.SpeechKitTheme
import com.uni404.speechkit.ui.StyleScreen
import com.uni404.speechkit.ui.YouTubeScreen

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) vm.handleIntent(intent)
        setContent {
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
    Tab.STYLE -> Icons.Filled.Palette
}

@Composable
private fun Root(vm: AppViewModel) {
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(vm.toast) {
        vm.toast?.let { snack.showSnackbar(it); vm.toast = null }
    }
    val ready = vm.modelsReady
    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            if (ready) NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = vm.tab == t,
                        onClick = { vm.tab = t },
                        icon = { Icon(t.icon(), null) },
                        label = { Text(t.label, maxLines = 1) },
                        alwaysShowLabel = false,
                    )
                }
            }
        },
    ) { pad ->
        Box(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)
        ) {
            if (!ready) SetupScreen(vm)
            else when (vm.tab) {
                Tab.SPEAK -> SpeakScreen(vm)
                Tab.FILES -> FilesScreen(vm)
                Tab.YOUTUBE -> YouTubeScreen(vm)
                Tab.LIVE -> LiveScreen(vm)
                Tab.HISTORY -> HistoryScreen(vm)
                Tab.STYLE -> StyleScreen(vm)
            }
        }
    }
}
