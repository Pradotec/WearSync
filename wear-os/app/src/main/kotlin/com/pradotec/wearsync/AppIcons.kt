package com.pradotec.wearsync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import com.pradotec.wearsync.bluetooth.LinkLog
import com.pradotec.wearsync.health.Vault
import com.pradotec.wearsync.health.replaceWith
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** The icons of the iPhone's apps, encrypted on the watch: they tell which apps its owner uses. */
class AppIcons(context: Context, private val vault: Vault) {
    private val folder = File(context.noBackupFilesDir, "icons")
    private val known = mutableMapOf<String, Icon>()

    private class Icon(val round: Bitmap, val mark: AppMark?)

    /** Round, as notifications show it. Null when it is not there yet. */
    operator fun get(appId: String): Bitmap? = find(appId)?.round

    fun mark(appId: String): AppMark? = find(appId)?.mark

    private fun find(appId: String) = known[appId] ?: read(appId)?.also { known[appId] = it }

    /** False when it is not a picture. */
    fun add(appId: String, image: ByteArray): Boolean {
        val icon = decode(image) ?: return false
        known[appId] = icon
        try {
            folder.mkdirs()
            folder.listFiles()?.takeIf { it.size >= MAX }?.minByOrNull(File::lastModified)?.delete()
            file(appId).replaceWith(vault.seal(image))
        } catch (e: IOException) {
            LinkLog.add("icon not stored: ${e.javaClass.simpleName}")
        }
        return true
    }

    fun clear() {
        known.clear()
        folder.deleteRecursively()
    }

    private fun read(appId: String) = file(appId).takeIf(File::exists)?.readBytes()?.let(vault::open)?.let(::decode)

    private fun file(appId: String) = File(folder, MessageDigest.getInstance("SHA-256").digest(appId.toByteArray()).take(16).joinToString("") { "%02x".format(it) })

    private fun decode(image: ByteArray): Icon? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(image, 0, image.size, bounds)
        if (bounds.outWidth !in 1..1_024 || bounds.outHeight !in 1..1_024) return null
        val square = BitmapFactory.decodeByteArray(image, 0, image.size)?.scale(SIZE, SIZE) ?: return null
        val round = createBitmap(SIZE, SIZE)
        Canvas(round).drawCircle(SIZE / 2f, SIZE / 2f, SIZE / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) })
        return Icon(round, AppMark.from(square))
    }

    private companion object {
        const val SIZE = 128
        const val MAX = 300
    }
}
