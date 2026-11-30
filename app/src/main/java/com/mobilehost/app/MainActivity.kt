package com.mobilehost.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.mobilehost.app.ui.MobileHostNavHost
import com.mobilehost.app.ui.theme.MobileHostTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Hand over from the splash theme (manifest) to the main theme.
        setTheme(R.style.Theme_MobileHost)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MobileHostTheme {
                MobileHostNavHost()
            }
        }
    }
}
