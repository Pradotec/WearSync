package com.pradotec.wearsync

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import androidx.wear.watchfacepush.WatchFacePushManager
import androidx.wear.watchfacepush.WatchFacePushManagerFactory
import com.pradotec.wearsync.bluetooth.LinkLog
import com.pradotec.wearsync.protocol.FaceStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * WearSync's own watch faces. Wear OS 6 lets an app have one on the watch at a time, and put another in its place, which then
 * stays the face in use. They are in the app: nothing is downloaded. No app may change to the face of another app.
 */
class WatchFace(context: Context) {
    private val context = context.applicationContext
    private val manager by lazy { WatchFacePushManagerFactory.createWatchFacePushManager(context) }

    /** Null when the watch did not answer. */
    suspend fun status(): FaceStatus? {
        if (!supported()) return FaceStatus(FaceStatus.State.UNSUPPORTED, "")
        return attempt("state") {
            val design = installed()?.let(::design)
            when {
                design == null -> FaceStatus(FaceStatus.State.ABSENT, "")
                manager.isWatchFaceActive(packageName(design)) -> FaceStatus(FaceStatus.State.ACTIVE, design.id)
                else -> FaceStatus(FaceStatus.State.INSTALLED, design.id)
            }
        }
    }

    /** Puts [design] in place of the one before, and on the watch if the wearer allowed that, which Wear OS accepts once only. Null when it was refused. */
    suspend fun install(design: FaceDesign): FaceStatus? = installing.withLock {
        if (!supported()) return status()
        val list = attempt("list") { manager.listWatchFaces().installedWatchFaceDetails } ?: return null
        val before = list.firstOrNull()
        val wasActive = before != null && attempt("state") { manager.isWatchFaceActive(before.packageName) } == true
        put(design, before) ?: run {
            // One that was signed with another key cannot be updated: it gives way.
            if (before == null || attempt("removal") { manager.removeWatchFace(before.slotId) } == null) return null
            put(design, null) ?: return null
        }
        if (context.checkSelfPermission(SET_ACTIVE) == PackageManager.PERMISSION_GRANTED && !wasActive) attempt("choice") {
            if (!manager.isWatchFaceActive(packageName(design))) installed()?.let { manager.setWatchFaceAsActive(it.slotId) }
        }
        // The new one takes the place of the one in use, but Wear OS needs a moment to say so.
        repeat(if (wasActive) 10 else 0) {
            if (attempt("state") { manager.isWatchFaceActive(packageName(design)) } == true) return status()
            delay(300)
        }
        return status()
    }

    /** After an update of the app, the face follows, without touching the wearer's choice. */
    suspend fun refresh() {
        if (!supported()) return
        installing.withLock {
            val before = attempt("list") { manager.listWatchFaces().installedWatchFaceDetails }?.firstOrNull { design(it) != null } ?: return
            put(design(before) ?: return, before)
        }
    }

    private suspend fun installed() = manager.listWatchFaces().installedWatchFaceDetails.firstOrNull { design(it) != null }

    private fun packageName(design: FaceDesign) = "$PREFIX${design.id}"

    private fun design(face: WatchFacePushManager.WatchFaceDetails) = FaceDesign.entries.firstOrNull { packageName(it) == face.packageName }

    private suspend fun put(design: FaceDesign, before: WatchFacePushManager.WatchFaceDetails?): Any? = attempt("install") {
            withContext(Dispatchers.IO) {
                val file = File(context.cacheDir, "watchface.apk")
                context.assets.open("faces/${design.id}.apk").use { from -> file.outputStream().use(from::copyTo) }
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { apk ->
                    val token = context.getString(design.token)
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
        is WatchFacePushManager.ListWatchFacesException -> error.errorCode
        is WatchFacePushManager.AddWatchFaceException -> error.errorCode
        is WatchFacePushManager.UpdateWatchFaceException -> error.errorCode
        is WatchFacePushManager.SetWatchFaceAsActiveException -> error.errorCode
        else -> ""
    }

    companion object {
        /**
         * Wear OS connects an app to its services once, for whoever asks first. From a screen, as one of the libraries does, that
         * connection ends with it, and no face could be changed any more: so the app itself asks, before any screen.
         */
        fun prepare(app: Application) {
            try {
                if (WatchFacePushManagerFactory.isSupported()) WatchFacePushManagerFactory.createWatchFacePushManager(app)
            } catch (e: LinkageError) {
                LinkLog.add("watch face: ${e.javaClass.simpleName}")
            } catch (e: RuntimeException) {
                LinkLog.add("watch face: ${e.javaClass.simpleName}")
            }
        }

        const val SET_ACTIVE = "com.google.wear.permission.SET_PUSHED_WATCH_FACE_AS_ACTIVE"
        private const val PREFIX = "com.pradotec.wearsync.watchfacepush."

        /** The watch and the iPhone may both ask. */
        private val installing = Mutex()
    }
}
