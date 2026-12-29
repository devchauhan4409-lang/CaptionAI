package com.captionai.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.captionai.app.ui.CaptionAiNavHost
import com.captionai.app.ui.theme.CaptionAiTheme
import com.captionai.app.ui.theme.StudioBackground

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as CaptionAiApp
        setContent {
            CaptionAiTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = StudioBackground
                ) {
                    CaptionAiNavHost(app = app)
                }
            }
        }
    }
}
