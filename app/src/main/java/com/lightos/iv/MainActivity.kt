package com.lightos.iv

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import com.lightos.iv.design.Light
import com.lightos.iv.design.LightTheme

/**
 * The single HOME activity. Edge-to-edge with transparent bars (never immersive, so the
 * system home/back gestures work on the first swipe). Pressing Home while LightOS is in
 * front arrives here as [onNewIntent] and returns everything to the resting screen.
 */
class MainActivity : ComponentActivity() {
    private val vm: LightOsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        keepUpright(resources.configuration)

        setContent {
            val surface by vm.surface.collectAsState()
            LightTheme(surface) {
                val light = Light.palette.isLight
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = light
                        isAppearanceLightNavigationBars = light
                    }
                }
                LightOsRoot(vm)
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        keepUpright(newConfig)
    }

    /** Sideways, a phone has no room for home's words. Tablets and open foldables do. */
    private fun keepUpright(config: Configuration) {
        requestedOrientation =
            if (config.smallestScreenWidthDp < 600) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) {
            val alreadyHere = hasWindowFocus() && (intent.flags and Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT) == 0
            vm.goHome(instant = !alreadyHere)
        }
    }

    override fun onStart() {
        super.onStart()
        vm.onShown()
    }

    override fun onResume() {
        super.onResume()
        // After onNewIntent in every order Android uses, so going home can't close the report.
        vm.onReady()
    }

    override fun onStop() {
        super.onStop()
        vm.onHidden()
    }
}
