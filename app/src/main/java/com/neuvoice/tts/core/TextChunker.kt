package com.neuvoice.tts.core

/**
 * Splits arbitrary text into conservative sentence-sized chunks so each NeuTTS synthesis call
 * stays well below the 30-second per-call audio limit.
 */
object TextChunker {
    const val DEFAULT_MAX_LATIN_CHARS = 200
    const val DEFAULT_MAX_CJK_CHARS = 60

    private val SENTENCE_ENDERS = setOf('.', '!', '?', ';', ':', '。', '！', '？', '；', '：')
    private val CLAUSE_ENDERS = setOf(',', '，', '、', '—', '–')
    private val CLOSING_PUNCT = setOf('"', '\'', ')', ']', '}', '”', '’', '」', '』', '）', '】')

    fun chunk(
        text: String,
        language: String? = null,
        maxLatinChars: Int = DEFAULT_MAX_LATIN_CHARS,
        maxCjkChars: Int = DEFAULT_MAX_CJK_CHARS
    ): List<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()

        val limit = maxCharsFor(trimmed, language, maxLatinChars, maxCjkChars)
        if (trimmed.length <= limit && !trimmed.contains('\n')) {
            return listOf(trimmed)
        }

        val paragraphs = trimmed.split(Regex("\\r?\\n+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val result = mutableListOf<String>()
        for (paragraph in paragraphs) {
            val paraLimit = maxCharsFor(paragraph, language, maxLatinChars, maxCjkChars)
            if (paragraph.length <= paraLimit) {
                result.add(paragraph)
            } else {
                val pieces = splitByDelimiters(paragraph, SENTENCE_ENDERS)
                result.addAll(packPieces(pieces, paraLimit, CLAUSE_ENDERS))
            }
        }
        return startFirstChunkEarly(result)
    }

    /**
     * Lowers time-to-first-audio on long text: if the first chunk packs several sentences, emit
     * only its first sentence first; if it is a single long sentence packed from several clauses,
     * emit only its first clause first. The remainder keeps its original order right after it.
     * Short single-chunk texts never reach here, and sentences are never cut in half.
     */
    private fun startFirstChunkEarly(chunks: List<String>): List<String> {
        if (chunks.size < 2) return chunks
        val first = chunks[0]

        var head: String? = null
        val sentences = splitByDelimiters(first, SENTENCE_ENDERS)
        if (sentences.size > 1) {
            head = sentences[0]
        } else if (!endsSentence(first)) {
            // Only a fragment of an over-long sentence (split at clause boundaries) is broken
            // down further; a complete sentence that simply starts a longer text stays whole.
            val clauses = splitByDelimiters(first, CLAUSE_ENDERS)
            if (clauses.size > 1) head = clauses[0]
        }
        if (head == null) return chunks

        val headTrimmed = head.trim()
        if (headTrimmed.isEmpty() || headTrimmed.length >= first.length) return chunks
        val rest = first.substring(headTrimmed.length).trim()
        if (rest.isEmpty()) return chunks

        val out = ArrayList<String>(chunks.size + 1)
        out.add(headTrimmed)
        out.add(rest)
        for (i in 1 until chunks.size) out.add(chunks[i])
        return out
    }

    /**
     * Splits an already-chunked piece into smaller parts (used when NeuTTS refuses a chunk as too
     * long or returns cut_short). Returns a single-element list if it cannot be split further.
     */
    fun splitFurther(chunk: String): List<String> {
        val trimmed = chunk.trim()
        if (trimmed.length <= 1) return if (trimmed.isEmpty()) emptyList() else listOf(trimmed)

        val targetMax = maxOf(1, (trimmed.length + 1) / 2)

        // Try sentence boundaries first.
        val bySentence = splitByDelimiters(trimmed, SENTENCE_ENDERS)
        if (bySentence.size > 1) {
            return balanceParts(bySentence, targetMax)
        }

        // Try clause/comma boundaries next.
        val byClause = splitByDelimiters(trimmed, CLAUSE_ENDERS)
        if (byClause.size > 1) {
            return balanceParts(byClause, targetMax)
        }

        // Try whitespace near the midpoint.
        val mid = trimmed.length / 2
        val leftSpace = trimmed.lastIndexOf(' ', startIndex = mid)
        val rightSpace = trimmed.indexOf(' ', startIndex = mid)
        val splitAt = when {
            leftSpace > 0 && rightSpace > 0 ->
                if (mid - leftSpace <= rightSpace - mid) leftSpace else rightSpace
            leftSpace > 0 -> leftSpace
            rightSpace > 0 -> rightSpace
            else -> -1
        }
        if (splitAt > 0) {
            val left = trimmed.substring(0, splitAt).trim()
            val right = trimmed.substring(splitAt + 1).trim()
            if (left.isNotEmpty() && right.isNotEmpty()) {
                return listOf(left, right)
            }
        }

        // Hard midpoint split as final fallback.
        val left = trimmed.substring(0, mid).trim()
        val right = trimmed.substring(mid).trim()
        return listOfNotNull(left.ifEmpty { null }, right.ifEmpty { null })
    }

    private fun balanceParts(parts: List<String>, targetMax: Int): List<String> {
        val out = mutableListOf<String>()
        val current = StringBuilder()
        for (part in parts) {
            val sep = if (current.isEmpty() || endsWithCjk(current) || startsWithCjk(part)) "" else " "
            if (current.isNotEmpty() && current.length + sep.length + part.length > targetMax) {
                out.add(current.toString().trim())
                current.clear()
            }
            if (current.isNotEmpty()) current.append(sep)
            current.append(part)
        }
        if (current.isNotEmpty()) {
            out.add(current.toString().trim())
        }
        return if (out.size >= 2) out else parts
    }

    private fun maxCharsFor(text: String, language: String?, maxLatin: Int, maxCjk: Int): Int {
        if (LanguageMap.isCjkLanguage(language)) return maxCjk
        if (text.isEmpty()) return maxLatin
        var cjkCount = 0
        for (ch in text) {
            if (isCjkChar(ch)) cjkCount++
        }
        return if (cjkCount * 4 >= text.length) maxCjk else maxLatin
    }

    private fun packPieces(pieces: List<String>, maxChars: Int, fallbackDelims: Set<Char>): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()

        fun flush() {
            val s = current.toString().trim()
            if (s.isNotEmpty()) result.add(s)
            current.clear()
        }

        for (piece in pieces) {
            val p = piece.trim()
            if (p.isEmpty()) continue

            if (p.length > maxChars) {
                flush()
                val clauses = splitByDelimiters(p, fallbackDelims)
                if (clauses.size > 1) {
                    result.addAll(packByWords(clauses, maxChars))
                } else {
                    result.addAll(splitByWordsOrHard(p, maxChars))
                }
                continue
            }

            if (current.isEmpty()) {
                current.append(p)
            } else {
                val sep = if (endsWithCjk(current) || startsWithCjk(p)) "" else " "
                if (current.length + sep.length + p.length <= maxChars) {
                    current.append(sep).append(p)
                } else {
                    flush()
                    current.append(p)
                }
            }
        }
        flush()
        return result
    }

