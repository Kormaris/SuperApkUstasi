package com.piwi.apkcopy

import java.nio.ByteBuffer
import java.nio.ByteOrder

object BinaryXml {

    private const val CHUNK_AXML = 0x0003
    private const val CHUNK_STRINGPOOL = 0x0001

    class XmlModel(
        private val raw: ByteArray,
        private val poolOffset: Int,
        private val poolSize: Int,
        private val stringCount: Int,
        private val styleCount: Int,
        private val flags: Int,
        val strings: MutableList<String>,
        private val stylesData: ByteArray,
        private val isUtf8: Boolean
    ) {
        fun replaceString(index: Int, newValue: String) {
            if (index in strings.indices) {
                strings[index] = newValue
            }
        }

        fun replaceAll(oldStr: String, newStr: String): Int {
            var count = 0
            for (i in strings.indices) {
                if (strings[i] == oldStr) {
                    strings[i] = newStr
                    count++
                }
            }
            return count
        }

        fun toByteArray(): ByteArray {
            val encodedStrings = mutableListOf<ByteArray>()
            val stringOffsets = IntArray(strings.size)
            var currentOffset = 0

            for (i in strings.indices) {
                stringOffsets[i] = currentOffset
                val encoded = if (isUtf8) encodeUtf8String(strings[i]) else encodeUtf16String(strings[i])
                encodedStrings.add(encoded)
                currentOffset += encoded.size
            }

            // 4 byte hizalama (padding)
            val stringsDataPad = (4 - (currentOffset % 4)) % 4
            val stringsDataSize = currentOffset + stringsDataPad

            val headerSize = 28
            val offsetsSize = (stringCount + styleCount) * 4
            val stringsStart = headerSize + offsetsSize
            val stylesStart = if (styleCount > 0) stringsStart + stringsDataSize else 0
            val newPoolSize = stringsStart + stringsDataSize + stylesData.size

            val poolBuf = ByteBuffer.allocate(newPoolSize).order(ByteOrder.LITTLE_ENDIAN)
            poolBuf.putShort(CHUNK_STRINGPOOL.toShort())
            poolBuf.putShort(headerSize.toShort())
            poolBuf.putInt(newPoolSize)
            poolBuf.putInt(stringCount)
            poolBuf.putInt(styleCount)
            poolBuf.putInt(flags)
            poolBuf.putInt(stringsStart)
            poolBuf.putInt(stylesStart)

            for (off in stringOffsets) {
                poolBuf.putInt(off)
            }
            // style offsets (0 ise yazılmaz)
            if (styleCount > 0) {
                val styleOffsetBase = poolOffset + headerSize + stringCount * 4
                val oldBuf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until styleCount) {
                    poolBuf.putInt(oldBuf.getInt(styleOffsetBase + i * 4))
                }
            }

            for (b in encodedStrings) {
                poolBuf.put(b)
            }
            for (i in 0 until stringsDataPad) {
                poolBuf.put(0.toByte())
            }
            poolBuf.put(stylesData)

            val tailOffset = poolOffset + poolSize
            val tailSize = raw.size - tailOffset
            val totalSize = poolOffset + newPoolSize + tailSize

            val out = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
            out.put(raw, 0, poolOffset)
            out.put(poolBuf.array())
            out.put(raw, tailOffset, tailSize)

            // Toplam AXML dosya boyutunu güncelle (offset 4)
            out.putInt(4, totalSize)
            return out.array()
        }

        private fun encodeUtf16String(s: String): ByteArray {
            val chars = s.toByteArray(Charsets.UTF_16LE)
            val len = s.length
            val buf = ByteBuffer.allocate(2 + chars.size + 2).order(ByteOrder.LITTLE_ENDIAN)
            buf.putShort(len.toShort())
            buf.put(chars)
            buf.putShort(0.toShort())
            return buf.array()
        }

        private fun encodeUtf8String(s: String): ByteArray {
            val bytes = s.toByteArray(Charsets.UTF_8)
            val charLen = encodeLength8(s.length)
            val byteLen = encodeLength8(bytes.size)
            val out = ByteArray(charLen.size + byteLen.size + bytes.size + 1)
            var pos = 0
            System.arraycopy(charLen, 0, out, pos, charLen.size); pos += charLen.size
            System.arraycopy(byteLen, 0, out, pos, byteLen.size); pos += byteLen.size
            System.arraycopy(bytes, 0, out, pos, bytes.size); pos += bytes.size
            out[pos] = 0
            return out
        }

        private fun encodeLength8(len: Int): ByteArray {
            return if (len <= 0x7F) {
                byteArrayOf(len.toByte())
            } else {
                byteArrayOf(((len shr 8) or 0x80).toByte(), (len and 0xFF).toByte())
            }
        }
    }

    fun parse(raw: ByteArray): XmlModel {
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val type = buf.getShort(0).toInt() and 0xFFFF
        require(type == CHUNK_AXML) { "Geçersiz Binary XML (AXML) dosyası." }

        val headerSize = buf.getShort(2).toInt() and 0xFFFF
        val poolOffset = headerSize
        val poolType = buf.getShort(poolOffset).toInt() and 0xFFFF
        require(poolType == CHUNK_STRINGPOOL) { "String Pool bulunamadı." }

        val poolSize = buf.getInt(poolOffset + 4)
        val stringCount = buf.getInt(poolOffset + 8)
        val styleCount = buf.getInt(poolOffset + 12)
        val flags = buf.getInt(poolOffset + 16)
        val stringsStart = buf.getInt(poolOffset + 20)
        val stylesStart = buf.getInt(poolOffset + 24)
        val isUtf8 = (flags and 0x100) != 0

        val stringsBase = poolOffset + stringsStart
        val strings = MutableList(stringCount) { "" }

        for (i in 0 until stringCount) {
            val relOff = buf.getInt(poolOffset + 28 + i * 4)
            var pos = stringsBase + relOff
            strings[i] = if (isUtf8) {
                // char length atla
                val c1 = raw[pos].toInt() and 0xFF
                pos += if ((c1 and 0x80) != 0) 2 else 1
                // byte length oku
                val b1 = raw[pos].toInt() and 0xFF
                val byteLen = if ((b1 and 0x80) != 0) {
                    val b2 = raw[pos + 1].toInt() and 0xFF
                    pos += 2
                    ((b1 and 0x7F) shl 8) or b2
                } else {
                    pos += 1
                    b1
                }
                String(raw, pos, byteLen, Charsets.UTF_8)
            } else {
                val charLen = buf.getShort(pos).toInt() and 0xFFFF
                pos += 2
                String(raw, pos, charLen * 2, Charsets.UTF_16LE)
            }
        }

        val stylesData = if (styleCount > 0 && stylesStart > 0) {
            val start = poolOffset + stylesStart
            val end = poolOffset + poolSize
            raw.copyOfRange(start, end)
        } else {
            ByteArray(0)
        }

        return XmlModel(
            raw = raw,
            poolOffset = poolOffset,
            poolSize = poolSize,
            stringCount = stringCount,
            styleCount = styleCount,
            flags = flags,
            strings = strings,
            stylesData = stylesData,
            isUtf8 = isUtf8
        )
    }
}
