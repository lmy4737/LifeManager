package com.lifemanager.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.lifemanager.app.ui.LifeManagerApp
import com.lifemanager.app.ui.theme.LifeManagerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LifeManagerTheme {
                LifeManagerApp()
            }
        }
    }
}