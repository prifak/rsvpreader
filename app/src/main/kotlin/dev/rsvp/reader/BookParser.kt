package dev.rsvp.reader

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.StringReader
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

data class ParsedBook(
    val title: String,
    val author: String,
    val format: String,
    val paragraphs: List<String>,
)

object BookParser {
    fun parseUri(
        context: Context,
        uri: Uri,
    ): ParsedBook {
        val displayName = resolveDisplayName(context, uri)
        val tempFile = File.createTempFile("import_", ".tmp", context.cacheDir)

        try {
            val input =
                context.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException(context.getString(R.string.err_cannot_open_file))
            input.use { src ->
                tempFile.outputStream().use { dst ->
                    src.copyTo(dst)
                }
            }
            return parseFile(context, tempFile, displayName)
        } finally {
            tempFile.delete()
        }
    }

    private fun parseFile(
        context: Context,
        file: File,
        displayName: String,
    ): ParsedBook {
        val lower = displayName.lowercase(Locale.ROOT)
        val fallbackTitle = stripExtensions(context, displayName)

        if (isZipFile(file)) {
            return parseZipContainer(context, file, lower, fallbackTitle)
        }

        if (lower.endsWith(".fb2") || looksLikeFb2(file)) {
            return parseFb2Bytes(context, file.readBytes(), fallbackTitle)
        }

        return parseTxtBytes(context, file.readBytes(), fallbackTitle)
    }

    private fun parseZipContainer(
        context: Context,
        file: File,
        lowerName: String,
        fallbackTitle: String,
    ): ParsedBook {
        ZipFile(file).use { zip ->
            val hasContainer = zip.getEntry("META-INF/container.xml") != null
            if (hasContainer || lowerName.endsWith(".epub")) {
                return parseEpub(context, zip, fallbackTitle)
            }

            val entries =
                zip
                    .entries()
                    .asSequence()
                    .filter { !it.isDirectory }
                    .toList()
            val fb2Entry = entries.firstOrNull { it.name.lowercase(Locale.ROOT).endsWith(".fb2") }
            if (fb2Entry != null) {
                val bytes = zip.getInputStream(fb2Entry).use { it.readBytes() }
                return parseFb2Bytes(context, bytes, fallbackTitle)
            }

            val txtEntry = entries.firstOrNull { it.name.lowercase(Locale.ROOT).endsWith(".txt") }
            if (txtEntry != null) {
                val bytes = zip.getInputStream(txtEntry).use { it.readBytes() }
                return parseTxtBytes(context, bytes, fallbackTitle)
            }

            throw IllegalArgumentException(context.getString(R.string.err_archive_no_books))
        }
    }

    // ==================== TXT ====================

    private fun parseTxtBytes(
        context: Context,
        bytes: ByteArray,
        fallbackTitle: String,
    ): ParsedBook {
        val text = decodeTextBytes(bytes).replace("\r\n", "\n").replace("\r", "\n")

        val doubleSplit =
            text
                .split(Regex("\\n\\s*\\n+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }

        val paragraphs =
            if (doubleSplit.size <= 3 && text.count { it == '\n' } > 10) {
                text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            } else {
                doubleSplit
            }

        if (paragraphs.isEmpty()) {
            throw IllegalArgumentException(context.getString(R.string.err_txt_empty))
        }

        return ParsedBook(
            title = fallbackTitle,
            author = "",
            format = "TXT",
            paragraphs = paragraphs,
        )
    }

    // ==================== FB2 ====================

    private fun parseFb2Bytes(
        context: Context,
        bytes: ByteArray,
        fallbackTitle: String,
    ): ParsedBook =
        try {
            bytes.inputStream().use { parseFb2FromXml(context, it, null, fallbackTitle) }
        } catch (_: XmlPullParserException) {
            val charset = detectXmlCharset(bytes)
            val sanitized = sanitizeXml(String(bytes, charset))
            parseFb2FromReader(context, sanitized, fallbackTitle)
        }

    private fun parseFb2FromXml(
        context: Context,
        stream: InputStream,
        encoding: String?,
        fallbackTitle: String,
    ): ParsedBook {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(BufferedInputStream(stream), encoding)
        return runFb2Parser(context, parser, fallbackTitle)
    }

    private fun parseFb2FromReader(
        context: Context,
        xmlText: String,
        fallbackTitle: String,
    ): ParsedBook {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xmlText))
        return runFb2Parser(context, parser, fallbackTitle)
    }

