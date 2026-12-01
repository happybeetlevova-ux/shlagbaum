package ru.vladimir.shlagbaum

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class NumberStorageException(cause: Throwable? = null) : IllegalStateException(cause)

internal object NumberVault {
    private const val ALIAS = "barrier_numbers_v1"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    @Synchronized
    fun encrypt(field: String, number: String): String = crypto {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        cipher.updateAAD(field.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(cipher.iv + cipher.doFinal(number.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    @Synchronized
    fun decrypt(field: String, value: String): String = crypto {
        val data = Base64.decode(value, Base64.NO_WRAP)
        if (data.size < IV_BYTES + TAG_BITS / 8) throw NumberStorageException()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(TAG_BITS, data.copyOf(IV_BYTES)))
        cipher.updateAAD(field.toByteArray(Charsets.UTF_8))
        String(cipher.doFinal(data, IV_BYTES, data.size - IV_BYTES), Charsets.UTF_8)
    }

    private fun key(create: Boolean): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(ALIAS, null) as? SecretKey
        if (existing != null) return existing
        if (!create) throw NumberStorageException()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
            generateKey()
        }
    }

    private inline fun <T> crypto(action: () -> T): T = try {
        action()
    } catch (e: GeneralSecurityException) {
        throw NumberStorageException(e)
    } catch (e: IOException) {
        throw NumberStorageException(e)
    } catch (e: ProviderException) {
        throw NumberStorageException(e)
    } catch (e: IllegalArgumentException) {
        throw NumberStorageException(e)
    }
}
