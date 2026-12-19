package dev.rsvp.reader

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.security.MessageDigest

data class BookRecord(
    val id: String,
    val title: String,
    val author: String,
    val format: String,
    val tokenIndex: Int,
    val totalTokens: Int,
    val paragraphIndex: Int,
    val tokenInParagraph: Int,
    val lastOpened: Long,
) {
    val progressPercent: Int
        get() = if (totalTokens <= 0) 0 else (((tokenIndex + 1) * 100L) / totalTokens).toInt().coerceIn(0, 100)
}

class BookStore(
    context: Context,
) : SQLiteOpenHelper(context, "rsvp_books.db", null, 2) {
    private val booksDir = File(context.applicationContext.filesDir, "books").apply { mkdirs() }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
                CREATE TABLE books (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    author TEXT NOT NULL,
                    format TEXT NOT NULL,
                        token_index INTEGER NOT NULL DEFAULT 0,
                       total_tokens INTEGER NOT NULL DEFAULT 0,
                       paragraph_index INTEGER NOT NULL DEFAULT 0,
                       token_in_paragraph INTEGER NOT NULL DEFAULT 0,
                       last_opened INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(
        db: SQLiteDatabase,
        oldVersion: Int,
        newVersion: Int,
    ) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE books ADD COLUMN paragraph_index INTEGER NOT NULL DEFAULT -1")
            db.execSQL("ALTER TABLE books ADD COLUMN token_in_paragraph INTEGER NOT NULL DEFAULT 0")
        }
    }

    fun importBook(parsed: ParsedBook): BookRecord {
        val id = computeBookId(parsed)
        val existing = getBook(id)
        val stats = BookIndexFile.write(paragraphFile(id), indexFile(id), parsed.paragraphs)

        val keepWordIndex = existing?.tokenIndex?.coerceIn(0, (stats.totalWords - 1).coerceAtLeast(0)) ?: 0
        val keepParaIndex =
            existing?.paragraphIndex?.let {
                if (it >= 0) it.coerceIn(0, (stats.paragraphCount - 1).coerceAtLeast(0)) else -1
            } ?: 0
        val keepTokenInPara = existing?.tokenInParagraph?.coerceAtLeast(0) ?: 0
        val now = System.currentTimeMillis()

        val values =
            ContentValues().apply {
                put("id", id)
                put("title", parsed.title)
                put("author", parsed.author)
                put("format", parsed.format)
                put("token_index", keepWordIndex)
                put("total_tokens", stats.totalWords)
                put("paragraph_index", keepParaIndex)
                put("token_in_paragraph", keepTokenInPara)
                put("last_opened", now)
            }
        writableDatabase.insertWithOnConflict("books", null, values, SQLiteDatabase.CONFLICT_REPLACE)

        return BookRecord(
            id = id,
            title = parsed.title,
            author = parsed.author,
            format = parsed.format,
            tokenIndex = keepWordIndex,
            totalTokens = stats.totalWords,
            paragraphIndex = keepParaIndex,
            tokenInParagraph = keepTokenInPara,
            lastOpened = now,
        )
    }

    fun openBookSourceFast(bookId: String): IndexedFileParagraphSource? =
        IndexedFileParagraphSource.open(paragraphFile(bookId), indexFile(bookId))

    fun openOrBuildBookSource(bookId: String): IndexedFileParagraphSource? {
        val txt = paragraphFile(bookId)
        val idx = indexFile(bookId)
        if (!txt.exists()) return null

        IndexedFileParagraphSource.open(txt, idx)?.let { return it }
        BookIndexFile.rebuildFromTxt(txt, idx)
        return IndexedFileParagraphSource.open(txt, idx)
    }

    fun getBook(bookId: String): BookRecord? {
        readableDatabase
            .rawQuery(
                """
                SELECT id, title, author, format, token_index, total_tokens,
                paragraph_index, token_in_paragraph, last_opened
                FROM books WHERE id = ?
                """.trimIndent(),
                arrayOf(bookId),
            ).use { c ->
                if (!c.moveToFirst()) return null
                return BookRecord(
                    id = c.getString(0),
                    title = c.getString(1),
                    author = c.getString(2),
                    format = c.getString(3),
                    tokenIndex = c.getInt(4),
                    totalTokens = c.getInt(5),
                    paragraphIndex = c.getInt(6),
                    tokenInParagraph = c.getInt(7),
                    lastOpened = c.getLong(8),
                )
            }
    }

    fun listBooks(): List<BookRecord> {
        val list = ArrayList<BookRecord>()
        readableDatabase
            .rawQuery(
                """
                SELECT id, title, author, format, token_index, total_tokens,
                paragraph_index, token_in_paragraph, last_opened
                FROM books ORDER BY last_opened DESC
                """.trimIndent(),
                null,
            ).use { c ->
                while (c.moveToNext()) {
                    list.add(
                        BookRecord(
                            id = c.getString(0),
                            title = c.getString(1),
                            author = c.getString(2),
                            format = c.getString(3),
                            tokenIndex = c.getInt(4),
                            totalTokens = c.getInt(5),
                            paragraphIndex = c.getInt(6),
                            tokenInParagraph = c.getInt(7),
                            lastOpened = c.getLong(8),
                        ),
                    )
                }
            }
        return list
    }

    fun updateProgress(
        bookId: String,
        paragraphIndex: Int,
        tokenInParagraph: Int,
        globalWordIndex: Int,
        totalWords: Int,
    ) {
        val values =
            ContentValues().apply {
                put("paragraph_index", paragraphIndex)
                put("token_in_paragraph", tokenInParagraph)
                put("token_index", globalWordIndex)
                put("total_tokens", totalWords)
                put("last_opened", System.currentTimeMillis())
            }
        writableDatabase.update("books", values, "id = ?", arrayOf(bookId))
    }

    fun deleteBook(bookId: String) {
        writableDatabase.delete("books", "id = ?", arrayOf(bookId))
        paragraphFile(bookId).delete()
        indexFile(bookId).delete()
    }

    private fun paragraphFile(bookId: String): File = File(booksDir, "$bookId.txt")

    private fun indexFile(bookId: String): File = File(booksDir, "$bookId.idx")

    private fun computeBookId(parsed: ParsedBook): String {
        val seed = "${parsed.title}|${parsed.author}|${parsed.format}|${parsed.paragraphs.size}|${parsed.paragraphs.firstOrNull().orEmpty().take(
            80,
        )}"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }
}
