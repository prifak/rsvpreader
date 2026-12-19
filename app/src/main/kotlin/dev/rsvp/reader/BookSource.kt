package dev.rsvp.reader

import android.util.LruCache
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer

interface ParagraphSource : Closeable {
    val paragraphCount: Int
    val totalWords: Int

    fun getParagraph(index: Int): String

    fun getWordsBefore(paragraphIndex: Int): Int

    fun getWordCountInParagraph(paragraphIndex: Int): Int

    fun findParagraphForWordIndex(wordIndex: Int): Int

    override fun close() = Unit
}

object EmptyParagraphSource : ParagraphSource {
    override val paragraphCount: Int = 0
    override val totalWords: Int = 0

    override fun getParagraph(index: Int): String = ""

    override fun getWordsBefore(paragraphIndex: Int): Int = 0

    override fun getWordCountInParagraph(paragraphIndex: Int): Int = 0

    override fun findParagraphForWordIndex(wordIndex: Int): Int = 0
}

class MemoryParagraphSource(
    private val paragraphs: List<String>,
    private val prefixWordCounts: IntArray,
    override val totalWords: Int,
) : ParagraphSource {
    override val paragraphCount: Int get() = paragraphs.size

    override fun getParagraph(index: Int): String = paragraphs.getOrElse(index) { "" }

    override fun getWordsBefore(paragraphIndex: Int): Int {
        if (paragraphs.isEmpty() || paragraphIndex <= 0) return 0
        if (paragraphIndex >= paragraphs.size) return totalWords
        return prefixWordCounts[paragraphIndex]
    }

    override fun getWordCountInParagraph(paragraphIndex: Int): Int {
        if (paragraphIndex < 0 || paragraphIndex >= paragraphs.size) return 0
        return (prefixWordCounts[paragraphIndex + 1] - prefixWordCounts[paragraphIndex]).coerceAtLeast(0)
    }

    override fun findParagraphForWordIndex(wordIndex: Int): Int {
        if (paragraphs.isEmpty()) return 0
        val target = wordIndex.coerceIn(0, (totalWords - 1).coerceAtLeast(0))
        var lo = 0
        var hi = paragraphs.lastIndex
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (prefixWordCounts[mid] <= target) lo = mid else hi = mid - 1
        }
        return lo
    }

    companion object {
        fun fromRawParagraphs(rawParagraphs: List<String>): MemoryParagraphSource {
            val cleanList = ArrayList<String>(rawParagraphs.size)
            val counts = IntArray(rawParagraphs.size + 1)
            var runningWords = 0

            for (raw in rawParagraphs) {
                val cleaned = RsvpEngine.cleanParagraphFast(raw)
                if (cleaned.isEmpty()) continue
                val words = RsvpEngine.countWordsFast(cleaned)
                if (words == 0) continue

                counts[cleanList.size] = runningWords
                cleanList.add(cleaned)
                runningWords += words
            }
            counts[cleanList.size] = runningWords

            val trimmed =
                if (cleanList.size == rawParagraphs.size) {
                    counts
                } else {
                    counts.copyOf(cleanList.size + 1)
                }
            return MemoryParagraphSource(cleanList, trimmed, runningWords)
        }
    }
}

data class IndexStats(
    val paragraphCount: Int,
    val totalWords: Int,
)

object BookIndexFile {
    const val MAGIC = 0x52535650 // "RSVP"
    const val VERSION = 1
    const val HEADER_SIZE = 16L
    const val RECORD_SIZE = 16

    /**
     * За один проход записывает чистые абзацы в .txt и бинарную таблицу смещений в .idx.
     */
    fun write(
        txtFile: File,
        idxFile: File,
        rawParagraphs: List<String>,
    ): IndexStats {
        val tmpTxt = File(txtFile.parentFile, "${txtFile.name}.tmp")
        val tmpIdx = File(idxFile.parentFile, "${idxFile.name}.tmp")

        var paragraphCount = 0
        var totalWords = 0
        var offset = 0L

        try {
            BufferedOutputStream(FileOutputStream(tmpTxt), 65536).use { txtOut ->
                DataOutputStream(BufferedOutputStream(FileOutputStream(tmpIdx), 65536)).use { idxOut ->
                    idxOut.writeInt(0)
                    idxOut.writeInt(0)
                    idxOut.writeInt(0)
                    idxOut.writeInt(0)

                    for (raw in rawParagraphs) {
                        val cleaned = RsvpEngine.cleanParagraphFast(raw)
                        if (cleaned.isEmpty()) continue
                        val words = RsvpEngine.countWordsFast(cleaned)
                        if (words == 0) continue

                        val utf8 = cleaned.toByteArray(Charsets.UTF_8)
                        txtOut.write(utf8)
                        txtOut.write('\n'.code)

                        idxOut.writeLong(offset)
                        idxOut.writeInt(utf8.size)
                        idxOut.writeInt(totalWords)

                        offset += utf8.size.toLong() + 1L
                        totalWords += words
                        paragraphCount++
                    }
                }
            }

            writeHeader(tmpIdx, paragraphCount, totalWords)
            atomicReplace(tmpTxt, txtFile)
            atomicReplace(tmpIdx, idxFile)
        } catch (e: Exception) {
            tmpTxt.delete()
            tmpIdx.delete()
            throw e
        }

        return IndexStats(paragraphCount, totalWords)
    }

