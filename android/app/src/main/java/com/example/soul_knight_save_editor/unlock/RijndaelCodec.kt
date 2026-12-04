package com.example.soul_knight_save_editor.unlock

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

enum class ShardEncoding { DES_BASE64, RIJNDAEL_JSON }

/** The legacy envelope is ASCII Base64; malformed legacy data never falls through to AES. */
internal fun hasLegacyBase64Envelope(bytes: ByteArray): Boolean = bytes.all {
    val value = it.toInt() and 0xff
    value in 65..90 || value in 97..122 || value in 48..57 ||
        value == 43 || value == 47 || value == 61 || value == 9 || value == 10 || value == 13 || value == 32
}

/** Native Abo.CryptUtil: AES-256-CBC, zero padding, StreamWriter UTF-8 BOM JSON.
 * Constants were checked against the 8.7 RGGameConst static arrays and their SHA-256 field names.
 * Aligned native samples have no padding; also accept a full block of trailing zeroes.
 * File selection and account binding remain the caller's responsibility. */
object RijndaelCodec {
    private val key = SecretKeySpec(byteArrayOf(79, -11, 100, -75, -17, -91, 126, -89, -45, 32, -89, 20, -74, -70, -83, -118, 48, 122, 66, 108, 21, -81, 14, -102, 64, 112, -98, -80, 80, -82, 60, 64), "AES")
    private val iv = IvParameterSpec(byteArrayOf(25, -118, -98, -73, -89, -8, -25, 102, -77, 127, -47, 118, -3, -118, -86, -87))
    private val bom = byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte())
    private fun crypt(mode: Int, bytes: ByteArray) = Cipher.getInstance("AES/CBC/NoPadding").run {
        init(mode, key, RijndaelCodec.iv)
        doFinal(bytes)
    }

    fun decode(bytes: ByteArray): JsonObject {
        require(bytes.size in 16..UnlockEngine.MAX_BYTES && bytes.size % 16 == 0) { "Invalid new-format shard size or encrypted block length" }
        return try {
            val plain = crypt(Cipher.DECRYPT_MODE, bytes)
            require(plain[0] == bom[0] && plain[1] == bom[1] && plain[2] == bom[2]) { "The new-format shard is missing the known UTF-8 BOM; no changes were made" }
            var end = plain.size
            while (end > 0 && plain[end - 1] == 0.toByte()) end--
            require(plain.size - end <= 16 && end > bom.size) { "Invalid zero padding in the new-format shard" }
            Json.parseToJsonElement(UnlockEngine.utf8(plain.copyOfRange(bom.size, end))).jsonObject
        } catch (error: Exception) {
            throw IllegalArgumentException("The new-format shard could not be decoded with the known format; no changes were made", error)
        }
    }

    fun encode(root: JsonObject): ByteArray {
        val json = root.toString().toByteArray(Charsets.UTF_8)
        require(json.size <= UnlockEngine.MAX_BYTES - bom.size) { "New-format shard data is too large" }
        val size = ((json.size + bom.size + 15) / 16) * 16
        require(size <= UnlockEngine.MAX_BYTES) { "New-format shard file is too large" }
        val plain = ByteArray(size)
        bom.copyInto(plain)
        json.copyInto(plain, bom.size)
        return crypt(Cipher.ENCRYPT_MODE, plain).also {
            require(decode(it) == root) { "New-format shard encoding re-verification failed" }
        }
    }
}
