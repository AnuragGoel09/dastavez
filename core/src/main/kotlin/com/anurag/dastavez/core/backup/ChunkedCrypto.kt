package com.anurag.dastavez.core.backup

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM in chunks, so large backups never need to fit in memory.
 * Each backup has its own salt and therefore its own key, so a chunk counter is a safe nonce.
 * The "last chunk" flag is authenticated, so a cut-off file is detected.
 */
internal object ChunkedCrypto {
    const val CHUNK = 64 * 1024
    private const val TAG = 16
    private const val ITERATIONS = 310_000
    private val MAGIC = "DASTAVEZ1".toByteArray()

    fun encrypt(out: OutputStream, password: CharArray): OutputStream {
        val data = DataOutputStream(out)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        data.write(MAGIC)
        data.write(salt)
        return Encrypting(data, key(password, salt))
    }

    fun decrypt(input: InputStream, password: CharArray): InputStream {
        val data = DataInputStream(input)
        val salt = ByteArray(16)
        try {
            val magic = ByteArray(MAGIC.size).also(data::readFully)
            if (!magic.contentEquals(MAGIC)) throw IOException("This is not a Dastavez backup.")
            data.readFully(salt)
        } catch (e: EOFException) {
            throw IOException("This is not a Dastavez backup.", e)
        }
        return Decrypting(data, key(password, salt))
    }

    private fun key(password: CharArray, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
    }

    private fun cipher(mode: Int, key: SecretKey, counter: Long, last: Boolean): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(TAG * 8, ByteBuffer.allocate(12).putInt(0).putLong(counter).array()))
            updateAAD(byteArrayOf(if (last) 1 else 0))
        }

    private class Encrypting(private val out: DataOutputStream, private val key: SecretKey) : OutputStream() {
        private val buffer = ByteArray(CHUNK)
        private var used = 0
        private var counter = 0L
        private var closed = false

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            var from = off
            var left = len
            while (left > 0) {
                if (used == CHUNK) flushChunk(last = false)
                val count = minOf(left, CHUNK - used)
                b.copyInto(buffer, used, from, from + count)
                used += count; from += count; left -= count
            }
        }

        private fun flushChunk(last: Boolean) {
            val encrypted = cipher(Cipher.ENCRYPT_MODE, key, counter++, last).doFinal(buffer, 0, used)
            out.writeBoolean(last)
            out.writeInt(encrypted.size)
            out.write(encrypted)
            used = 0
        }

        override fun close() {
            if (closed) return
            closed = true
            flushChunk(last = true)
            out.close()
        }
    }

    private class Decrypting(private val input: DataInputStream, private val key: SecretKey) : InputStream() {
        private var buffer = ByteArray(0)
        private var position = 0
        private var counter = 0L
        private var finished = false

        override fun read(): Int = if (fill()) buffer[position++].toInt() and 0xFF else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (!fill()) return -1
            val count = minOf(len, buffer.size - position)
            buffer.copyInto(b, off, position, position + count)
            position += count
            return count
        }

        private fun fill(): Boolean {
            while (position == buffer.size) {
                if (finished) return false
                try {
                    val last = input.readBoolean()
                    val size = input.readInt()
                    if (size !in TAG..CHUNK + TAG) throw IOException("The backup is damaged.")
                    val encrypted = ByteArray(size).also(input::readFully)
                    buffer = cipher(Cipher.DECRYPT_MODE, key, counter, last).doFinal(encrypted)
                    position = 0
                    counter++
                    finished = last
                } catch (e: EOFException) {
                    throw IOException("The backup is incomplete.", e)
                } catch (e: GeneralSecurityException) {
                    throw IOException(if (counter == 0L) "Wrong password, or the backup is damaged." else "The backup is damaged.", e)
                }
            }
            return true
        }

        override fun close() = input.close()
    }
}
