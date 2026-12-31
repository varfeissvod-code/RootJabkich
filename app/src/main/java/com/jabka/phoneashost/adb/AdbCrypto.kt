package com.jabka.phoneashost.adb

import android.util.Base64
import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.interfaces.RSAPrivateCrtKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import javax.crypto.Cipher

/**
 * Реализация аутентификации ADB (RSA-2048), по тому же протоколу, что
 * использует официальный adb при первом запросе разрешения "Разрешить
 * отладку по USB" на экране целевого устройства.
 *
 * Формат публичного ключа — не стандартный X.509/PEM, а особый бинарный
 * формат Android (android_pubkey.c из AOSP): массив 32-битных слов +
 * предрасчитанные n0inv и R^2 mod N для быстрого Montgomery-умножения
 * на стороне устройства.
 */
class AdbKeyPair private constructor(
    val privateKey: PrivateKey,
    val publicKey: RSAPublicKey,
) {
    companion object {
        private const val RSA_KEY_BITS = 2048
        private const val RSA_WORDS = RSA_KEY_BITS / 32 // 64

        // 0x00 0x01 [0xFF * 218] 0x00 + ASN.1 DigestInfo-префикс для SHA-1 (15 байт).
        // Итого 236 байт; вместе с 20-байтовым токеном даёт ровно 256 байт (2048 бит).
        private val SIGNATURE_PADDING_PREFIX: ByteArray = run {
            val asn1Sha1Prefix = byteArrayOf(
                0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
                0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
            )
            val out = ByteArray(236)
            out[0] = 0x00
            out[1] = 0x01
            for (i in 2 until 220) out[i] = 0xFF.toByte()
            out[220] = 0x00
            asn1Sha1Prefix.copyInto(out, 221)
            out
        }

        /** Загружает ключ из файла или генерирует новый и сохраняет его. */
        fun loadOrGenerate(keyFile: File): AdbKeyPair {
            if (keyFile.exists()) {
                runCatching {
                    val bytes = keyFile.readBytes()
                    val kf = KeyFactory.getInstance("RSA")
                    val priv = kf.generatePrivate(PKCS8EncodedKeySpec(bytes)) as RSAPrivateCrtKey
                    val pub = kf.generatePublic(RSAPublicKeySpec(priv.modulus, priv.publicExponent)) as RSAPublicKey
                    return AdbKeyPair(priv, pub)
                }
            }
            val gen = KeyPairGenerator.getInstance("RSA")
            gen.initialize(RSA_KEY_BITS)
            val pair = gen.generateKeyPair()
            keyFile.parentFile?.mkdirs()
            keyFile.writeBytes(pair.private.encoded)
            return AdbKeyPair(pair.private, pair.public as RSAPublicKey)
        }
    }

    /** Подписывает 20-байтовый challenge-токен, присланный устройством в AUTH_TOKEN. */
    fun signToken(token: ByteArray): ByteArray {
        require(token.size == 20) { "ADB auth token должен быть 20 байт (SHA-1), получено ${token.size}" }
        val padded = SIGNATURE_PADDING_PREFIX + token // 236 + 20 = 256 байт = размер модуля
        val cipher = Cipher.getInstance("RSA/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, privateKey)
        return cipher.doFinal(padded)
    }

    /**
     * Кодирует публичный ключ в бинарный формат Android и оборачивает его в
     * payload для AUTH-сообщения: "<base64> <label>\u0000".
     */
    fun publicKeyAdbPayload(label: String = "phoneashost@android"): ByteArray {
        val encoded = encodeAndroidPubkey(publicKey)
        val b64 = Base64.encodeToString(encoded, Base64.NO_WRAP)
        return ("$b64 $label\u0000").toByteArray(Charsets.US_ASCII)
    }

    private fun encodeAndroidPubkey(pub: RSAPublicKey): ByteArray {
        val n = pub.modulus
        val e = pub.publicExponent
        val r32 = BigInteger.ONE.shiftLeft(32)

        val n0 = n.mod(r32)
        val n0inv = n0.modInverse(r32)
        val n0invNeg = r32.subtract(n0inv).mod(r32)

        val rBig = BigInteger.ONE.shiftLeft(RSA_WORDS * 32) // R = 2^2048
        val rr = rBig.modPow(BigInteger.valueOf(2), n) // R^2 mod N

        val modulusWords = bigIntToLittleEndianWords(n, RSA_WORDS)
        val rrWords = bigIntToLittleEndianWords(rr, RSA_WORDS)

        val buf = ByteBuffer.allocate(4 + 4 + modulusWords.size + rrWords.size + 4)
            .order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(RSA_WORDS)
        buf.putInt(n0invNeg.toInt())
        buf.put(modulusWords)
        buf.put(rrWords)
        buf.putInt(e.toInt())
        return buf.array()
    }

    private fun bigIntToLittleEndianWords(value: BigInteger, numWords: Int): ByteArray {
        val out = ByteArray(numWords * 4)
        var v = value
        val mask = BigInteger.valueOf(0xFFFFFFFFL)
        for (i in 0 until numWords) {
            val word = v.and(mask).toLong() and 0xFFFFFFFFL
            out[i * 4] = (word and 0xFF).toByte()
            out[i * 4 + 1] = ((word shr 8) and 0xFF).toByte()
            out[i * 4 + 2] = ((word shr 16) and 0xFF).toByte()
            out[i * 4 + 3] = ((word shr 24) and 0xFF).toByte()
            v = v.shiftRight(32)
        }
        return out
    }
}