    /**
     * Одноразово строит .idx поверх уже существующего .txt (для книг, импортированных раньше).
     */
    fun rebuildFromTxt(
        txtFile: File,
        idxFile: File,
    ): IndexStats {
        val tmpIdx = File(idxFile.parentFile, "${idxFile.name}.tmp")
        var paragraphCount = 0
        var totalWords = 0

        try {
            val readBuf = ByteArray(65536)
            var lineBuf = ByteArray(4096)
            var lineLen = 0
            var fileOffset = 0L
            var lineStart = 0L

            DataOutputStream(BufferedOutputStream(FileOutputStream(tmpIdx), 65536)).use { idxOut ->
                idxOut.writeInt(0)
                idxOut.writeInt(0)
                idxOut.writeInt(0)
                idxOut.writeInt(0)

                fun flushLine() {
                    var actualLen = lineLen
                    while (actualLen > 0 && lineBuf[actualLen - 1] == '\r'.code.toByte()) {
                        actualLen--
                    }
                    if (actualLen > 0) {
                        val text = String(lineBuf, 0, actualLen, Charsets.UTF_8)
                        val words = RsvpEngine.countWordsFast(text)
                        if (words > 0) {
                            idxOut.writeLong(lineStart)
                            idxOut.writeInt(actualLen)
                            idxOut.writeInt(totalWords)
                            totalWords += words
                            paragraphCount++
                        }
                    }
                    lineLen = 0
                }

                FileInputStream(txtFile).use { input ->
                    while (true) {
                        val read = input.read(readBuf)
                        if (read <= 0) break
                        for (i in 0 until read) {
                            val b = readBuf[i]
                            if (b == '\n'.code.toByte()) {
                                flushLine()
                                lineStart = fileOffset + 1L
                            } else {
                                if (lineLen == lineBuf.size) {
                                    lineBuf = lineBuf.copyOf(lineBuf.size * 2)
                                }
                                lineBuf[lineLen++] = b
                            }
                            fileOffset++
                        }
                    }
                }
                flushLine()
            }

            writeHeader(tmpIdx, paragraphCount, totalWords)
            atomicReplace(tmpIdx, idxFile)
        } catch (e: Exception) {
            tmpIdx.delete()
            throw e
        }

        return IndexStats(paragraphCount, totalWords)
    }

    private fun writeHeader(
        idxFile: File,
        paragraphCount: Int,
        totalWords: Int,
    ) {
        RandomAccessFile(idxFile, "rw").use { raf ->
            raf.seek(0L)
            raf.writeInt(MAGIC)
            raf.writeInt(VERSION)
            raf.writeInt(paragraphCount)
            raf.writeInt(totalWords)
        }
    }

    private fun atomicReplace(
        src: File,
        dst: File,
    ) {
        if (!src.renameTo(dst)) {
            dst.delete()
            if (!src.renameTo(dst)) {
                throw IOException("Не удалось заменить файл ${dst.name}")
            }
        }
    }
}

