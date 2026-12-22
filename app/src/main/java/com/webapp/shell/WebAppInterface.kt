package com.webapp.shell

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

class WebAppInterface(
    private val activity: MainActivity,
    private val webView: WebView,
    private val config: org.json.JSONObject
) {

    private companion object {
        const val CHANNEL_ID = "webapp_notification_channel"
    }

    @JavascriptInterface
    fun toast(message: String) {
        activity.runOnUiThread {
            Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
        }
    }

    @JavascriptInterface
    fun vibrate(milliseconds: Long) {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = activity.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            activity.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        if (milliseconds <= 0) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(milliseconds, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(milliseconds)
        }
    }

    @JavascriptInterface
    fun showNotification(title: String, message: String) {
        val manager = NotificationManagerCompat.from(activity)
        if (!manager.areNotificationsEnabled()) {
            toast("Notification permission not granted")
            return
        }
        // The channel must exist even when the background service never started.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activity.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Notifications", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val notification = NotificationCompat.Builder(activity, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            manager.notify(System.currentTimeMillis().toInt(), notification)
        } catch (_: SecurityException) {
            toast("Notification permission not granted")
        }
    }

    @JavascriptInterface
    fun saveToGallery(base64Data: String, fileName: String, mimeType: String): Boolean {
        return try {
            val clean = base64Data.substringAfter(",", base64Data)
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            val name = if (fileName.isBlank()) "image_${System.currentTimeMillis()}.png" else fileName

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType.ifBlank { "image/png" })
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
                }
                val uri = activity.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return false
                val stream = activity.contentResolver.openOutputStream(uri) ?: throw IOException("Cannot open file")
                stream.use { it.write(bytes) }
                true
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "WebApp")
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, name)
                FileOutputStream(file).use { it.write(bytes) }
                MediaStore.Images.Media.insertImage(activity.contentResolver, file.absolutePath, name, null)
                true
            }
        } catch (e: Exception) {
            activity.runOnUiThread { Toast.makeText(activity, "Save failed: ${e.message}", Toast.LENGTH_SHORT).show() }
            false
        }
    }

    @JavascriptInterface
    fun printPage() {
        activity.runOnUiThread {
            val printManager = activity.getSystemService(Context.PRINT_SERVICE) as PrintManager
            val adapter = webView.createPrintDocumentAdapter("WebPage")
            printManager.print("WebPage", adapter, PrintAttributes.Builder().build())
        }
    }

    @JavascriptInterface
    fun shareText(text: String) {
        activity.runOnUiThread {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            activity.startActivity(Intent.createChooser(intent, "Share"))
        }
    }

    @JavascriptInterface
    fun openExternal(url: String) {
        activity.runOnUiThread {
            try {
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: Exception) {}
        }
    }

    @JavascriptInterface
    fun getAppVersion(): String {
        return try {
            val pInfo = activity.packageManager.getPackageInfo(activity.packageName, 0)
            pInfo.versionName ?: "1.0"
        } catch (_: Exception) { "1.0" }
    }

    @JavascriptInterface
    fun requestPermissions() {
        activity.runOnUiThread {
            activity.permissionManager?.requestOnDemand()
        }
    }

    @JavascriptInterface
    fun exitApp() {
        activity.runOnUiThread {
            activity.showExitDialog()
        }
    }
}
