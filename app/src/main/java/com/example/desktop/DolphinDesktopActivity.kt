package com.example.desktop

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.ui.screens.DesktopModeScreen
import com.example.ui.theme.ForeverHeavenTheme

/**
 * Optional Android Home Screen (CATEGORY_HOME) activity hosting Dolphin Computer Mode.
 * Users can choose to keep their default phone launcher or switch to Dolphin Desktop
 * anytime via Settings -> Default Home App.
 */
class DolphinDesktopActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ForeverHeavenTheme {
                DesktopModeScreen(
                    onExit = { finish() },
                )
            }
        }
    }
}