class IndexedFileParagraphSource private constructor(
    private val txtRaf: RandomAccessFile,
    private val idxRaf: RandomAccessFile,
    override val paragraphCount: Int,
    override val totalWords: Int,
) : ParagraphSource {
    private val cache = LruCache<Int, String>(256)
    private val recBytes = ByteArray(BookIndexFile.RECORD_SIZE)
    private val recBuf = ByteBuffer.wrap(recBytes)
    private var closed = false

    @Synchronized
    override fun getParagraph(index: Int): String {
        if (closed || index < 0 || index >= paragraphCount) return ""
        cache.get(index)?.let { return it }

        idxRaf.seek(BookIndexFile.HEADER_SIZE + index.toLong() * BookIndexFile.RECORD_SIZE)
        idxRaf.readFully(recBytes)
        recBuf.clear()
        val offset = recBuf.long
        val byteLen = recBuf.int
        if (byteLen <= 0) return ""

        val data = ByteArray(byteLen)
        txtRaf.seek(offset)
        txtRaf.readFully(data)
        val text = String(data, Charsets.UTF_8)
        cache.put(index, text)
        return text
    }

    @Synchronized
    override fun getWordsBefore(paragraphIndex: Int): Int {
        if (closed || paragraphCount == 0 || paragraphIndex <= 0) return 0
        if (paragraphIndex >= paragraphCount) return totalWords
        idxRaf.seek(BookIndexFile.HEADER_SIZE + paragraphIndex.toLong() * BookIndexFile.RECORD_SIZE)
        idxRaf.readFully(recBytes)
        recBuf.clear()
        recBuf.long
        recBuf.int
        return recBuf.int
    }

    @Synchronized
    override fun getWordCountInParagraph(paragraphIndex: Int): Int {
        if (closed || paragraphIndex < 0 || paragraphIndex >= paragraphCount) return 0
        val start = getWordsBefore(paragraphIndex)
        val end =
            if (paragraphIndex + 1 < paragraphCount) {
                getWordsBefore(paragraphIndex + 1)
            } else {
                totalWords
            }
        return (end - start).coerceAtLeast(0)
    }

    @Synchronized
    override fun findParagraphForWordIndex(wordIndex: Int): Int {
        if (closed || paragraphCount == 0) return 0
        val target = wordIndex.coerceIn(0, (totalWords - 1).coerceAtLeast(0))
        var lo = 0
        var hi = paragraphCount - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (getWordsBefore(mid) <= target) lo = mid else hi = mid - 1
        }
        return lo
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        cache.evictAll()
        try {
            txtRaf.close()
        } catch (_: Exception) {
        }
        try {
            idxRaf.close()
        } catch (_: Exception) {
        }
    }

    companion object {
        fun open(
            txtFile: File,
            idxFile: File,
        ): IndexedFileParagraphSource? {
            if (!txtFile.exists() || !idxFile.exists()) return null
            val idxLen = idxFile.length()
            if (idxLen < BookIndexFile.HEADER_SIZE) return null

            var idxRaf: RandomAccessFile? = null
            var txtRaf: RandomAccessFile? = null
            try {
                idxRaf = RandomAccessFile(idxFile, "r")
                val headerBytes = ByteArray(BookIndexFile.HEADER_SIZE.toInt())
                idxRaf.readFully(headerBytes)
                val header = ByteBuffer.wrap(headerBytes)

                val magic = header.int
                val version = header.int
                val paragraphCount = header.int
                val totalWords = header.int

                val expectedSize = BookIndexFile.HEADER_SIZE + paragraphCount.toLong() * BookIndexFile.RECORD_SIZE
                if (magic != BookIndexFile.MAGIC ||
                    version != BookIndexFile.VERSION ||
                    paragraphCount < 0 ||
                    totalWords < 0 ||
                    idxLen != expectedSize
                ) {
                    idxRaf.close()
                    return null
                }

                // Проверяем, что последний абзац не выходит за границы .txt
                if (paragraphCount > 0) {
                    val lastRecordPos =
                        BookIndexFile.HEADER_SIZE +
                            (paragraphCount - 1).toLong() * BookIndexFile.RECORD_SIZE
                    idxRaf.seek(lastRecordPos)
                    val lastBytes = ByteArray(BookIndexFile.RECORD_SIZE)
                    idxRaf.readFully(lastBytes)
                    val lastBuf = ByteBuffer.wrap(lastBytes)
                    val lastOffset = lastBuf.long
                    val lastLen = lastBuf.int
                    if (lastOffset < 0L || lastLen < 0 || lastOffset + lastLen > txtFile.length()) {
                        idxRaf.close()
                        return null
                    }
                }

                txtRaf = RandomAccessFile(txtFile, "r")
                return IndexedFileParagraphSource(txtRaf, idxRaf, paragraphCount, totalWords)
            } catch (_: Exception) {
                try {
                    txtRaf?.close()
                } catch (_: Exception) {
                }
                try {
                    idxRaf?.close()
                } catch (_: Exception) {
                }
                return null
            }
        }
    }
}
