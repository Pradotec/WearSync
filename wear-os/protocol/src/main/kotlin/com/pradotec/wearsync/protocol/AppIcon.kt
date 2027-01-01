package com.pradotec.wearsync.protocol

/** The icon of an app of the iPhone, a small JPEG or PNG. Empty when there is none; without an [appId], the user turned icons off. */
class AppIcon(val appId: String, val image: ByteArray) {
    fun encode(): ByteArray = ByteWriter().string(appId).raw(image).toByteArray()

    companion object {
        const val MAX_BYTES = 40_000

        fun request(appId: String): ByteArray = ByteWriter().string(appId).toByteArray()

        fun decode(bytes: ByteArray) = ByteReader(bytes).run { AppIcon(string(), rest()) }.also { if (it.image.size > MAX_BYTES) throw WireException("icon too large") }
    }
}
