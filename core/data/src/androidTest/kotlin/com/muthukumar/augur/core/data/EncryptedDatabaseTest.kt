package com.muthukumar.augur.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SQLiteDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Spec: "the encrypted database can't be opened without the key". Instrumented, not Robolectric:
 * SQLCipher's native library exists only for Android ABIs (approved deviation, M1).
 */
@RunWith(AndroidJUnit4::class)
class EncryptedDatabaseTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "augur-enc-test.db"
    private val file: File get() = context.getDatabasePath(name)

    private val marker: File get() = File(context.noBackupFilesDir, "$name.rawkey")

    @Before fun setUp() {
        System.loadLibrary("sqlcipher")
        context.deleteDatabase(name)
        marker.delete()
        val db = EncryptedDatabase.open(context, DatabaseKey(context).passphrase(), name)
        runBlocking { db.logDao().insertEvent(UsageEvent(0, 1L, "com.example.secret", null, UsageEventType.ACTIVITY_RESUMED, 1)) }
        db.close()
    }

    @After fun tearDown() {
        context.deleteDatabase(name)
        marker.delete()
    }

    // ---- M4: raw key (no PBKDF2)

    @Test fun aNewDatabaseUsesTheRawKeyNotThePassphrase() {
        val secret = DatabaseKey(context).passphrase()
        assertTrue(marker.exists())
        openWith(EncryptedDatabase.rawKey(secret)) // opens
        assertRejected(secret) // the old passphrase form no longer does
    }

    @Test fun aPassphraseDatabaseIsReEncryptedWithItsDataIntact() {
        // A pre-M4 database: the same secret used as a passphrase, in WAL mode, with a row.
        context.deleteDatabase(name)
        marker.delete()
        val secret = DatabaseKey(context).passphrase()
        SQLiteDatabase.openOrCreateDatabase(file.path, secret, null, null, null).use { db ->
            db.rawQuery("PRAGMA journal_mode = WAL", null).use { it.moveToFirst() }
            db.execSQL("CREATE TABLE old(v TEXT)")
            db.execSQL("INSERT INTO old VALUES ('kept')")
        }

        val room = EncryptedDatabase.open(context, secret, name)
        room.openHelper.writableDatabase.query("SELECT v FROM old").use {
            assertTrue(it.moveToFirst())
            assertEquals("kept", it.getString(0))
        }
        room.close()

        assertTrue(marker.exists())
        openWith(EncryptedDatabase.rawKey(secret))
        assertRejected(secret)
        // Reopening doesn't rekey again and still works.
        EncryptedDatabase.open(context, secret, name).also { it.openHelper.writableDatabase }.close()
    }

    private fun openWith(key: ByteArray) {
        SQLiteDatabase.openDatabase(file.path, key, null, SQLiteDatabase.OPEN_READONLY, null, null)
            .use { it.rawQuery("SELECT count(*) FROM sqlite_master", null).use { c -> assertTrue(c.moveToFirst()) } }
    }

    @Test fun fileIsNotPlainSqlite() {
        val header = file.readBytes().copyOfRange(0, 16)
        assertFalse(String(header, Charsets.US_ASCII).startsWith("SQLite format 3"))
        assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains("com.example.secret"))
    }

    @Test fun cannotOpenWithoutTheKey() {
        assertRejected(ByteArray(0))
    }

    @Test fun cannotOpenWithAWrongKey() {
        assertRejected(ByteArray(32) { 7 })
    }

    @Test fun opensWithTheKey() {
        val db = EncryptedDatabase.open(context, DatabaseKey(context).passphrase(), name)
        assertEquals(1, runBlocking { db.logDao().eventCount() })
        db.close()
    }

    @Test fun platformSqliteCannotReadIt() {
        try {
            android.database.sqlite.SQLiteDatabase.openDatabase(file.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
                .use { it.rawQuery("SELECT count(*) FROM sqlite_master", null).use { c -> c.moveToFirst() } }
            fail("platform SQLite opened the encrypted file")
        } catch (e: android.database.sqlite.SQLiteException) {
            assertTrue(true)
        }
    }

    private fun assertRejected(key: ByteArray) {
        try {
            SQLiteDatabase.openDatabase(file.path, key, null, SQLiteDatabase.OPEN_READONLY, null, null)
                .use { it.rawQuery("SELECT count(*) FROM sqlite_master", null).use { c -> c.moveToFirst() } }
            fail("opened without the right key")
        } catch (e: Exception) {
            assertTrue(e.message.orEmpty(), e.message.orEmpty().contains("file is not a database", ignoreCase = true))
        }
    }
}
