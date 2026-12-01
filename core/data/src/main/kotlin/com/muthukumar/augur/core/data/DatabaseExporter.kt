package com.muthukumar.augur.core.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * Spec (Settings → Data): "Export database (decrypted copy, via the share sheet)". Writes a plain
 * SQLite copy of `augur.db` with SQLCipher's `sqlcipher_export`, for the replay CLI and for you.
 * The copy lives in the app's cache, and the next export replaces it.
 */
class DatabaseExporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: AugurDatabase,
) {
    suspend fun export(): File = withContext(Dispatchers.IO) {
        val out = File(context.cacheDir, "export/augur.db")
        out.parentFile!!.mkdirs()
        out.delete()
        val sql = db.openHelper.writableDatabase
        val path = out.absolutePath.replace("'", "''")
        sql.execSQL("ATTACH DATABASE '$path' AS plaintext KEY ''")
        try {
            sql.query("SELECT sqlcipher_export('plaintext')").use { it.moveToFirst() }
            sql.execSQL("PRAGMA plaintext.user_version = ${sql.version}")
        } finally {
            sql.execSQL("DETACH DATABASE plaintext")
        }
        out
    }
}
