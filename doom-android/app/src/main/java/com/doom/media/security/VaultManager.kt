package com.doom.media.security

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.util.Base64
import com.doom.media.data.storage.MediaDiscoveryRepository
import com.doom.media.model.MediaRecord
import com.doom.media.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class VaultItemMetadata(
    val id: String,
    val originalName: String,
    val mimeType: String,
    val mediaType: MediaType,
    val originalUri: String,
    val originalFilePath: String?,
    val sizeBytes: Long,
    val addedAtMs: Long,
    val storedFileName: String
) {
    fun toMediaRecord(safeDir: File): MediaRecord {
        val storedFile = File(safeDir, storedFileName)
        return MediaRecord(
            id = id,
            name = originalName,
            mimeType = mimeType,
            mediaType = mediaType,
            contentUri = Uri.fromFile(storedFile).toString(),
            filePath = storedFile.absolutePath,
            folderId = "vault_safe",
            folderName = "Private Safe",
            parentGroup = "Vault",
            isSystemFolder = false,
            relativePath = "Private Safe/$originalName",
            sizeBytes = storedFile.takeIf { it.exists() }?.length() ?: sizeBytes,
            dateAdded = addedAtMs,
            dateModified = addedAtMs,
            isVaulted = true,
            sourceKind = "vault"
        )
    }
}

/**
 * Instant Private Safe Storage:
 * - Protects access behind a 6-digit PBKDF2-HMAC-SHA256 PIN (with 5-attempt rate limit).
 * - Moves files instantaneously into app-private noBackupFilesDir/doom_safe (excluded from MediaStore,
 *   Android gallery apps, and cloud backups) with zero encryption lag on multi-GB files.
 * - Includes .nomedia marker inside doom_safe so media scanners never index protected files.
 */
class VaultManager(private val context: Context) {

