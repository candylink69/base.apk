package com.previewer.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.ActivityResultLauncher
import androidx.core.content.ContextCompat
import org.json.JSONObject

object ShellConfig {
    private const val FILE_NAME = "shell_config.json"

    fun load(context: Context): JSONObject {
        return try {
            val text = context.assets.open(FILE_NAME).bufferedReader().use { it.readText() }
            JSONObject(text)
        } catch (e: Exception) {
            JSONObject()
        }
    }

    fun permissionsJson(config: JSONObject): JSONObject =
        config.optJSONObject("permissions") ?: JSONObject()

    fun navigationJson(config: JSONObject): JSONObject =
        config.optJSONObject("navigation") ?: JSONObject()

    fun backgroundJson(config: JSONObject): JSONObject =
        config.optJSONObject("background") ?: JSONObject()

    fun displayJson(config: JSONObject): JSONObject =
        config.optJSONObject("display") ?: JSONObject()

    fun colorsJson(config: JSONObject): JSONObject =
        config.optJSONObject("colors") ?: JSONObject()

    fun contentJson(config: JSONObject): JSONObject =
        config.optJSONObject("content") ?: JSONObject()

    fun splashJson(config: JSONObject): JSONObject =
        config.optJSONObject("splash") ?: JSONObject()

    fun appJson(config: JSONObject): JSONObject =
        config.optJSONObject("app") ?: JSONObject()
}

class PermissionManager(
    private val activity: Activity,
    private val config: JSONObject,
    private val launcher: ActivityResultLauncher<Array<String>>
) {

    private fun normalize(perm: String): String {
        return when (perm) {
            "Local Network" -> Manifest.permission.ACCESS_NETWORK_STATE
            "Precise Location" -> Manifest.permission.ACCESS_FINE_LOCATION
            "Approximate Location" -> Manifest.permission.ACCESS_COARSE_LOCATION
            "Selected Photos" -> if (Build.VERSION.SDK_INT >= 34)
                "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
            else Manifest.permission.READ_MEDIA_IMAGES
            "Photo Locations" -> Manifest.permission.ACCESS_MEDIA_LOCATION
            "Notifications" -> Manifest.permission.POST_NOTIFICATIONS
            else -> perm
        }
    }

    fun getRuntimePermissions(): List<String> {
        val permJson = ShellConfig.permissionsJson(config)
        val arr = permJson.optJSONArray("runtime_permissions") ?: return emptyList()
        val result = mutableListOf<String>()

        for (i in 0 until arr.length()) {
            val p = normalize(arr.optString(i))
            if (isApplicableForSdk(p) && !result.contains(p)) {
                result.add(p)
            }
        }
        return result
    }

    private fun isApplicableForSdk(perm: String): Boolean {
        return when (perm) {
            Manifest.permission.POST_NOTIFICATIONS -> Build.VERSION.SDK_INT >= 33
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED -> Build.VERSION.SDK_INT >= 33
            Manifest.permission.READ_EXTERNAL_STORAGE -> Build.VERSION.SDK_INT <= 32
            Manifest.permission.WRITE_EXTERNAL_STORAGE -> Build.VERSION.SDK_INT <= 29
            else -> true
        }
    }

    fun getMissingPermissions(): Array<String> {
        return getRuntimePermissions().filter {
            ContextCompat.checkSelfPermission(activity, it) != PackageManager.PERMISSION_GRANTED
        }.toTypedArray()
    }

    fun askAtLaunchIfNeeded() {
        val permJson = ShellConfig.permissionsJson(config)
        val askAtLaunch = permJson.optBoolean("ask_at_launch", false)
        if (!askAtLaunch) return

        val missing = getMissingPermissions()
        if (missing.isNotEmpty()) {
            launcher.launch(missing)
        }
    }

    fun requestOnDemand() {
        val missing = getMissingPermissions()
        if (missing.isNotEmpty()) {
            launcher.launch(missing)
        }
    }
}