    private fun packByWords(clauses: List<String>, maxChars: Int): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()

        fun flush() {
            val s = current.toString().trim()
            if (s.isNotEmpty()) result.add(s)
            current.clear()
        }

        for (clause in clauses) {
            val c = clause.trim()
            if (c.isEmpty()) continue
            if (c.length > maxChars) {
                flush()
                result.addAll(splitByWordsOrHard(c, maxChars))
                continue
            }
            if (current.isEmpty()) {
                current.append(c)
            } else {
                val sep = if (endsWithCjk(current) || startsWithCjk(c)) "" else " "
                if (current.length + sep.length + c.length <= maxChars) {
                    current.append(sep).append(c)
                } else {
                    flush()
                    current.append(c)
                }
            }
        }
        flush()
        return result
    }

    private fun splitByWordsOrHard(text: String, maxChars: Int): List<String> {
        val trimmed = text.trim()
        if (trimmed.length <= maxChars) return listOf(trimmed)

        val words = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size <= 1) {
            return hardSplit(trimmed, maxChars)
        }

        val result = mutableListOf<String>()
        val current = StringBuilder()
        for (word in words) {
            if (word.length > maxChars) {
                if (current.isNotEmpty()) {
                    result.add(current.toString())
                    current.clear()
                }
                result.addAll(hardSplit(word, maxChars))
                continue
            }
            if (current.isEmpty()) {
                current.append(word)
            } else if (current.length + 1 + word.length <= maxChars) {
                current.append(' ').append(word)
            } else {
                result.add(current.toString())
                current.clear()
                current.append(word)
            }
        }
        if (current.isNotEmpty()) {
            result.add(current.toString())
        }
        return result
    }

    private fun hardSplit(text: String, maxChars: Int): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < text.length) {
            val end = minOf(i + maxChars, text.length)
            out.add(text.substring(i, end))
            i = end
        }
        return out
    }

    private fun splitByDelimiters(text: String, delimiters: Set<Char>): List<String> {
        val out = mutableListOf<String>()
        val buf = StringBuilder()
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            buf.append(ch)
            if (ch in delimiters) {
                // Keep repeated sentence enders (e.g., "?!", "...") and closing quotes attached.
                var j = i + 1
                while (j < text.length && (text[j] in delimiters || text[j] in CLOSING_PUNCT)) {
                    buf.append(text[j])
                    j++
                }
                // Avoid splitting decimal numbers like "3.14" or times like "12:30".
                val isInlineNumberPunct =
                    (ch == '.' || ch == ':' || ch == ',') &&
                        i > 0 && text[i - 1].isDigit() &&
                        j < text.length && text[j].isDigit()
                if (!isInlineNumberPunct) {
                    val piece = buf.toString().trim()
                    if (piece.isNotEmpty()) out.add(piece)
                    buf.clear()
                }
                i = j
            } else {
                i++
            }
        }
        val tail = buf.toString().trim()
        if (tail.isNotEmpty()) out.add(tail)
        return out
    }

    private fun isCjkChar(ch: Char): Boolean {
        val code = ch.code
        return code in 0x3040..0x30FF || // Hiragana, Katakana
            code in 0x3400..0x4DBF ||    // CJK Ext A
            code in 0x4E00..0x9FFF ||    // CJK Unified Ideographs
            code in 0xAC00..0xD7AF       // Hangul Syllables
    }

    private fun endsSentence(chunk: String): Boolean {
        var i = chunk.length - 1
        while (i >= 0 && chunk[i] in CLOSING_PUNCT) i--
        return i >= 0 && chunk[i] in SENTENCE_ENDERS
    }

    private fun endsWithCjk(sb: CharSequence): Boolean =
        sb.isNotEmpty() && isCjkChar(sb[sb.length - 1])

    private fun startsWithCjk(s: CharSequence): Boolean =
        s.isNotEmpty() && isCjkChar(s[0])
}