    private fun runFb2Parser(
        context: Context,
        parser: XmlPullParser,
        fallbackTitle: String,
    ): ParsedBook {
        var bookTitle = ""
        val authorFirst = StringBuilder()
        val authorLast = StringBuilder()
        val paragraphs = ArrayList<String>()

        var inTitleInfo = false
        var inAuthor = false
        var authorCollected = false
        var inBookTitle = false
        var inFirstName = false
        var inLastName = false

        var inBody = false
        var skipDepth = 0
        var inBlock = false
        val blockBuf = StringBuilder()

        fun flushBlock() {
            val s = blockBuf.toString().trim()
            if (s.isNotEmpty()) paragraphs.add(s)
            blockBuf.setLength(0)
        }

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = localName(parser.name)
                    if (skipDepth > 0) {
                        skipDepth++
                    } else if (tag == "binary") {
                        skipDepth = 1
                    } else if (tag == "body") {
                        val bodyName = parser.getAttributeValue(null, "name")?.lowercase(Locale.ROOT)
                        if (bodyName == "notes" || bodyName == "comments") {
                            skipDepth = 1
                        } else {
                            inBody = true
                        }
                    } else if (inBody) {
                        if (tag == "a" && parser.getAttributeValue(null, "type") == "note") {
                            skipDepth = 1
                        } else if (tag == "p" || tag == "v" || tag == "subtitle" || tag == "text-author") {
                            if (inBlock) flushBlock()
                            inBlock = true
                        }
                    } else {
                        when (tag) {
                            "title-info" -> inTitleInfo = true
                            "book-title" -> if (inTitleInfo) inBookTitle = true
                            "author" -> if (inTitleInfo && !authorCollected) inAuthor = true
                            "first-name" -> if (inAuthor) inFirstName = true
                            "last-name" -> if (inAuthor) inLastName = true
                        }
                    }
                }

