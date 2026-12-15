package com.adong.adchat.data.backup

import com.adong.adchat.data.DocumentImport
import java.io.*
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject

/**
 * Portable text backup v1. Authenticate the complete envelope before parsing even the first
 * record. Read and write limits match. No zip paths, Android URIs or executable format handlers.
 */
internal object BackupFile {
    private val magic = "ASTERBAK\u0001".toByteArray(Charsets.US_ASCII)
    private const val SALT = 16
    private const val NONCE = 12
    private const val TAG = 16
    private const val ITERATIONS = 600_000
    private const val MAX_RECORD = 6 * 1024 * 1024
    private const val MAX_BYTES = 32 * 1024 * 1024
    private const val MAX_COMPRESSED = 12 * 1024 * 1024
    private const val MAX_RECORDS = 30_000
    private const val SIZE_ERROR = "资料超过单次备份上限，请分开选择类型"
    private val random = SecureRandom()

    private fun cipher(mode: Int, password: CharArray, header: ByteArray): Cipher {
        require(password.size in 8..128 && password.any { !it.isWhitespace() }) { "请使用 8 至 128 位密码" }
        val spec = PBEKeySpec(password, header.copyOfRange(magic.size, magic.size + SALT), ITERATIONS, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, header, magic.size + SALT, NONCE))
                updateAAD(header)
            }
        } finally {
            key.fill(0)
        }
    }

    class Records internal constructor(private val target: DataOutputStream) {
        private var bytes = 0
        private var count = 0

        fun add(kind: String, item: JSONObject) {
            val text = JSONObject().put("kind", kind).put("value", item).toString()
            require(wellNested(text)) { "单项资料嵌套过深，无法备份" }
            val raw = text.toByteArray(Charsets.UTF_8)
            require(raw.size in 1..MAX_RECORD) { "单项数据超过 6 MiB，请缩短超长的对话或资料" }
            bytes += raw.size
            require(bytes <= MAX_BYTES && ++count <= MAX_RECORDS) { SIZE_ERROR }
            target.writeInt(raw.size)
            target.write(raw)
        }
    }

    fun seal(password: CharArray, write: Records.() -> Unit): ByteArray {
        val header = magic + ByteArray(SALT + NONCE).also(random::nextBytes)
        val compressed = ByteArrayOutputStream()
        DataOutputStream(GZIPOutputStream(compressed)).use { output ->
            Records(output).write()
            output.writeInt(0)
        }
        require(compressed.size() <= MAX_COMPRESSED) { SIZE_ERROR }
        val input = compressed.toByteArray()
        return try {
            header + cipher(Cipher.ENCRYPT_MODE, password, header).doFinal(input)
        } finally {
            input.fill(0)
        }
    }

    fun open(input: InputStream, password: CharArray, read: (String, JSONObject) -> Unit) {
        val header = ByteArray(magic.size + SALT + NONCE)
        DataInputStream(input).readFully(header)
        require(header.copyOf(magic.size).contentEquals(magic)) { "请选择 Aster 加密备份文件" }
        val encrypted = DocumentImport.boundedBytes(input, MAX_COMPRESSED + TAG, "备份文件超过大小限制")
        require(encrypted.size > TAG) { "备份文件不完整" }
        val bytes = try {
            cipher(Cipher.DECRYPT_MODE, password, header).doFinal(encrypted)
        } catch (_: GeneralSecurityException) {
            throw IllegalArgumentException("密码不正确或备份已损坏")
        }
        try {
            DataInputStream(GZIPInputStream(bytes.inputStream())).use { data ->
                var total = 0
                var count = 0
                while (true) {
                    val length = data.readInt()
                    if (length == 0) break
                    require(length in 1..MAX_RECORD && total + length <= MAX_BYTES && ++count <= MAX_RECORDS) { SIZE_ERROR }
                    total += length
                    val text = ByteArray(length).also(data::readFully).decodeToString(throwOnInvalidSequence = true)
                    require(wellNested(text)) { "备份结构过深或不完整" }
                    val item = JSONObject(text)
                    read(item.getString("kind"), item.getJSONObject("value"))
                }
                require(data.read() == -1) { "备份包含多余内容" }
            }
        } finally {
            bytes.fill(0)
        }
    }

    /** Reject absurd nesting before handing a record to the Android JSON parser. */
    internal fun wellNested(text: String): Boolean {
        var depth = 0
        var quoted = false
        var escaped = false
        for (char in text) {
            when {
                escaped -> escaped = false
                char == '\\' && quoted -> escaped = true
                char == '"' -> quoted = !quoted
                !quoted && (char == '{' || char == '[') -> if (++depth > 64) return false
                !quoted && (char == '}' || char == ']') -> if (--depth < 0) return false
            }
        }
        return depth == 0 && !quoted
    }
}
