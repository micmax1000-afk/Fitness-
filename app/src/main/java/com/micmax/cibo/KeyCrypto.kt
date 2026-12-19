package com.micmax.cibo

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Cifratura delle chiavi AI a riposo (1.11.0).
 *
 * Formato salvato: `enc1:<iv base64>:<testo cifrato base64>` con AES/GCM (tag 128 bit).
 * La chiave AES vive in Android Keystore e non esce mai dal telefono; nelle preferenze
 * («coach_keys», già escluse da backup Android ed esportazione) resta solo il testo cifrato.
 *
 * Compatibilità: i valori vecchi in chiaro si riconoscono perché non hanno il prefisso
 * e vengono migrati alla prima lettura, solo dopo aver verificato che il valore cifrato
 * si rilegge uguale. Se Keystore non è disponibile o qualcosa va storto, il valore in
 * chiaro resta dov'è: la chiave non si perde e l'app non si chiude.
 */
object KeyCrypto {
    const val PREFIX = "enc1:"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128
    private const val IV_BYTES = 12

    enum class Kind { EMPTY, PLAIN, ENCRYPTED }

    /** Che cosa c'è salvato: vuoto, in chiaro (vecchio formato) o già cifrato nel formato nuovo. */
    fun kind(stored: String?): Kind = when {
        stored.isNullOrBlank() -> Kind.EMPTY
        parse(stored) != null -> Kind.ENCRYPTED
        else -> Kind.PLAIN
    }

    /** Scompone il formato salvato in (iv, testo cifrato); null se non è nel formato cifrato. */
    fun parse(stored: String): Pair<ByteArray, ByteArray>? {
        if (!stored.startsWith(PREFIX)) return null
        val parts = stored.removePrefix(PREFIX).split(':')
        if (parts.size != 2) return null
        val iv = runCatching { Base64.getDecoder().decode(parts[0]) }.getOrNull() ?: return null
        val ct = runCatching { Base64.getDecoder().decode(parts[1]) }.getOrNull() ?: return null
        if (iv.size != IV_BYTES || ct.size <= TAG_BITS / 8) return null
        return iv to ct
    }

    fun format(iv: ByteArray, cipherText: ByteArray): String =
        PREFIX + Base64.getEncoder().encodeToString(iv) + ":" + Base64.getEncoder().encodeToString(cipherText)

    /** Cifra con [key]; l'IV casuale lo genera il cifrario. Null se la cifratura non riesce. */
    fun encryptWith(key: SecretKey, plain: String): String? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        format(cipher.iv, cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }.getOrNull()

    /** Decifra un valore nel formato salvato; null se il formato è sbagliato o la chiave non lo apre. */
    fun decryptWith(key: SecretKey, stored: String): String? {
        val (iv, ct) = parse(stored) ?: return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrNull()
    }

    /**
     * Decisione di migrazione per un valore salvato, senza toccare Android:
     * - vuoto o già cifrato: niente da fare;
     * - in chiaro e cifratura possibile: va cifrato (e verificato) prima di sostituirlo;
     * - in chiaro ma cifratura impossibile: resta in chiaro, la chiave non si perde.
     */
    fun shouldMigrate(stored: String?, canEncrypt: Boolean): Boolean =
        kind(stored) == Kind.PLAIN && canEncrypt
}

/**
 * La chiave AES in Android Keystore (alias fisso, generata alla prima necessità).
 * Ogni operazione è protetta: se Keystore non risponde si restituisce null e chi chiama
 * ripiega sul valore in chiaro, senza perdere la chiave dell'utente.
 */
object AiKeyStore {
    private const val ALIAS = "cibo_ai_keys_v1"

    private fun key(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey ?: run {
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            gen.init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            gen.generateKey()
        }
    }.getOrNull()

    /** Cifra [plain] per salvarlo; null se Keystore non è disponibile. */
    fun encrypt(plain: String): String? = key()?.let { KeyCrypto.encryptWith(it, plain) }

    /** Decifra un valore salvato; null se non si riesce (formato sbagliato o chiave diversa). */
    fun decrypt(stored: String): String? = key()?.let { KeyCrypto.decryptWith(it, stored) }

    /**
     * Il valore da salvare per [plain]: cifrato se possibile, altrimenti in chiaro come prima
     * (meglio una chiave in chiaro che una chiave persa). Il vuoto resta vuoto.
     */
    fun encodeForSave(plain: String): String {
        val v = plain.trim()
        if (v.isEmpty()) return ""
        val enc = encrypt(v) ?: return v
        // si salva il cifrato solo se si rilegge uguale
        return if (decrypt(enc) == v) enc else v
    }

    /**
     * Legge un valore salvato: cifrato → decifrato (null se non si apre, il valore salvato
     * non viene toccato); in chiaro → il valore stesso, segnalando con [onPlain] che va migrato.
     */
    fun decode(stored: String, onPlain: (String) -> Unit = {}): String = when (KeyCrypto.kind(stored)) {
        KeyCrypto.Kind.EMPTY -> ""
        KeyCrypto.Kind.ENCRYPTED -> decrypt(stored) ?: ""
        KeyCrypto.Kind.PLAIN -> { onPlain(stored); stored }
    }
}
