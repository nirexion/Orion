package com.example.data.local.crypto

import android.content.Context
import android.util.Log
import androidx.sqlite.db.SupportSQLiteOpenHelper
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manages the SQLCipher database encryption key and safe one-time migration
 * of any existing plaintext Room SQLite database into AES-256 SQLCipher format.
 *
 * The 256-bit database passphrase is generated randomly with SecureRandom and
 * stored exclusively as an Android Keystore AES-256-GCM envelope bound with AAD.
 */
object OrionSqlCipherSupport {

    private const val TAG = "OrionSqlCipher"
    private const val VAULT_PREFS_NAME = "orion_encrypted_vault_prefs"
    private const val DB_PASSPHRASE_KEY = "enc_sqlcipher_passphrase_v1"
    private const val DB_PASSPHRASE_AAD = "orion.db.passphrase.v1"
    private const val PASSPHRASE_BYTE_LENGTH = 32

    private val SQLITE_PLAINTEXT_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    private val nativeLoaded = AtomicBoolean(false)

    @Synchronized
    fun ensureNativeLibraryLoaded() {
        if (nativeLoaded.get()) return
        System.loadLibrary("sqlcipher")
        nativeLoaded.set(true)
    }

    /**
     * Retrieves the existing 32-byte random SQLCipher passphrase or generates
     * and seals a new one under the Android Keystore master key.
     *
     * Throws [IllegalStateException] if Android Keystore is unavailable or
     * fails to encrypt/decrypt (fail closed — never uses a static passphrase).
     */
    @Synchronized
    internal fun getOrCreatePassphrase(context: Context): ByteArray {
        val prefs = context.applicationContext.getSharedPreferences(
            VAULT_PREFS_NAME,
            Context.MODE_PRIVATE
        )
        val existingEncrypted = prefs.getString(DB_PASSPHRASE_KEY, null)
        if (!existingEncrypted.isNullOrBlank()) {
            val decrypted = OrionKeystoreCrypto.decryptBytes(
                encoded = existingEncrypted,
                aad = DB_PASSPHRASE_AAD,
                allowLegacyNoAad = false
            )
            if (decrypted != null && decrypted.size == PASSPHRASE_BYTE_LENGTH) {
                return decrypted
            }
            // Android Keystore key was invalidated/reset; rotate to a fresh encrypted DB
            // (local DB stores zero login credentials or chat transcripts).
            Log.w(TAG, "Stored SQLCipher passphrase could not be unwrapped; rotating encrypted database.")
            prefs.edit().remove(DB_PASSPHRASE_KEY).commit()
            val dbFile = context.applicationContext.getDatabasePath(
                com.example.data.local.OrionDatabase.DATABASE_NAME
            )
            deleteSidecarFiles(dbFile)
            if (dbFile.exists()) dbFile.delete()
        }

        val freshPassphrase = OrionKeystoreCrypto.generateRandomBytes(PASSPHRASE_BYTE_LENGTH)
        val encrypted = OrionKeystoreCrypto.encryptBytes(freshPassphrase, DB_PASSPHRASE_AAD)
            ?: run {
                freshPassphrase.fill(0)
                throw IllegalStateException(
                    "Android Keystore failed to encrypt the new SQLCipher database passphrase."
                )
            }

        val committed = prefs.edit().putString(DB_PASSPHRASE_KEY, encrypted).commit()
        if (!committed) {
            freshPassphrase.fill(0)
            throw IllegalStateException("Failed to persist encrypted SQLCipher passphrase.")
        }
        return freshPassphrase
    }

