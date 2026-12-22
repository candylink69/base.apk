package com.previewer.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import android.widget.ProgressBar
import android.widget.ImageView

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

        val progress = findViewById<ProgressBar>(R.id.splashProgress)
        val logo = findViewById<ImageView>(R.id.splashLogo)
        logo.setImageResource(R.mipmap.ic_launcher)

        Handler(Looper.getMainLooper()).postDelayed({
            goToMain()
        }, 1500)
    }

    private fun goToMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun parseColor(hex: String): Int {
        return try { Color.parseColor(hex) } catch (_: Exception) { Color.BLACK }
    }
}
