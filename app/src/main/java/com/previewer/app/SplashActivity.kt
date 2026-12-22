package com.webapp.shell

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import android.widget.ProgressBar
import androidx.appcompat.app.AppCompatActivity

class SplashActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val config = ShellConfig.load(this)
        val splash = ShellConfig.splashJson(config)
        val colors = ShellConfig.colorsJson(config)

        val enabled = splash.optBoolean("enabled", false)
        if (!enabled) {
            goToMain()
            return
        }

        setContentView(R.layout.activity_splash)

        val bgColor = parseColor(colors.optString("loading_background", "#000000"))
        window.decorView.setBackgroundColor(bgColor)

        val logo = findViewById<ImageView>(R.id.splashLogo)
        val progress = findViewById<ProgressBar>(R.id.splashProgress)

        // assets/splash_logo.png से लोगो लोड करें, नहीं तो ऐप आइकन दिखाएं
        try {
            assets.open("splash_logo.png").use { input ->
                logo.setImageBitmap(BitmapFactory.decodeStream(input))
            }
        } catch (_: Exception) {
            logo.setImageResource(R.mipmap.ic_launcher)
        }

        val delayMs = splash.optLong("duration_ms", 1500L)
        Handler(Looper.getMainLooper()).postDelayed({
            goToMain()
        }, delayMs)
    }

    private fun goToMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun parseColor(hex: String): Int {
        return try {
            Color.parseColor(hex)
        } catch (_: Exception) {
            Color.BLACK
        }
    }
}
