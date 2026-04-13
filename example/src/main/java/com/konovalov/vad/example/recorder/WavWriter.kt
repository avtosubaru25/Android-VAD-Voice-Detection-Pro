package com.konovalov.vad.example.recorder

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Simple WAV writer for PCM 16-bit mono audio.
 * Writes a placeholder header initially and patches sizes on close.
 */
class WavWriter(
    private val file: File,
    private val sampleRate: Int,
    private val channels: Int = 1,
    private val bitsPerSample: Int = 16
) {
    private var raf: RandomAccessFile? = null
    private var dataBytes: Int = 0

    @Throws(IOException::class)
    fun open() {
        // Ensure parent directory exists to avoid FileNotFoundException
        file.parentFile?.let { parent ->
            if (!parent.exists()) {
                parent.mkdirs()
            }
        }
        raf = RandomAccessFile(file, "rw")
        raf?.setLength(0)
        writeHeader(0)
        // move to data start (after 44 bytes header)
        raf?.seek(44)
        dataBytes = 0
    }

    fun write(shorts: ShortArray) {
        val local = raf ?: return
        val bytes = ByteArray(shorts.size * 2)
        var i = 0
        for (s in shorts) {
            // little-endian
            bytes[i++] = (s.toInt() and 0xFF).toByte()
            bytes[i++] = ((s.toInt() shr 8) and 0xFF).toByte()
        }
        local.write(bytes)
        dataBytes += bytes.size
    }

    @Throws(IOException::class)
    fun close() {
        val local = raf ?: return
        // Patch header sizes
        val chunkSize = 36 + dataBytes
        val subchunk2Size = dataBytes

        local.seek(4) // ChunkSize position
        writeIntLE(local, chunkSize)

        local.seek(40) // Subchunk2Size position
        writeIntLE(local, subchunk2Size)

        local.close()
        raf = null
    }

    private fun writeHeader(dataSize: Int) {
        val local = raf ?: return
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8

        // RIFF header
        local.writeBytes("RIFF")
        writeIntLE(local, 36 + dataSize) // ChunkSize
        local.writeBytes("WAVE")

        // fmt subchunk
        local.writeBytes("fmt ")
        writeIntLE(local, 16) // Subchunk1Size for PCM
        writeShortLE(local, 1) // AudioFormat = 1 (PCM)
        writeShortLE(local, channels)
        writeIntLE(local, sampleRate)
        writeIntLE(local, byteRate)
        writeShortLE(local, blockAlign)
        writeShortLE(local, bitsPerSample)

        // data subchunk
        local.writeBytes("data")
        writeIntLE(local, dataSize) // Subchunk2Size
    }

    private fun writeIntLE(raf: RandomAccessFile, value: Int) {
        raf.write(byteArrayOf(
            (value and 0xFF).toByte(),
            ((value shr 8) and 0xFF).toByte(),
            ((value shr 16) and 0xFF).toByte(),
            ((value shr 24) and 0xFF).toByte()
        ))
    }

    private fun writeShortLE(raf: RandomAccessFile, value: Int) {
        raf.write(byteArrayOf(
            (value and 0xFF).toByte(),
            ((value shr 8) and 0xFF).toByte()
        ))
    }
}