                XmlPullParser.TEXT -> {
                    if (skipDepth == 0) {
                        val txt = parser.text
                        if (!txt.isNullOrEmpty()) {
                            when {
                                inBlock -> blockBuf.append(txt)
                                inBookTitle -> bookTitle += txt
                                inFirstName -> authorFirst.append(txt)
                                inLastName -> authorLast.append(txt)
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    val tag = localName(parser.name)
                    if (skipDepth > 0) {
                        skipDepth--
                    } else if (tag == "body") {
                        if (inBlock) {
                            flushBlock()
                            inBlock = false
                        }
                        inBody = false
                    } else if (inBody && (tag == "p" || tag == "v" || tag == "subtitle" || tag == "text-author")) {
                        flushBlock()
                        inBlock = false
                    } else {
                        when (tag) {
                            "title-info" -> {
                                inTitleInfo = false
                            }

                            "book-title" -> {
                                inBookTitle = false
                            }

                            "author" -> {
                                inAuthor = false
                                authorCollected = true
                            }

                            "first-name" -> {
                                inFirstName = false
                            }

                            "last-name" -> {
                                inLastName = false
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }

        if (paragraphs.isEmpty()) {
            throw IllegalArgumentException(context.getString(R.string.err_fb2_empty))
        }

        val author =
            listOf(authorFirst.toString().trim(), authorLast.toString().trim())
                .filter { it.isNotEmpty() }
                .joinToString(" ")

        return ParsedBook(
            title = bookTitle.trim().ifEmpty { fallbackTitle },
            author = author,
            format = "FB2",
            paragraphs = paragraphs,
        )
    }

    // ==================== EPUB ====================

    private fun parseEpub(
        context: Context,
        zip: ZipFile,
        fallbackTitle: String,
    ): ParsedBook {
        val opfPath =
            findEpubOpfPath(zip)
                ?: throw IllegalArgumentException(context.getString(R.string.err_epub_no_opf))

        val opfEntry =
            findZipEntry(zip, opfPath)
                ?: throw IllegalArgumentException(context.getString(R.string.err_epub_missing_entry, opfPath))

        val opfDir = opfPath.substringBeforeLast('/', "")
        val meta = parseOpf(zip.getInputStream(opfEntry))

        val paragraphs = ArrayList<String>()
        val targetPaths =
            if (meta.spineIds.isNotEmpty()) {
                meta.spineIds.mapNotNull { id -> meta.manifest[id] }
            } else {
                meta.manifest.values.filter {
                    val l = it.lowercase(Locale.ROOT)
                    l.endsWith(".xhtml") || l.endsWith(".html") || l.endsWith(".htm")
                }
            }

        for (href in targetPaths) {
            val resolved = normalizeZipPath(opfDir, href)
            val entry = findZipEntry(zip, resolved) ?: continue
            val bytes = zip.getInputStream(entry).use { it.readBytes() }
            val html = decodeTextBytes(bytes)
            extractHtmlParagraphs(html, paragraphs)
        }

        if (paragraphs.isEmpty()) {
            throw IllegalArgumentException(context.getString(R.string.err_epub_empty))
        }

        return ParsedBook(
            title = meta.title.ifEmpty { fallbackTitle },
            author = meta.author,
            format = "EPUB",
            paragraphs = paragraphs,
        )
    }

    private fun findEpubOpfPath(zip: ZipFile): String? {
        val container = findZipEntry(zip, "META-INF/container.xml")
        if (container != null) {
            zip.getInputStream(container).use { stream ->
                val parser = Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                parser.setInput(stream, null)
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && localName(parser.name) == "rootfile") {
                        val path = parser.getAttributeValue(null, "full-path")
                        if (!path.isNullOrBlank()) return path
                    }
                    event = parser.next()
                }
            }
        }
        return zip
            .entries()
            .asSequence()
            .firstOrNull { !it.isDirectory && it.name.lowercase(Locale.ROOT).endsWith(".opf") }
            ?.name
    }

    private data class OpfMeta(
        val title: String,
        val author: String,
        val manifest: Map<String, String>,
        val spineIds: List<String>,
    )

    private fun parseOpf(stream: InputStream): OpfMeta {
        var title = ""
        var author = ""
        val manifest = LinkedHashMap<String, String>()
        val spine = ArrayList<String>()

        var inTitle = false
        var inCreator = false

        stream.use { src ->
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(BufferedInputStream(src), null)

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        when (localName(parser.name)) {
                            "title" -> {
                                inTitle = true
                            }

                            "creator" -> {
                                inCreator = true
                            }

                            "item" -> {
                                val id = parser.getAttributeValue(null, "id")
                                val href = parser.getAttributeValue(null, "href")
                                if (!id.isNullOrBlank() && !href.isNullOrBlank()) {
                                    manifest[id] = href
                                }
                            }

                            "itemref" -> {
                                val idref = parser.getAttributeValue(null, "idref")
                                if (!idref.isNullOrBlank()) {
                                    spine.add(idref)
                                }
                            }
                        }
                    }

                    XmlPullParser.TEXT -> {
                        val txt = parser.text ?: ""
                        if (inTitle && title.isEmpty()) title += txt
                        if (inCreator && author.isEmpty()) author += txt
                    }

                    XmlPullParser.END_TAG -> {
                        when (localName(parser.name)) {
                            "title" -> inTitle = false
                            "creator" -> inCreator = false
                        }
                    }
                }
                event = parser.next()
            }
        }

        return OpfMeta(title.trim(), author.trim(), manifest, spine)
    }

