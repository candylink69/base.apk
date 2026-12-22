package com.webapp.shell

import android.content.Context
import org.json.JSONObject

object ShellConfig {
    private const val FILE_NAME = "shell_config.json"

    fun load(context: Context): JSONObject {
        return try {
            val text = context.assets.open(FILE_NAME).bufferedReader().use { it.readText() }
            JSONObject(text)
        } catch (_: Exception) {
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
