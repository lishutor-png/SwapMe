package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.common.AppContainer
import com.example.navigation.SwapMeApp
import com.example.ui.theme.SwapMeTheme

class MainActivity : ComponentActivity() {
    private val appContainer: AppContainer by lazy { AppContainer(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SwapMeTheme {
                SwapMeApp(container = appContainer)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            appContainer.tempFileManager.cleanupAll()
            appContainer.ortSessionFactory.close()
        }
    }
}
