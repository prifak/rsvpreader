package dev.rsvp.reader

import kotlin.math.abs

data class RsvpConfig(
    val maxWordLength: Int = 12,
    val splitChunkLimit: Int = 9,
    val commaMultiplier: Float = 1.45f,
    val sentenceMultiplier: Float = 2.2f,
    val paragraphMultiplier: Float = 2.8f,
    val numberMultiplier: Float = 1.40f,
    val acronymMultiplier: Float = 1.55f,
    val splitPartMultiplier: Float = 1.30f,
    val splitTailMultiplier: Float = 1.35f,
    val lengthBonusThreshold: Int = 7,
    val lengthBonusPerChar: Float = 0.07f,
    val rampWords: Int = 8,
    val rampStartFactor: Float = 0.55f,
)

data class WordToken(
    val text: String,
    val orpIndex: Int,
    val delayMultiplier: Float,
    val paragraphIndex: Int,
    val charStart: Int,
    val charEnd: Int,
    val flags: Int,
) {
    val isSentenceStart: Boolean get() = (flags and FLAG_SENTENCE_START) != 0
    val isParagraphEnd: Boolean get() = (flags and FLAG_PARAGRAPH_END) != 0
    val isSplitPart: Boolean get() = (flags and FLAG_SPLIT_PART) != 0

    companion object {
        const val FLAG_SENTENCE_START = 1 shl 0
        const val FLAG_PARAGRAPH_END = 1 shl 1
        const val FLAG_SPLIT_PART = 1 shl 2
    }
}

