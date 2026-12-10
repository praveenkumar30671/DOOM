package com.doom.media

import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.getcapacitor.JSArray
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@CapacitorPlugin(name = "EdithVault")
class EdithVaultPlugin : Plugin() {

    private val keyAlias = "EDITH_VAULT_KEY"

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun vaultDir(): File = File(context.noBackupFilesDir, "edith_vault").apply { mkdirs() }

    @PluginMethod
    fun isConfigured(call: PluginCall) {
        val hasFiles = (vaultDir().listFiles()?.isNotEmpty() == true)
        call.resolve(JSObject().apply { put("configured", hasFiles) })
    }

    @PluginMethod
    fun encryptAndStore(call: PluginCall) {
        val arr = call.getArray("uris") ?: return call.resolve(JSObject().apply { put("ok", false) })
        val dir = vaultDir()
        val key = getOrCreateKey()
        val outItems = JSArray()

        for (i in 0 until arr.length()) {
            val uriStr = arr.optString(i) ?: continue
            val uri = Uri.parse(uriStr)
            val fileId = "vault_${System.currentTimeMillis()}_$i"
            val encFile = File(dir, "$fileId.enc")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv

            context.contentResolver.openInputStream(uri)?.use { input ->
                encFile.outputStream().use { fos ->
                    fos.write(iv.size)
                    fos.write(iv)
                    CipherOutputStream(fos, cipher).use { cos ->
                        input.copyTo(cos)
                    }
                }
            }
            outItems.put(JSObject().apply { put("id", fileId) })
        }

        call.resolve(JSObject().apply {
            put("ok", true)
            put("vaultedItems", outItems)
        })
    }

    @PluginMethod
    fun lockVault(call: PluginCall) {
        val tempDir = File(context.cacheDir, "edith_vault_unlocked")
        if (tempDir.exists()) tempDir.deleteRecursively()
        call.resolve()
    }
}
