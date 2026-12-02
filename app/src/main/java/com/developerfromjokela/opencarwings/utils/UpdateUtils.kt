package com.developerfromjokela.opencarwings.utils

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import com.developerfromjokela.opencarwings.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object UpdateUtils {
    suspend fun isAppUpToDate(context: Context): Boolean = withContext(Dispatchers.IO) {
        try {
            if (BuildConfig.DEBUG) return@withContext true
            val pkgInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            val versionName = pkgInfo.versionName
            val versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo)
            val currentTag = "v${versionName}(${versionCode})"

            val url = URL("https://api.github.com/repos/developerfromjokela/opencarwings-android/releases/latest")
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.requestMethod = "GET"
            conn.setRequestProperty("Accept", "application/vnd.github+json")

            conn.inputStream.bufferedReader().use { reader ->
                val latestTag = JSONObject(reader.readText()).getString("tag_name")
                return@withContext latestTag == currentTag
            }
        } catch (e: Exception) {
            e.printStackTrace()
            true
        }
    }

}