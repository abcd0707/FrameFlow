package com.dsh.transcoder

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.dsh.transcoder.core.Phase
import com.dsh.transcoder.core.TranscodeCenter
import com.dsh.transcoder.ui.AppModel
import com.dsh.transcoder.ui.Screen
import com.dsh.transcoder.ui.ThemeMode
import com.dsh.transcoder.ui.UiStyle
import com.dsh.transcoder.ui.TranscodeApp

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = getSharedPreferences("transcoder_prefs", Context.MODE_PRIVATE)
        AppModel.themeMode = runCatching {
            ThemeMode.valueOf(prefs.getString("theme_mode", ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM)
        AppModel.uiStyle = runCatching {
            UiStyle.valueOf(prefs.getString("ui_style", UiStyle.MOCHI.name) ?: UiStyle.MOCHI.name)
        }.getOrDefault(UiStyle.MOCHI)
        openProgressIfNeeded(intent)
        setContent {
            TranscodeApp()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openProgressIfNeeded(intent)
    }

    private fun openProgressIfNeeded(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_PROGRESS, false) != true) return
        when (TranscodeCenter.state.value.phase) {
            Phase.RUNNING, Phase.SUCCESS, Phase.FAILED -> AppModel.screen = Screen.PROGRESS
            else -> Unit
        }
    }

    companion object {
        const val EXTRA_OPEN_PROGRESS = "open_progress"
    }
}
