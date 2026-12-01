package com.jupiterconnect

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
                if (showLogin.value) {
                    // Plain sign-in screen after the splash, never an animation
                    // and never a screen buried inside the app.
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

    private fun startHome() {
        startActivity(Intent(this, MainActivity::class.java))
        overridePendingTransition(0, 0)
        finish()
    }
}
