package com.zardov.pricer.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class Release(val build: Int, val tag: String, val notes: String, val assetUrl: String, val viaApi: Boolean)

sealed class UpdateCheck {
    data class Newer(val release: Release) : UpdateCheck()
    object UpToDate : UpdateCheck()
    data class Error(val message: String) : UpdateCheck()
}

/** Проверка и установка обновлений из релизов GitHub (APK собирается автоматически). */
object Updater {
    const val REPO = "alijonzardov97-cmyk/pricer"

    private val client = OkHttpClient.Builder()
        .callTimeout(120, TimeUnit.SECONDS)
        .build()

    private fun req(url: String, token: String, accept: String): Request {
        val b = Request.Builder().url(url).header("Accept", accept)
        if (token.isNotBlank()) b.header("Authorization", "Bearer $token")
        return b.build()
    }

    /** Номер сборки берётся из тега v1.0.N: N совпадает с versionCode приложения. */
    fun check(currentBuild: Int, token: String): UpdateCheck {
        return try {
            client.newCall(req("https://api.github.com/repos/$REPO/releases/latest", token, "application/vnd.github+json"))
                .execute().use { resp ->
                    if (resp.code == 404) {
                        return UpdateCheck.Error(
                            if (token.isBlank()) "Репозиторий закрыт: нужен токен GitHub (экран «Ключи»)"
                            else "Релизов пока нет или токен не подходит"
                        )
                    }
                    if (!resp.isSuccessful) return UpdateCheck.Error("GitHub ответил кодом ${resp.code}")
                    val j = JSONObject(resp.body?.string() ?: return UpdateCheck.Error("пустой ответ"))
                    val tag = j.optString("tag_name")
                    val build = tag.substringAfterLast('.').toIntOrNull() ?: return UpdateCheck.Error("непонятный тег $tag")
                    val assets = j.optJSONArray("assets")
                    if (assets == null || assets.length() == 0) return UpdateCheck.Error("в релизе нет файла APK")
                    val a = assets.getJSONObject(0)
                    val viaApi = token.isNotBlank()
                    val url = if (viaApi) a.optString("url") else a.optString("browser_download_url")
                    if (build > currentBuild) {
                        UpdateCheck.Newer(Release(build, tag, j.optString("name"), url, viaApi))
                    } else UpdateCheck.UpToDate
                }
        } catch (e: Exception) {
            UpdateCheck.Error(e.message ?: "нет связи")
        }
    }

    /** Скачивает APK в кэш приложения. */
    fun download(ctx: Context, r: Release, token: String): File {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "pricer-${r.build}.apk")
        val accept = if (r.viaApi) "application/octet-stream" else "*/*"
        client.newCall(req(r.assetUrl, token, accept)).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("загрузка не удалась: код ${resp.code}")
            val body = resp.body ?: throw IllegalStateException("пустой файл")
            out.outputStream().use { o -> body.byteStream().copyTo(o) }
        }
        return out
    }

    /** Открывает системный установщик. Если разрешения на установку нет, открывает экран настройки. */
    fun install(ctx: Context, apk: File): Boolean {
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        return true
    }
}