class RsvpEngine(
    var config: RsvpConfig = RsvpConfig(),
) {
    private var source: ParagraphSource = EmptyParagraphSource
    private var currentParaTokens: List<WordToken> = emptyList()
    private var currentParaWordsBefore: Int = 0
    private var currentParaWordCount: Int = 0

    var currentParagraphIndex: Int = 0
        private set

    var currentTokenInParagraph: Int = 0
        private set

    var wpm: Int = 450
        set(value) {
            field = value.coerceIn(100, 1200)
        }

    var isPlaying: Boolean = false
        private set

    private var lastFrameNanos: Long = 0L
    private var accumulatedNanos: Long = 0L
    private var rampStep: Int = config.rampWords

    val paragraphCount: Int
        get() = source.paragraphCount

    val totalWords: Int
        get() = source.totalWords

    val isEmpty: Boolean
        get() = source.paragraphCount == 0

    val currentToken: WordToken?
        get() = currentParaTokens.getOrNull(currentTokenInParagraph)

    val isAtEnd: Boolean
        get() =
            isEmpty || (
                currentParagraphIndex >= paragraphCount - 1 &&
                    currentTokenInParagraph >= currentParaTokens.lastIndex
            )

    val globalWordIndex: Int
        get() {
            if (isEmpty) return 0
            val inPara =
                if (currentParaTokens.size <= 1) {
                    0
                } else {
                    (currentTokenInParagraph * currentParaWordCount) / currentParaTokens.size
                }
            return (currentParaWordsBefore + inPara).coerceIn(0, (totalWords - 1).coerceAtLeast(0))
        }

    val progressPercent: Int
        get() = if (totalWords <= 0) 0 else (((globalWordIndex + 1) * 100L) / totalWords).toInt().coerceIn(0, 100)

    fun getParagraph(index: Int): String = source.getParagraph(index)

    fun estimatedRemainingSeconds(): Int {
        if (totalWords <= 0) return 0
        val remaining = (totalWords - globalWordIndex).coerceAtLeast(0)
        return ((remaining * 60.0 * 1.22) / wpm).toInt()
    }

    fun loadSource(
        newSource: ParagraphSource,
        startParagraph: Int = 0,
        startTokenInParagraph: Int = 0,
    ) {
        pause()
        if (source !== newSource) {
            source.close()
            source = newSource
        }
        if (source.paragraphCount == 0) {
            currentParagraphIndex = 0
            currentTokenInParagraph = 0
            currentParaWordsBefore = 0
            currentParaWordCount = 0
            currentParaTokens = emptyList()
        } else {
            loadParagraph(startParagraph, startTokenInParagraph)
        }
    }

    fun loadText(raw: String) {
        val split =
            raw
                .replace("\r\n", "\n")
                .split(Regex("\\n\\s*\\n+"))
        loadSource(MemoryParagraphSource.fromRawParagraphs(split), 0, 0)
    }

    fun close() {
        pause()
        source.close()
        source = EmptyParagraphSource
        currentParaTokens = emptyList()
        currentParaWordsBefore = 0
        currentParaWordCount = 0
        currentParagraphIndex = 0
        currentTokenInParagraph = 0
    }

    fun play() {
        if (isEmpty) return
        if (isAtEnd) {
            loadParagraph(0, 0)
        }
        isPlaying = true
        lastFrameNanos = 0L
        accumulatedNanos = 0L
        rampStep = 0
    }

    fun pause() {
        isPlaying = false
        lastFrameNanos = 0L
        accumulatedNanos = 0L
    }

    fun seekToParagraph(paragraphIndex: Int) {
        if (isEmpty) return
        loadParagraph(paragraphIndex, 0)
        accumulatedNanos = 0L
        rampStep = 0
    }

    fun seekToApproxWordIndex(wordIndex: Int) {
        if (isEmpty) return
        val target = wordIndex.coerceIn(0, (totalWords - 1).coerceAtLeast(0))
        val pIdx = source.findParagraphForWordIndex(target)
        val offset = target - source.getWordsBefore(pIdx)
        loadParagraph(pIdx, offset)
        accumulatedNanos = 0L
        rampStep = 0
    }

    fun onFrame(frameTimeNanos: Long): Boolean {
        if (!isPlaying || isEmpty) return false

        if (lastFrameNanos == 0L) {
            lastFrameNanos = frameTimeNanos
            return false
        }

        val delta = (frameTimeNanos - lastFrameNanos).coerceIn(0L, 100_000_000L)
        lastFrameNanos = frameTimeNanos
        accumulatedNanos += delta

        val token = currentToken ?: return false
        val rampFactor =
            if (config.rampWords > 0 && rampStep < config.rampWords) {
                config.rampStartFactor +
                    (1.0f - config.rampStartFactor) * (rampStep.toFloat() / config.rampWords)
            } else {
                1.0f
            }

        val baseNanos = 60_000_000_000.0 / (wpm * rampFactor)
        val durationNanos = (baseNanos * token.delayMultiplier).toLong()

        if (accumulatedNanos < durationNanos) return false

        accumulatedNanos = (accumulatedNanos - durationNanos).coerceAtMost(durationNanos / 2)
        if (rampStep < config.rampWords) rampStep++

        return when {
            currentTokenInParagraph + 1 < currentParaTokens.size -> {
                currentTokenInParagraph++
                true
            }

            currentParagraphIndex + 1 < paragraphCount -> {
                loadParagraph(currentParagraphIndex + 1, 0)
                true
            }

            else -> {
                pause()
                false
            }
        }
    }

    private fun loadParagraph(
        paragraphIndex: Int,
        tokenOffset: Int,
    ) {
        val clampedPara = paragraphIndex.coerceIn(0, paragraphCount - 1)
        currentParagraphIndex = clampedPara
        currentParaWordsBefore = source.getWordsBefore(clampedPara)
        currentParaWordCount = source.getWordCountInParagraph(clampedPara)
        val text = source.getParagraph(clampedPara)
        currentParaTokens = tokenizeSingleParagraph(text, clampedPara, config)
        currentTokenInParagraph = tokenOffset.coerceIn(0, (currentParaTokens.size - 1).coerceAtLeast(0))
    }

    private data class RawWordSpan(
        val text: String,
        val charStart: Int,
        val charEnd: Int,
    )

    companion object {
        private const val VOWELS = "аеёиоуыэюяієїАЕЁИОУЫЭЮЯІЄЇaeiouyAEIOUYąęóäöüáéíóúýàèìòùâêîôûãõıĄĘÓÄÖÜÁÉÍÓÚÝÀÈÌÒÙÂÊÎÔÛÃÕİ"
        private const val NO_START_CHARS = "ьъйЬЪЙ"

        fun cleanParagraphFast(raw: String): String {
            val len = raw.length
            if (len == 0) return ""

            var dirty = raw[0].isWhitespace() || raw[len - 1].isWhitespace()
            if (!dirty) {
                var prevSpace = false
                for (i in 0 until len) {
                    val c = raw[i]
                    if (c == '\u00AD' || c == '\n' || c == '\r' || c == '\t') {
                        dirty = true
                        break
                    }
                    if (c == ' ') {
                        if (prevSpace) {
                            dirty = true
                            break
                        }
                        prevSpace = true
                    } else if (c.isWhitespace()) {
                        dirty = true
                        break
                    } else {
                        prevSpace = false
                    }
                }
            }
            if (!dirty) return raw

            val sb = StringBuilder(len)
            var prevSpace = true
            for (i in 0 until len) {
                val c = raw[i]
                if (c == '\u00AD') continue
                if (c.isWhitespace()) {
                    if (!prevSpace) {
                        sb.append(' ')
                        prevSpace = true
                    }
                } else {
                    sb.append(c)
                    prevSpace = false
                }
            }
            if (sb.isNotEmpty() && sb[sb.length - 1] == ' ') {
                sb.setLength(sb.length - 1)
            }
            return sb.toString()
        }

        fun countWordsFast(s: String): Int {
            var count = 0
            var inWord = false
            for (i in 0 until s.length) {
                val ws = s[i].isWhitespace()
                if (!ws && !inWord) {
                    count++
                    inWord = true
                } else if (ws) {
                    inWord = false
                }
            }
            return count
        }

        private fun tokenizeSingleParagraph(
            paragraph: String,
            paragraphIndex: Int,
            config: RsvpConfig,
        ): List<WordToken> {
            val out = ArrayList<WordToken>(32)
            val spans = mergeStandaloneDashes(scanWordSpans(paragraph))
            var nextIsSentenceStart = true

            for (span in spans) {
                val chunks = splitLongWord(span.text, config.maxWordLength, config.splitChunkLimit)
                val wasSplit = chunks.size > 1

                for (i in chunks.indices) {
                    val chunk = chunks[i]
                    val isContinuationSplit = i < chunks.lastIndex
                    val isSplitTail = wasSplit && i == chunks.lastIndex

                    var flags = 0
                    if (nextIsSentenceStart) {
                        flags = flags or WordToken.FLAG_SENTENCE_START
                        nextIsSentenceStart = false
                    }
                    if (isContinuationSplit) {
                        flags = flags or WordToken.FLAG_SPLIT_PART
                    }

                    out.add(
                        makeToken(
                            word = chunk,
                            paragraphIndex = paragraphIndex,
                            charStart = span.charStart,
                            charEnd = span.charEnd,
                            flags = flags,
                            isContinuationSplit = isContinuationSplit,
                            isSplitTail = isSplitTail,
                            config = config,
                        ),
                    )

                    if (!isContinuationSplit && isSentenceEnd(chunk)) {
                        nextIsSentenceStart = true
                    }
                }
            }

            if (out.isNotEmpty()) {
                val last = out.last()
                out[out.lastIndex] =
                    last.copy(
                        delayMultiplier = maxOf(last.delayMultiplier, config.paragraphMultiplier),
                        flags = last.flags or WordToken.FLAG_PARAGRAPH_END,
                    )
            }
            return out
        }

        private fun scanWordSpans(paragraph: String): List<RawWordSpan> {
            val spans = ArrayList<RawWordSpan>()
            var i = 0
            val len = paragraph.length
            while (i < len) {
                while (i < len && paragraph[i].isWhitespace()) i++
                if (i >= len) break
                val start = i
                while (i < len && !paragraph[i].isWhitespace()) i++
                spans.add(RawWordSpan(paragraph.substring(start, i), start, i))
            }
            return spans
        }

        private fun mergeStandaloneDashes(spans: List<RawWordSpan>): List<RawWordSpan> {
            val merged = ArrayList<RawWordSpan>(spans.size)
            var pendingPrefix: RawWordSpan? = null

            for (span in spans) {
                val isDash = span.text == "—" || span.text == "–" || span.text == "-"
                if (isDash) {
                    if (merged.isEmpty()) {
                        pendingPrefix =
                            if (pendingPrefix == null) {
                                span
                            } else {
                                RawWordSpan(
                                    text = "${pendingPrefix.text} ${span.text}",
                                    charStart = pendingPrefix.charStart,
                                    charEnd = span.charEnd,
                                )
                            }
                    } else {
                        val prev = merged.last()
                        merged[merged.lastIndex] =
                            RawWordSpan(
                                text = "${prev.text}\u00A0${span.text}",
                                charStart = prev.charStart,
                                charEnd = span.charEnd,
                            )
                    }
                } else {
                    val prefix = pendingPrefix
                    if (prefix != null) {
                        merged.add(
                            RawWordSpan(
                                text = "${prefix.text}\u00A0${span.text}",
                                charStart = prefix.charStart,
                                charEnd = span.charEnd,
                            ),
                        )
                        pendingPrefix = null
                    } else {
                        merged.add(span)
                    }
                }
            }
            pendingPrefix?.let { merged.add(it) }
            return merged
        }

        private fun splitLongWord(
            word: String,
            maxLen: Int,
            chunkLimit: Int,
        ): List<String> {
            if (word.length <= maxLen) return listOf(word)

            val result = ArrayList<String>(3)
            var remaining = word
            val hardLimit = (chunkLimit - 1).coerceAtLeast(5)

            while (remaining.length > chunkLimit) {
                val hyphenCut = findInternalHyphenCut(remaining, hardLimit)
                if (hyphenCut != -1) {
                    result.add(remaining.substring(0, hyphenCut))
                    remaining = remaining.substring(hyphenCut)
                    continue
                }

                val partsNeeded = (remaining.length + hardLimit - 1) / hardLimit
                val target = (remaining.length / partsNeeded).coerceIn(4, hardLimit)
                val splitPos = findSyllableSplit(remaining, target, hardLimit)
                result.add(remaining.substring(0, splitPos) + "-")
                remaining = remaining.substring(splitPos)
            }

            if (remaining.isNotEmpty()) {
                result.add(remaining)
            }
            return result
        }

        private fun findInternalHyphenCut(
            s: String,
            limit: Int,
        ): Int {
            val minPos = 3
            val maxPos = minOf(limit, s.length - 3)
            if (maxPos < minPos) return -1

            val target = minOf(s.length / 2, limit)
            var best = -1
            var bestDist = Int.MAX_VALUE
            for (i in minPos..maxPos) {
                if (s[i] == '-' || s[i] == '–') {
                    val dist = abs(i - target)
                    if (dist < bestDist) {
                        bestDist = dist
                        best = i + 1
                    }
                }
            }
            return best
        }

        private fun findSyllableSplit(
            s: String,
            target: Int,
            limit: Int,
        ): Int {
            val minPos = 3
            val maxPos = minOf(limit, s.length - 3)
            if (maxPos < minPos) return target.coerceIn(1, s.length - 1)

            var bestPos = -1
            var bestDist = Int.MAX_VALUE

            for (pos in minPos..maxPos) {
                val next = s[pos]
                if (next in NO_START_CHARS) continue

                val prev = s[pos - 1]
                val prevVowel = prev in VOWELS
                val nextVowel = next in VOWELS

                val goodBoundary =
                    (prevVowel && !nextVowel && next.isLetter()) ||
                        (
                            !prevVowel && prev.isLetter() && !nextVowel && next.isLetter() &&
                                pos >= 2 && s[pos - 2] in VOWELS && prev !in NO_START_CHARS
                        )

                if (goodBoundary) {
                    val dist = abs(pos - target)
                    if (dist < bestDist) {
                        bestDist = dist
                        bestPos = pos
                    }
                }
            }

            return if (bestPos != -1) bestPos else target.coerceIn(minPos, maxPos)
        }

        private fun isSentenceEnd(word: String): Boolean {
            val cleaned = word.trimEnd('»', '"', '\'', ')', ']', '}', ' ', '\u00A0', '—', '–')
            val last = cleaned.lastOrNull() ?: return false
            if (last != '.' && last != '!' && last != '?' && last != '…') return false

            if (last == '.') {
                val core = cleaned.dropLast(1).trimStart('«', '"', '\'', '(', '[', '—', '\u00A0')
                if (core.length == 1 && core[0].isUpperCase()) return false
            }
            return true
        }

        private fun makeToken(
            word: String,
            paragraphIndex: Int,
            charStart: Int,
            charEnd: Int,
            flags: Int,
            isContinuationSplit: Boolean,
            isSplitTail: Boolean,
            config: RsvpConfig,
        ): WordToken {
            var lead = 0
            while (lead < word.length && !word[lead].isLetterOrDigit()) lead++

            var trail = word.length - 1
            while (trail > lead && !word[trail].isLetterOrDigit()) trail--

            val coreLen = if (lead <= trail) (trail - lead + 1) else word.length
            val offset =
                when {
                    coreLen <= 1 -> 0
                    coreLen <= 5 -> 1
                    coreLen <= 9 -> 2
                    coreLen <= 13 -> 3
                    else -> 4
                }
            var orp = (lead + offset).coerceIn(0, word.lastIndex)

            var hasDigits = false
            var upperCount = 0
            var hasInternalUpper = false
            if (lead <= trail) {
                for (i in lead..trail) {
                    val c = word[i]
                    if (c.isDigit()) {
                        hasDigits = true
                    } else if (c.isUpperCase()) {
                        upperCount++
                        if (i > lead && word[i - 1] != '-' && word[i - 1] != '–') {
                            hasInternalUpper = true
                        }
                    }
                }
            }

            val isAbbreviation = hasInternalUpper || (upperCount >= 2 && coreLen <= 5)

            if (isAbbreviation && upperCount * 2 >= coreLen && word[orp].isLowerCase()) {
                if (orp > lead && word[orp - 1].isUpperCase()) {
                    orp--
                } else if (orp < trail && word[orp + 1].isUpperCase()) {
                    orp++
                }
            }

            var mult =
                if (isContinuationSplit) {
                    config.splitPartMultiplier
                } else {
                    val stripped = word.trimEnd('»', '"', '\'', ')', ']', '}', ' ', '\u00A0', '—', '–')
                    val hasTrailingDash = word.endsWith("—") || word.endsWith("–")
                    var base =
                        when (stripped.lastOrNull()) {
                            '.', '!', '?', '…' -> config.sentenceMultiplier
                            ',', ';', ':' -> config.commaMultiplier
                            else -> if (hasTrailingDash) config.commaMultiplier else 1.0f
                        }
                    if (isSplitTail) {
                        base = maxOf(base, config.splitTailMultiplier)
                    }
                    base
                }

            if (isAbbreviation) {
                mult = maxOf(mult, config.acronymMultiplier)
            } else if (hasDigits) {
                mult = maxOf(mult, config.numberMultiplier)
            }

            if (!isContinuationSplit && coreLen > config.lengthBonusThreshold) {
                mult += (coreLen - config.lengthBonusThreshold) * config.lengthBonusPerChar
            }

            return WordToken(word, orp, mult, paragraphIndex, charStart, charEnd, flags)
        }
    }
}
