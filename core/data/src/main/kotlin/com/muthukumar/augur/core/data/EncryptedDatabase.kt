package com.muthukumar.augur.core.data

import android.content.Context
import android.util.Log
import androidx.room.Room
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File

/**
 * Opens `augur.db` through SQLCipher with a raw 256-bit key: the 32 random bytes from
 * [DatabaseKey], given as `x'<64 hex>'`. A raw key skips SQLCipher's PBKDF2 key derivation, which
 * cost ≈200 ms of CPU on every process start (M4 cold-start trace); the key is already random,
 * so derivation added nothing.
 *
 * Databases created before M4 were keyed with the same bytes as a passphrase. The first open
 * re-encrypts them in place (`PRAGMA rekey`), checks the raw key opens the result, and only then
 * records the switch in a marker file. If any step fails, the database stays on the passphrase.
 */
object EncryptedDatabase {
    init { System.loadLibrary("sqlcipher") }

    private const val TAG = "AugurDb"

    fun open(context: Context, secret: ByteArray, name: String = AugurDatabase.NAME): AugurDatabase {
        val key = if (useRawKey(context, secret, name)) rawKey(secret) else secret
        return Room.databaseBuilder(context, AugurDatabase::class.java, name)
            .openHelperFactory(SupportOpenHelperFactory(key))
            .build()
    }

    /** `x'<hex>'`: SQLCipher's raw-key form. */
    fun rawKey(secret: ByteArray): ByteArray =
        ("x'" + secret.joinToString("") { "%02X".format(it) } + "'").toByteArray(Charsets.US_ASCII)

    private fun marker(context: Context, name: String) = File(context.noBackupFilesDir, "$name.rawkey")

    /** True when the database is (now) keyed with the raw key. */
    private fun useRawKey(context: Context, secret: ByteArray, name: String): Boolean {
        val marker = marker(context, name)
        if (marker.exists()) return true
        val file = context.getDatabasePath(name)
        if (!file.exists()) return marker.createNewFile() || marker.exists() // a new database starts raw
        return runCatching { rekeyToRaw(file, secret) }
            .onFailure { Log.w(TAG, "rekey to raw key failed; staying on the passphrase", it) }
            .map { marker.createNewFile() || marker.exists() }
            .getOrDefault(false)
    }

    private fun rekeyToRaw(file: File, secret: ByteArray) {
        val raw = rawKey(secret)
        SQLiteDatabase.openDatabase(file.path, secret, null, SQLiteDatabase.OPEN_READWRITE, null, null).use { db ->
            // Rekey rewrites every page; leave WAL first so nothing is left in the -wal file (Room turns WAL back on).
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            db.rawQuery("PRAGMA journal_mode = DELETE", null).use { it.moveToFirst() }
            db.rawQuery("PRAGMA rekey = \"" + String(raw, Charsets.US_ASCII) + "\"", null).use { it.moveToFirst() }
        }
        // The switch counts only if the raw key really opens it.
        SQLiteDatabase.openDatabase(file.path, raw, null, SQLiteDatabase.OPEN_READONLY, null, null).use { db ->
            db.rawQuery("SELECT count(*) FROM sqlite_master", null).use { check(it.moveToFirst()) }
        }
        Log.i(TAG, "re-encrypted ${file.name} with the raw key")
    }
}