    companion object {
        private const val PREFS_NAME = "doom_vault_prefs"
        private const val KEY_PIN_HASH = "pin_hash"
        private const val KEY_PIN_SALT = "pin_salt"
        private const val KEY_FAILED_ATTEMPTS = "failed_attempts"
        private const val KEY_LOCKOUT_UNTIL_MS = "lockout_until_ms"
        private const val MAX_ATTEMPTS_BEFORE_LOCKOUT = 5
        private const val LOCKOUT_DURATION_MS = 30_000L
        private const val STREAM_BUF = 256 * 1024
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val safeDir = File(context.noBackupFilesDir, "doom_safe").apply {
        mkdirs()
        val nomedia = File(this, ".nomedia")
        if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
    }
    private val indexFile = File(safeDir, "safe_index.json")

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    private val _vaultItems = MutableStateFlow<List<VaultItemMetadata>>(emptyList())
    val vaultItems: StateFlow<List<VaultItemMetadata>> = _vaultItems.asStateFlow()

    fun isPinConfigured(): Boolean = prefs.getString(KEY_PIN_HASH, null) != null

    fun setSixDigitPin(pin: String): Boolean {
        if (pin.length != 6 || !pin.all { it.isDigit() }) return false
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = derivePinHash(pin, salt)
        prefs.edit()
            .putString(KEY_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_PIN_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL_MS, 0L)
            .apply()
        _vaultItems.value = loadIndex()
        _isUnlocked.value = true
        return true
    }

    sealed class UnlockResult {
        data object Success : UnlockResult()
        data object InvalidPin : UnlockResult()
        data class LockedOut(val remainingSeconds: Int) : UnlockResult()
    }

    suspend fun verifyAndUnlock(pin: String): UnlockResult = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val lockoutUntil = prefs.getLong(KEY_LOCKOUT_UNTIL_MS, 0L)
        if (lockoutUntil > now) {
            val sec = ((lockoutUntil - now + 999L) / 1000L).toInt().coerceAtLeast(1)
            return@withContext UnlockResult.LockedOut(sec)
        }

        val saltB64 = prefs.getString(KEY_PIN_SALT, null) ?: return@withContext UnlockResult.InvalidPin
        val hashB64 = prefs.getString(KEY_PIN_HASH, null) ?: return@withContext UnlockResult.InvalidPin
        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        val expectedHash = Base64.decode(hashB64, Base64.NO_WRAP)
        val candidate = derivePinHash(pin, salt)

        if (constantTimeEquals(expectedHash, candidate)) {
            prefs.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_UNTIL_MS, 0L)
                .apply()
            _vaultItems.value = loadIndex()
            _isUnlocked.value = true
            UnlockResult.Success
        } else {
            val fails = prefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
            val newLockout = if (fails >= MAX_ATTEMPTS_BEFORE_LOCKOUT) now + LOCKOUT_DURATION_MS else 0L
            prefs.edit()
                .putInt(KEY_FAILED_ATTEMPTS, fails)
                .putLong(KEY_LOCKOUT_UNTIL_MS, newLockout)
                .apply()
            if (newLockout > 0L) {
                UnlockResult.LockedOut((LOCKOUT_DURATION_MS / 1000L).toInt())
            } else {
                UnlockResult.InvalidPin
            }
        }
    }

    fun lockVault() {
        _isUnlocked.value = false
        _vaultItems.value = emptyList()
    }

    suspend fun moveToSafe(
        items: List<MediaRecord>,
        isMoveOperation: Boolean,
        deleteOriginalAfterMove: suspend (uriStr: String, filePath: String?) -> Boolean
    ): Pair<Int, List<String>> = withContext(Dispatchers.IO) {
        val current = loadIndex().toMutableList()
        var storedCount = 0
        val errors = mutableListOf<String>()

        items.forEachIndexed { idx, item ->
            try {
                val id = "s_${System.currentTimeMillis()}_$idx"
                val ext = item.name.substringAfterLast('.', "").takeIf { it.isNotBlank() }?.let { ".$it" } ?: ""
                val storedName = "$id$ext"
                val outFile = File(safeDir, storedName)
                val path = item.filePath

                var movedAtomically = false
                if (isMoveOperation && !path.isNullOrBlank()) {
                    val srcFile = File(path)
                    if (srcFile.exists() && srcFile.renameTo(outFile)) {
                        movedAtomically = true
                        MediaScannerConnection.scanFile(context, arrayOf(srcFile.absolutePath), null, null)
                    }
                }

                if (!movedAtomically) {
                    val input = if (!path.isNullOrBlank() && File(path).exists()) {
                        FileInputStream(File(path))
                    } else {
                        context.contentResolver.openInputStream(Uri.parse(item.contentUri))
                    }
                    if (input == null) {
                        errors.add("${item.name}: Unable to open file")
                        return@forEachIndexed
                    }
                    input.use { src ->
                        FileOutputStream(outFile).use { fos ->
                            val buf = ByteArray(STREAM_BUF)
                            while (true) {
                                val r = src.read(buf)
                                if (r <= 0) break
                                fos.write(buf, 0, r)
                            }
                            fos.flush()
                        }
                    }
                    if (isMoveOperation) {
                        deleteOriginalAfterMove(item.contentUri, path)
                    }
                }

                val size = outFile.length()
                if (size <= 0L) {
                    outFile.delete()
                    errors.add("${item.name}: Copied empty file")
                    return@forEachIndexed
                }

                val mType = MediaDiscoveryRepository.detectAnyMediaType(item.name, item.mimeType) ?: item.mediaType
                current.add(
                    VaultItemMetadata(
                        id = id,
                        originalName = item.name,
                        mimeType = item.mimeType,
                        mediaType = mType,
                        originalUri = item.contentUri,
                        originalFilePath = path,
                        sizeBytes = size,
                        addedAtMs = System.currentTimeMillis(),
                        storedFileName = storedName
                    )
                )
                storedCount++
            } catch (e: Exception) {
                errors.add("${item.name}: ${e.message ?: "Error"}")
            }
        }

        saveIndex(current)
        if (_isUnlocked.value) {
            _vaultItems.value = current
        }
        Pair(storedCount, errors)
    }

    suspend fun removeFromSafe(
        ids: Set<String>,
        restoreOutDir: File?,
        deletePermanent: Boolean = false
    ): Pair<Int, List<String>> = withContext(Dispatchers.IO) {
        if (!_isUnlocked.value) return@withContext Pair(0, listOf("Safe is locked"))
        val current = loadIndex().toMutableList()
        var count = 0
        val errors = mutableListOf<String>()

        val targets = current.filter { ids.contains(it.id) }
        for (entry in targets) {
            try {
                val storedFile = File(safeDir, entry.storedFileName)
                if (!deletePermanent && restoreOutDir != null && storedFile.exists()) {
                    restoreOutDir.mkdirs()
                    val dest = uniqueFile(restoreOutDir, entry.originalName)
                    if (!storedFile.renameTo(dest)) {
                        FileInputStream(storedFile).use { input ->
                            FileOutputStream(dest).use { out ->
                                val buf = ByteArray(STREAM_BUF)
                                while (true) {
                                    val r = input.read(buf)
                                    if (r <= 0) break
                                    out.write(buf, 0, r)
                                }
                            }
                        }
                        storedFile.delete()
                    }
                    MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(entry.mimeType), null)
                } else {
                    storedFile.delete()
                }
                current.removeAll { it.id == entry.id }
                count++
            } catch (e: Exception) {
                errors.add("${entry.originalName}: ${e.message ?: "Error"}")
            }
        }
        saveIndex(current)
        _vaultItems.value = current
        Pair(count, errors)
    }

    private fun loadIndex(): List<VaultItemMetadata> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(indexFile.readText(Charsets.UTF_8))
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val name = o.getString("originalName")
                val mime = o.optString("mimeType", "*/*")
                val typeStr = o.optString("mediaType", "")
                val mType = runCatching { MediaType.valueOf(typeStr) }.getOrNull()
                    ?: MediaDiscoveryRepository.detectAnyMediaType(name, mime)
                    ?: MediaType.DOCUMENT
                VaultItemMetadata(
                    id = o.getString("id"),
                    originalName = name,
                    mimeType = mime,
                    mediaType = mType,
                    originalUri = o.optString("originalUri", ""),
                    originalFilePath = o.optString("originalFilePath").takeIf { it.isNotBlank() },
                    sizeBytes = o.optLong("sizeBytes", 0L),
                    addedAtMs = o.optLong("addedAtMs", 0L),
                    storedFileName = o.getString("storedFileName")
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveIndex(list: List<VaultItemMetadata>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(JSONObject().apply {
                put("id", item.id)
                put("originalName", item.originalName)
                put("mimeType", item.mimeType)
                put("mediaType", item.mediaType.name)
                put("originalUri", item.originalUri)
                put("originalFilePath", item.originalFilePath ?: "")
                put("sizeBytes", item.sizeBytes)
                put("addedAtMs", item.addedAtMs)
                put("storedFileName", item.storedFileName)
            })
        }
        indexFile.writeText(arr.toString(), Charsets.UTF_8)
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (candidate.exists()) {
            candidate = File(dir, "${stem}_$i$ext")
            i++
        }
        return candidate
    }

    private fun derivePinHash(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 100_000, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
        return diff == 0
    }
}
