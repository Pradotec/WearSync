package com.pradotec.wearsync.health

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.pradotec.wearsync.protocol.HealthBatch
import com.pradotec.wearsync.protocol.HealthKind
import com.pradotec.wearsync.protocol.WireException

/** Encrypts what is written to disk. */
interface Vault {
    fun seal(plain: ByteArray): ByteArray
    /** Null when the key was lost. */
    fun open(sealed: ByteArray): ByteArray?
}

/**
 * Measurements waiting for the iPhone. A batch is only deleted once the iPhone confirmed that Apple Health
 * saved it, so nothing is lost while it is away.
 */
internal class HealthQueue(context: Context, private val vault: Vault) : SQLiteOpenHelper(context, "health.db", null, 1) {
    class Entry(val id: Long, val data: ByteArray)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE batch (id INTEGER PRIMARY KEY AUTOINCREMENT, kind INTEGER NOT NULL, created INTEGER NOT NULL, data BLOB NOT NULL)")
        db.execSQL("CREATE TABLE imported (id TEXT PRIMARY KEY, version INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE state (name TEXT PRIMARY KEY, value INTEGER)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** [imported] maps the Health Connect records contained in [batch] to their version, atomically. */
    fun add(batch: HealthBatch, imported: Map<String, Long> = emptyMap()) = transaction {
        insert("batch", null, ContentValues().apply {
            put("kind", batch.kind.code)
            put("created", System.currentTimeMillis())
            put("data", vault.seal(batch.encode()))
        })
        imported.forEach { (id, version) ->
            insertWithOnConflict("imported", null, ContentValues().apply { put("id", id); put("version", version) }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    /** Oldest batch of the [kinds] the iPhone accepts. */
    fun next(kinds: Set<HealthKind>): Entry? {
        while (true) {
            val entry = readableDatabase.rawQuery("SELECT id, data FROM batch WHERE kind IN (${codes(kinds)}) ORDER BY id LIMIT 1", null)
                .use { if (it.moveToFirst()) Entry(it.getLong(0), it.getBlob(1)) else null } ?: return null
            val data = vault.open(entry.data)
            if (data != null && isValid(data)) return Entry(entry.id, data)
            remove(entry.id) // unreadable for ever: it must not block the others
        }
    }

    fun remove(id: Long) {
        writableDatabase.delete("batch", "id = ?", arrayOf(id.toString()))
    }

    fun count(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM batch", null).use { it.moveToFirst(); it.getInt(0) }

    fun isImported(id: String, version: Long): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM imported WHERE id = ? AND version >= ?", arrayOf(id, version.toString())).use { it.moveToFirst() }

    fun state(name: String): Long? = readableDatabase.rawQuery("SELECT value FROM state WHERE name = ?", arrayOf(name))
        .use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }

    fun setState(name: String, value: Long?) {
        writableDatabase.insertWithOnConflict("state", null, ContentValues().apply { put("name", name); put("value", value) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun prune(olderThanMs: Long): Int = writableDatabase.delete("batch", "created < ?", arrayOf(olderThanMs.toString()))

    fun clear() = transaction { listOf("batch", "imported", "state").forEach { delete(it, null, null) } }

    private fun isValid(data: ByteArray) = try {
        HealthBatch.decode(data)
        true
    } catch (_: WireException) {
        false
    }

    private fun codes(kinds: Set<HealthKind>) = kinds.joinToString(",") { it.code.toString() }

    private fun transaction(block: SQLiteDatabase.() -> Unit) = writableDatabase.run {
        beginTransaction()
        try {
            block()
            setTransactionSuccessful()
        } finally {
            endTransaction()
        }
    }
}
