// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.medical

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keeps the health cards encrypted, with a key that never leaves the phone's secure hardware, and out
 * of backups, where they couldn't be read anyway.
 *
 * The key doesn't ask for the holder's fingerprint or PIN itself, although it could: then the card
 * couldn't show on a locked phone on arrival, and removing the screen lock would lose them all. It's the
 * app that asks, before showing them.
 */
class CardStore(private val context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "cards"))

    /** Without reading them */
    val any get() = file.baseFile.exists()

    /** null if they're there, but can't be read */
    fun load(): List<HealthCard>? = synchronized(LOCK) { read() }

    private fun read(): List<HealthCard>? {
        if (!any) return emptyList()
        return try {
            val all = file.readFully()
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, key(context), GCMParameterSpec(TAG_BITS, all, 0, IV))
            HealthCard.parse(String(cipher.doFinal(all, IV, all.size - IV)))
        } catch (e: Exception) {
            // The key is gone, or the file is damaged. Not worth telling apart: the cards can be scanned again.
            null
        }
    }

    /** Whether it could */
    fun save(cards: List<HealthCard>): Boolean = synchronized(LOCK) { write(cards) }

    private fun write(cards: List<HealthCard>): Boolean {
        if (cards.isEmpty()) {
            file.delete()
            return true
        }
        val encrypted = try {
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.ENCRYPT_MODE, key(context))
            cipher.iv + cipher.doFinal(HealthCard.format(cards).toByteArray())
        } catch (e: GeneralSecurityException) {
            return false
        } catch (e: ProviderException) {
            return false
        }
        val out = try { file.startWrite() } catch (e: IOException) { return false }
        return try {
            out.write(encrypted)
            file.finishWrite(out)
            true
        } catch (e: IOException) {
            file.failWrite(out)
            false
        }
    }

    companion object {
        /** For all the stores: reading with an [AtomicFile] while another one writes undoes the writing. */
        private val LOCK = Any()
        private const val CIPHER = "AES/GCM/NoPadding"
        private const val ALIAS = "cards"
        private const val IV = 12
        private const val TAG_BITS = 128

        /** Only changed in tests, which have no secure hardware */
        var key: (Context) -> SecretKey = ::hardwareKey

        private fun hardwareKey(context: Context): SecretKey {
            val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (keys.getKey(ALIAS, null) as? SecretKey)?.let { return it }
            fun make(strongBox: Boolean) = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256)
                    .apply { if (strongBox && Build.VERSION.SDK_INT >= 28) setIsStrongBoxBacked(true) }.build())
                generateKey()
            }
            // The secure element, where there is one; otherwise the processor's trusted environment
            if (Build.VERSION.SDK_INT >= 28 && context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)) try {
                return make(strongBox = true)
            } catch (e: ProviderException) {
                // Busy, or without room for this kind of key
            }
            return make(strongBox = false)
        }
    }
}
