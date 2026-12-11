package com.jupiterconnect

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.jupiterconnect.sync.SupabaseClient
import com.jupiterconnect.ui.LoginScreen
import com.jupiterconnect.ui.SplashScreen
import com.jupiterconnect.ui.theme.JupiterConnectTheme

/** Launcher activity: branded splash, then a simple sign-in screen if needed. */
class SplashActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            JupiterConnectTheme {
                val showLogin = remember { mutableStateOf(false) }
                // The splash already fades itself out; crossfade into the
                // sign-in screen instead of hard-cutting.
                AnimatedContent(
                    targetState = showLogin.value,
                    transitionSpec = {
                        fadeIn(tween(320, easing = FastOutSlowInEasing)) togetherWith
                            fadeOut(tween(240))
                    },
                    label = "splashToLogin",
                ) { login ->
                    if (login) {
                        // Plain sign-in screen after the splash, never a
                        // screen buried inside the app.
                        LoginScreen(onSuccess = { startHome() })
                    } else {
                        SplashScreen(
                            onDone = {
                                if (SupabaseClient.currentEmail() == null) {
                                    showLogin.value = true
                                } else {
                                    startHome()
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    private fun startHome() {
        startActivity(Intent(this, MainActivity::class.java))
        // Fade into the app instead of a hard cut.
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }
}
