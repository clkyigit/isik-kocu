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

    // Kullanıcı uygulamadan çıkınca (ana ekran, son uygulamalar, ekran kapanması) tamamen kapan:
    // arka planda kamera, sensör, ses ya da lamba döngüsü çalışmaz.
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !Leave.expected && !isFinishing) finishAndRemoveTask()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing && !isChangingConfigurations) {
            android.os.Handler(mainLooper).postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 300)
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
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
