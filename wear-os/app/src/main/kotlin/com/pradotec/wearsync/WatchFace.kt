package com.pradotec.wearsync

import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import androidx.wear.watchfacepush.WatchFacePushManager
import androidx.wear.watchfacepush.WatchFacePushManagerFactory
import com.pradotec.wearsync.bluetooth.LinkLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** WearSync's own watch face, which Wear OS 6 lets an app install. It is in the app: nothing is downloaded. */
class WatchFace(private val context: Context) {
    enum class State { UNSUPPORTED, ABSENT, INSTALLED, ACTIVE }

    private val manager by lazy { WatchFacePushManagerFactory.createWatchFacePushManager(context) }

    /** Null when the watch did not answer. */
    suspend fun state(): State? {
        if (!supported()) return State.UNSUPPORTED
        return attempt("state") {
            when {
                manager.listWatchFaces().installedWatchFaceDetails.none { it.packageName == PACKAGE } -> State.ABSENT
                manager.isWatchFaceActive(PACKAGE) -> State.ACTIVE
                else -> State.INSTALLED
            }
        }
    }

    /** Installs or updates it, and puts it on the watch if the wearer allowed that, which Wear OS accepts once only. */
    suspend fun install(): State? {
        val installed = attempt("list") { manager.listWatchFaces().installedWatchFaceDetails } ?: return null
        val before = installed.firstOrNull()
        put(before) ?: run {
            // One that was signed with another key cannot be updated: it gives way.
            if (before == null || attempt("removal") { manager.removeWatchFace(before.slotId) } == null) return null
            put(null) ?: return null
        }
        if (context.checkSelfPermission(SET_ACTIVE) == PackageManager.PERMISSION_GRANTED) attempt("choice") {
            if (!manager.isWatchFaceActive(PACKAGE)) manager.setWatchFaceAsActive(manager.listWatchFaces().installedWatchFaceDetails.first { it.packageName == PACKAGE }.slotId)
        }
        return state()
    }

    /** After an update of the app, the face follows, without touching the wearer's choice. */
    suspend fun refresh() {
        if (!supported()) return
        attempt("list") { manager.listWatchFaces().installedWatchFaceDetails }?.firstOrNull { it.packageName == PACKAGE }?.let { put(it) }
    }

    private suspend fun put(before: WatchFacePushManager.WatchFaceDetails?): Any? = attempt("install") {
            withContext(Dispatchers.IO) {
                val file = File(context.cacheDir, "watchface.apk")
                context.assets.open("watchface.apk").use { from -> file.outputStream().use(from::copyTo) }
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { apk ->
                    val token = context.getString(R.string.watch_face_token)
                    if (before == null) manager.addWatchFace(apk, token) else manager.updateWatchFace(before.slotId, apk, token)
                }
                file.delete()
            }
    }

    private fun supported() = try {
        // The first only looks at the version of Android: that part of Wear OS may still be missing.
        WatchFacePushManagerFactory.isSupported() && manager === manager
    } catch (e: LinkageError) {
        LinkLog.add("watch face: ${e.javaClass.simpleName}")
        false
    }

    private suspend fun <T : Any> attempt(what: String, action: suspend () -> T): T? = try {
        action()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) { // each call has its own kind
        LinkLog.add("watch face: no $what, ${e.javaClass.simpleName} ${code(e)}")
        null
    }

    private fun code(error: Exception) = when (error) {
        is WatchFacePushManager.AddWatchFaceException -> error.errorCode
        is WatchFacePushManager.UpdateWatchFaceException -> error.errorCode
        is WatchFacePushManager.SetWatchFaceAsActiveException -> error.errorCode
        else -> ""
    }

    companion object {
        const val SET_ACTIVE = "com.google.wear.permission.SET_PUSHED_WATCH_FACE_AS_ACTIVE"
        private const val PACKAGE = "com.pradotec.wearsync.watchfacepush.essential"
    }
}