    private val HTML_BLOCK_TAGS =
        setOf(
            "p",
            "div",
            "h1",
            "h2",
            "h3",
            "h4",
            "h5",
            "h6",
            "li",
            "blockquote",
            "pre",
            "tr",
            "dt",
            "dd",
            "section",
            "article",
            "header",
            "footer",
            "br",
            "hr",
        )

    private val HTML_SKIP_TAGS = setOf("head", "style", "script", "title", "svg", "noscript")

    private fun extractHtmlParagraphs(
        html: String,
        out: MutableList<String>,
    ) {
        val buf = StringBuilder()
        var i = 0
        val len = html.length
        var skipTag: String? = null
        var skipDepth = 0

        fun flush() {
            val s = buf.toString().trim()
            if (s.isNotEmpty()) out.add(s)
            buf.setLength(0)
        }

        while (i < len) {
            val ch = html[i]
            if (ch == '<') {
                if (html.startsWith("<!--", i)) {
                    val end = html.indexOf("-->", i + 4)
                    i = if (end == -1) len else end + 3
                    continue
                }
                val close = html.indexOf('>', i + 1)
                if (close == -1) break

                val rawTag = html.substring(i + 1, close).trim()
                i = close + 1
                if (rawTag.isEmpty() || rawTag[0] == '!' || rawTag[0] == '?') continue

                val isEnd = rawTag[0] == '/'
                val selfClosing = rawTag.endsWith("/")
                val nameStart = if (isEnd) 1 else 0
                var nameEnd = nameStart
                while (nameEnd < rawTag.length && !rawTag[nameEnd].isWhitespace() && rawTag[nameEnd] != '/') {
                    nameEnd++
                }
                val tagName = localName(rawTag.substring(nameStart, nameEnd))

                if (skipTag != null) {
                    if (tagName == skipTag) {
                        if (isEnd) {
                            skipDepth--
                            if (skipDepth <= 0) skipTag = null
                        } else if (!selfClosing) {
                            skipDepth++
                        }
                    }
                    continue
                }

                if (!isEnd && !selfClosing && tagName in HTML_SKIP_TAGS) {
                    skipTag = tagName
                    skipDepth = 1
                    continue
                }

                if (tagName in HTML_BLOCK_TAGS) {
                    flush()
                }
            } else if (skipTag != null) {
                i++
            } else if (ch == '&') {
                val semi = html.indexOf(';', i + 1)
                if (semi != -1 && semi - i <= 12) {
                    val entity = html.substring(i + 1, semi)
                    val decoded = decodeHtmlEntity(entity)
                    if (decoded != null) {
                        buf.append(decoded)
                        i = semi + 1
                        continue
                    }
                }
                buf.append('&')
                i++
            } else {
                if (ch != '\u00AD') {
                    buf.append(if (ch == '\r' || ch == '\n' || ch == '\t') ' ' else ch)
                }
                i++
            }
        }
        flush()
    }

    private fun decodeHtmlEntity(entity: String): String? {
        if (entity.startsWith("#")) {
            val code =
                if (entity.length > 2 && (entity[1] == 'x' || entity[1] == 'X')) {
                    entity.substring(2).toIntOrNull(16)
                } else {
                    entity.substring(1).toIntOrNull(10)
                }
            if (code != null && Character.isValidCodePoint(code)) {
                return if (code == 0x00AD) "" else String(Character.toChars(code))
            }
            return null
        }
        return when (entity) {
            "nbsp" -> " "
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            "mdash" -> "—"
            "ndash" -> "–"
            "laquo" -> "«"
            "raquo" -> "»"
            "hellip" -> "…"
            "ldquo" -> "“"
            "rdquo" -> "”"
            "lsquo" -> "‘"
            "rsquo" -> "’"
            "copy" -> "©"
            "shy" -> ""
            else -> null
        }
    }