    /**
     * Returns true when [dbFile] exists and starts with the standard unencrypted
     * SQLite 3 file header (`SQLite format 3\0`).
     */
    fun isPlaintextSqliteFile(dbFile: File): Boolean {
        if (!dbFile.exists() || dbFile.length() < SQLITE_PLAINTEXT_HEADER.size) return false
        return try {
            val header = ByteArray(SQLITE_PLAINTEXT_HEADER.size)
            val read = FileInputStream(dbFile).use { it.read(header) }
            read == SQLITE_PLAINTEXT_HEADER.size && header.contentEquals(SQLITE_PLAINTEXT_HEADER)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Returns true when [databaseName] is either not yet created (will be created
     * encrypted via SQLCipher) or already exists on disk without a plaintext SQLite header.
     */
    fun isDatabaseEncrypted(context: Context, databaseName: String): Boolean {
        val dbFile = context.applicationContext.getDatabasePath(databaseName)
        return !isPlaintextSqliteFile(dbFile)
    }

    /**
     * Creates a [SupportSQLiteOpenHelper.Factory] backed by SQLCipher and our
     * Keystore-sealed 256-bit passphrase, after migrating any pre-existing
     * plaintext Room database in place.
     */
    fun createOpenHelperFactory(context: Context, databaseName: String): SupportSQLiteOpenHelper.Factory {
        ensureNativeLibraryLoaded()
        val appContext = context.applicationContext
        val passphrase = getOrCreatePassphrase(appContext)
        val dbFile = appContext.getDatabasePath(databaseName)

        // Remove any leftover staging artifacts from a previously interrupted migration
        cleanupStaleMigrationArtifacts(dbFile)

        if (isPlaintextSqliteFile(dbFile)) {
            migratePlaintextDatabaseToSqlCipher(dbFile, passphrase.copyOf())
        }

        // clearPassphrase = true zeroes the byte array inside SQLCipher once opened
        return SupportOpenHelperFactory(passphrase, null, true)
    }

    private fun cleanupStaleMigrationArtifacts(dbFile: File) {
        val parent = dbFile.parentFile ?: return
        listOf("${dbFile.name}.encrypting.tmp", "${dbFile.name}.plaintext.bak").forEach { name ->
            val artifact = File(parent, name)
            if (artifact.exists()) artifact.delete()
        }
    }

    /**
     * Converts an existing unencrypted SQLite file at [dbFile] into an encrypted
     * SQLCipher database using `sqlcipher_export`, verifies the encrypted copy
     * can be opened, and atomically swaps it into place.
     */
    private fun migratePlaintextDatabaseToSqlCipher(dbFile: File, passphrase: ByteArray) {
        val tempFile = File(dbFile.parentFile, "${dbFile.name}.encrypting.tmp")
        if (tempFile.exists()) {
            tempFile.delete()
        }

        val hexKey = passphrase.toLowerHex()
        var plaintextDb: SQLiteDatabase? = null
        var verifyDb: SQLiteDatabase? = null
        var verifyPassphrase: ByteArray? = null
        try {
            plaintextDb = SQLiteDatabase.openDatabase(
                dbFile.absolutePath,
                ByteArray(0),
                null,
                SQLiteDatabase.OPEN_READWRITE,
                null
            )
            // Keep existing schema version intact for Room migrations
            val version = plaintextDb.version
            val escapedTempPath = tempFile.absolutePath.replace("'", "''")
            plaintextDb.rawExecSQL(
                "ATTACH DATABASE '$escapedTempPath' AS encrypted KEY \"x'$hexKey'\";"
            )
            plaintextDb.rawExecSQL("SELECT sqlcipher_export('encrypted');")
            plaintextDb.rawExecSQL("PRAGMA encrypted.user_version = $version;")
            plaintextDb.rawExecSQL("DETACH DATABASE encrypted;")
            plaintextDb.close()
            plaintextDb = null

            // Verify the exported database opens cleanly with the SQLCipher passphrase
            val verificationBytes = passphrase.copyOf()
            verifyPassphrase = verificationBytes
            verifyDb = SQLiteDatabase.openDatabase(
                tempFile.absolutePath,
                verificationBytes,
                null,
                SQLiteDatabase.OPEN_READONLY,
                null
            )
            verifyDb.rawQuery("SELECT count(*) FROM sqlite_master;", null).use { cursor ->
                if (!cursor.moveToFirst()) {
                    throw IllegalStateException("Encrypted database verification returned no rows.")
                }
            }
            verifyDb.close()
            verifyDb = null

            // Clean up plaintext sidecar files before swapping
            deleteSidecarFiles(dbFile)
            val backupFile = File(dbFile.parentFile, "${dbFile.name}.plaintext.bak")
            if (backupFile.exists()) backupFile.delete()

            if (!dbFile.renameTo(backupFile)) {
                throw IllegalStateException("Failed to stage plaintext database for replacement.")
            }
            if (!tempFile.renameTo(dbFile)) {
                backupFile.renameTo(dbFile)
                throw IllegalStateException("Failed to move encrypted database into place.")
            }
            backupFile.delete()
            Log.i(TAG, "Migrated local Room database to SQLCipher encryption.")
        } catch (err: Exception) {
            if (tempFile.exists()) tempFile.delete()
            throw IllegalStateException("Plaintext-to-SQLCipher database migration failed.", err)
        } finally {
            try {
                plaintextDb?.close()
            } catch (_: Exception) {
            }
            try {
                verifyDb?.close()
            } catch (_: Exception) {
            }
            verifyPassphrase?.fill(0)
            passphrase.fill(0)
        }
    }

    private fun deleteSidecarFiles(dbFile: File) {
        listOf("-wal", "-shm", "-journal").forEach { suffix ->
            val sidecar = File(dbFile.absolutePath + suffix)
            if (sidecar.exists()) sidecar.delete()
        }
    }

    private fun ByteArray.toLowerHex(): String {
        val hexChars = "0123456789abcdef"
        val out = CharArray(size * 2)
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            out[i * 2] = hexChars[v ushr 4]
            out[i * 2 + 1] = hexChars[v and 0x0F]
        }
        return String(out)
    }
}
