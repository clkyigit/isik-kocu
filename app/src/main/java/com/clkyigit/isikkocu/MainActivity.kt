package com.clkyigit.isikkocu

import android.content.Context
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

/** Uygulama kendi açtığı bir ekrana (izin, paylaş, satın alma, fotoğraf seçici) geçerken kapanmasın. */
object Leave {
    @Volatile var expected = false
}

class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        Leave.expected = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.appContext = applicationContext
        Cloud.init(this)
        Pro.init(this)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Gold,
                    onPrimary = Color.Black,
                    primaryContainer = Color(0xFF5C4512),
                    onPrimaryContainer = Gold,
                    secondary = Gold,
                    onSecondary = Color.Black,
                    tertiary = Gold
                )
            ) {
                AppRoot()
            }
        }
    }
}