    private fun sanitizeXml(raw: String): String {
        val cleaned =
            raw
                .replace("&nbsp;", " ")
                .replace("&mdash;", "—")
                .replace("&ndash;", "–")
                .replace("&laquo;", "«")
                .replace("&raquo;", "»")
                .replace("&hellip;", "…")
                .replace("&shy;", "")
        val sb = StringBuilder(cleaned.length)
        for (c in cleaned) {
            val valid = c == '\t' || c == '\n' || c == '\r' || c.code >= 0x20
            if (valid) sb.append(c)
        }
        return sb.toString()
    }

    private fun detectXmlCharset(bytes: ByteArray): Charset {
        val header = String(bytes, 0, minOf(bytes.size, 256), Charsets.ISO_8859_1)
        val match = Regex("encoding\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).find(header)
        val name = match?.groupValues?.getOrNull(1)
        if (!name.isNullOrBlank()) {
            try {
                return Charset.forName(name)
            } catch (_: Exception) {
            }
        }
        return Charsets.UTF_8
    }

    private fun decodeTextBytes(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }

        return try {
            Charsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            String(bytes, Charset.forName("windows-1251"))
        }
    }

    private fun isZipFile(file: File): Boolean {
        if (file.length() < 4) return false
        val header = ByteArray(4)
        FileInputStream(file).use { it.read(header) }
        return header[0] == 'P'.code.toByte() &&
            header[1] == 'K'.code.toByte() &&
            header[2] == 3.toByte() &&
            header[3] == 4.toByte()
    }

    private fun looksLikeFb2(file: File): Boolean {
        val size = minOf(file.length(), 2048L).toInt()
        if (size <= 0) return false
        val buf = ByteArray(size)
        FileInputStream(file).use { it.read(buf) }
        val head = String(buf, Charsets.ISO_8859_1)
        return head.contains("<FictionBook", ignoreCase = true)
    }

    private fun normalizeZipPath(
        baseDir: String,
        href: String,
    ): String {
        val noFragment = href.substringBefore('#')
        val decoded =
            try {
                URLDecoder.decode(noFragment.replace("+", "%2B"), "UTF-8")
            } catch (_: Exception) {
                noFragment
            }
        val combined =
            if (baseDir.isEmpty() || decoded.startsWith("/")) {
                decoded.trimStart('/')
            } else {
                "$baseDir/$decoded"
            }
        val parts = ArrayList<String>()
        for (segment in combined.split('/')) {
            when {
                segment.isEmpty() || segment == "." -> {}

                segment == ".." -> {
                    if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                }

                else -> {
                    parts.add(segment)
                }
            }
        }
        return parts.joinToString("/")
    }

    private fun findZipEntry(
        zip: ZipFile,
        path: String,
    ): ZipEntry? {
        zip.getEntry(path)?.let { return it }
        val lower = path.lowercase(Locale.ROOT)
        return zip.entries().asSequence().firstOrNull { it.name.lowercase(Locale.ROOT) == lower }
    }

    private fun localName(raw: String): String {
        val colon = raw.lastIndexOf(':')
        val name = if (colon >= 0) raw.substring(colon + 1) else raw
        return name.lowercase(Locale.ROOT)
    }

    private fun resolveDisplayName(
        context: Context,
        uri: Uri,
    ): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = c.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
            ?: context.getString(R.string.fallback_book_name)
    }

    private fun stripExtensions(
        context: Context,
        name: String,
    ): String {
        var result = name
        val suffixes = listOf(".fb2.zip", ".fb2", ".epub", ".txt", ".zip")
        for (s in suffixes) {
            if (result.lowercase(Locale.ROOT).endsWith(s)) {
                result = result.dropLast(s.length)
                break
            }
        }
        return result.trim().ifEmpty { context.getString(R.string.fallback_untitled) }
    }
}
