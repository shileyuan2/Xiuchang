package com.tvbox.app.media

import java.security.Key
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 黄果的图床（pic.adjykj.com）返回的不是图片裸字节，而是 AES-128-CBC 加密后的数据，
 * 密钥写死在站点的 static/web/js/plugins/crypto-image-protocol.js 里。
 * 直接用 Coil 拉就会解码失败 → 每个页面都白块，看起来像"接口没抓到封面"。
 *
 * 这里按同一套参数解密，转回正常 JPEG/PNG 再交给 Coil。
 */
object CryptoImage {

    // crypto-image-protocol.js: decryptKey / decryptIV
    private val KEY: ByteArray = "f5d965df75336270".toByteArray(Charsets.US_ASCII)
    private val IV: ByteArray = "97b60394abc2fbe1".toByteArray(Charsets.US_ASCII)

    private val JPEG_MAGIC = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    private val PNG_MAGIC = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)

    /** 已经是正常图片就返回 null，调用方原样透传。 */
    fun decryptIfNeeded(bytes: ByteArray): ByteArray? {
        if (bytes.size < 16) return null
        if (startsWith(bytes, JPEG_MAGIC) || startsWith(bytes, PNG_MAGIC)) return null
        if (bytes.size % 16 != 0) return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            val key: Key = SecretKeySpec(KEY, "AES")
            cipher.init(Cipher.DECRYPT_MODE, key, IvParameterSpec(IV))
            val plain = cipher.doFinal(bytes)
            if (startsWith(plain, JPEG_MAGIC) || startsWith(plain, PNG_MAGIC)) plain else null
        }.getOrNull()
    }

    private fun startsWith(data: ByteArray, prefix: ByteArray): Boolean {
        if (data.size < prefix.size) return false
        for (i in prefix.indices) if (data[i] != prefix[i]) return false
        return true
    }
}
