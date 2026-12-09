package com.example.media

import com.example.model.NarrationPreset

/**
 * Pure-Kotlin pronunciation and cadence normalizer for Hindi and English documentary narration.
 * Cleans markup/citations, expands documentary abbreviations accurately, applies custom
 * pronunciation hints, and splits text into smooth sentence chunks for natural breathing pauses.
 */
object NarrationPronunciationNormalizer {

    private val MARKDOWN_REGEX = Regex("[*_`~#]+")
    private val BRACKET_CITATION_REGEX = Regex("\\[[0-9,\\s\\-–]+\\]")
    private val MULTISPACE_REGEX = Regex("\\s+")
    private val SENTENCE_SPLIT_REGEX = Regex("(?<=[.!?।॥۔؟])\\s+|\\n+")

    fun normalizeForSpeech(
        rawText: String,
        preset: NarrationPreset,
        pronunciationGuide: List<String> = emptyList()
    ): String {
        if (rawText.isBlank()) return ""

        var text = rawText
            .replace(BRACKET_CITATION_REGEX, "")
            .replace(MARKDOWN_REGEX, "")
            .replace("—", ", ")
            .replace("–", ", ")
            .replace(";", ", ")
            .replace("...", ". ")
            .replace("…", ". ")
            .replace("“", "\"")
            .replace("”", "\"")
            .replace("’", "'")

        val isHindi = preset.languageTag.startsWith("hi", ignoreCase = true)
        val isUrdu = preset.languageTag.startsWith("ur", ignoreCase = true)

        text = when {
            isHindi -> normalizeHindiTerms(text)
            isUrdu -> normalizeUrduTerms(text)
            else -> normalizeEnglishTerms(text)
        }

        // Apply optional project-level pronunciation guide pairs like "Al-Khwarizmi: al-KWAH-riz-mee"
        // Only apply when phonetic hint is clean Latin/Devanagari words (avoid IPA slashes that confuse TTS)
        pronunciationGuide.forEach { entry ->
            val parts = entry.split(":", "—", "–", "=").map { it.trim() }
            if (parts.size >= 2) {
                val term = parts[0]
                val hint = parts[1].substringBefore("(").trim()
                val looksCleanForTts = term.length >= 4 &&
                    hint.length in 3..40 &&
                    !hint.contains("/") &&
                    !hint.contains("ˈ") &&
                    !hint.contains("ə") &&
                    !hint.contains("ː")
                if (looksCleanForTts && text.contains(term, ignoreCase = false)) {
                    // Only substitute uppercase acronyms or clearly tricky proper nouns if hint isn't all caps
                    if (term.all { it.isUpperCase() || it == '-' }) {
                        text = text.replace(term, hint)
                    }
                }
            }
        }

        // Clean stray brackets/slashes so TTS never reads "bracket" or "slash"
        text = text
            .replace("(", ", ")
            .replace(")", ", ")
            .replace("/", " ")
            .replace(" | ", ", ")
            .replace(Regex(",\\s*,"), ",")
            .replace(MULTISPACE_REGEX, " ")
            .trim()

        return text
    }

    /**
     * Splits normalized narration into smooth, breath-sized sentences (max ~190 chars each)
     * so TTS pronounces every word clearly without rushing or clipping long paragraphs.
     */
    fun splitIntoSmoothSentences(
        rawText: String,
        preset: NarrationPreset,
        pronunciationGuide: List<String> = emptyList()
    ): List<String> {
        val normalized = normalizeForSpeech(rawText, preset, pronunciationGuide)
        if (normalized.isBlank()) return emptyList()

        val initial = normalized.split(SENTENCE_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val chunks = mutableListOf<String>()
        for (sentence in initial) {
            if (sentence.length <= 190) {
                chunks.add(sentence)
            } else {
                // Sub-split extra-long sentences cleanly at commas (Latin & Urdu) so breathing stays calm and smooth
                val clauses = sentence.split(Regex("(?<=[,،])\\s+"))
                var buffer = StringBuilder()
                for (clause in clauses) {
                    if (buffer.isNotEmpty() && buffer.length + clause.length + 1 > 175) {
                        chunks.add(buffer.toString().trim())
                        buffer = StringBuilder()
                    }
                    if (buffer.isNotEmpty()) buffer.append(' ')
                    buffer.append(clause)
                }
                if (buffer.isNotEmpty()) {
                    chunks.add(buffer.toString().trim())
                }
            }
        }
        return chunks
    }

    private fun normalizeEnglishTerms(input: String): String {
        var t = input
        // Documentary historical era markers & abbreviations
        t = t.replace(Regex("\\bB\\.C\\.E\\.?", RegexOption.IGNORE_CASE), "Before Common Era")
        t = t.replace(Regex("\\bBCE\\b"), "Before Common Era")
        t = t.replace(Regex("\\bC\\.E\\.?", RegexOption.IGNORE_CASE), "Common Era")
        t = t.replace(Regex("\\b(\\d+)\\s*CE\\b"), "$1 Common Era")
        t = t.replace(Regex("\\b(\\d+)\\s*BC\\b"), "$1 B C")
        t = t.replace(Regex("\\b(\\d+)\\s*AD\\b"), "$1 A D")
        t = t.replace(Regex("\\bAD\\s*(\\d+)\\b"), "A D $1")
        t = t.replace(Regex("\\bca\\.\\s*(\\d+)", RegexOption.IGNORE_CASE), "circa $1")
        t = t.replace(Regex("\\bc\\.\\s*(\\d+)", RegexOption.IGNORE_CASE), "circa $1")
        t = t.replace(Regex("\\bDr\\."), "Doctor")
        t = t.replace(Regex("\\bProf\\."), "Professor")
        t = t.replace(Regex("\\bSt\\."), "Saint")
        t = t.replace(Regex("\\bMt\\."), "Mount")
        t = t.replace(Regex("\\bvs\\.", RegexOption.IGNORE_CASE), "versus")
        t = t.replace(Regex("\\be\\.g\\.", RegexOption.IGNORE_CASE), "for example")
        t = t.replace(Regex("\\bi\\.e\\.", RegexOption.IGNORE_CASE), "that is")
        t = t.replace(Regex("\\b(\\d+)\\s*km\\b", RegexOption.IGNORE_CASE), "$1 kilometers")
        t = t.replace(Regex("\\b(\\d+)\\s*m\\b"), "$1 meters")
        t = t.replace(Regex("\\b(\\d+)\\s*%"), "$1 percent")
        t = t.replace("&", " and ")

        // Monarch Roman numerals (e.g., "King Louis XIV", "Henry VIII", "Charles V")
        val romanMap = mapOf(
            "II" to "the Second",
            "III" to "the Third",
            "IV" to "the Fourth",
            "V" to "the Fifth",
            "VI" to "the Sixth",
            "VII" to "the Seventh",
            "VIII" to "the Eighth",
            "IX" to "the Ninth",
            "X" to "the Tenth",
            "XI" to "the Eleventh",
            "XII" to "the Twelfth",
            "XIV" to "the Fourteenth",
            "XVI" to "the Sixteenth"
        )
        t = Regex("\\b(King|Queen|Emperor|Pope|Sultan|Caliph|Henry|Louis|Charles|Edward|George|Philip|Alexander|Constantine|Ptolemy)\\s+(II|III|IV|V|VI|VII|VIII|IX|X|XI|XII|XIV|XVI)\\b")
            .replace(t) { match ->
                val name = match.groupValues[1]
                val numeral = match.groupValues[2]
                "$name ${romanMap[numeral] ?: numeral}"
            }

        return t
    }

    private fun normalizeHindiTerms(input: String): String {
        var t = input
        // Common Hindi documentary era markers & abbreviations
        t = t.replace("ई.पू.", "ईसा पूर्व")
        t = t.replace("ई. पू.", "ईसा पूर्व")
        t = t.replace(Regex("\\bBCE\\b", RegexOption.IGNORE_CASE), "ईसा पूर्व")
        t = t.replace(Regex("\\bBC\\b", RegexOption.IGNORE_CASE), "ईसा पूर्व")
        t = t.replace(Regex("\\bCE\\b", RegexOption.IGNORE_CASE), "ईस्वी")
        t = t.replace(Regex("\\bAD\\b", RegexOption.IGNORE_CASE), "ईस्वी")
        t = t.replace("ई.", "ईस्वी ")
        t = t.replace("डॉ.", "डॉक्टर ")
        t = t.replace("प्रो.", "प्रोफेसर ")
        t = t.replace("कि.मी.", "किलोमीटर")
        t = t.replace(Regex("\\b(\\d+)\\s*km\\b", RegexOption.IGNORE_CASE), "$1 किलोमीटर")
        t = t.replace(Regex("(\\d+)\\s*%"), "$1 प्रतिशत")
        t = t.replace("&", " और ")
        // Ensure Devanagari sentence terminator has trailing space for clean breathing pause
        t = t.replace(Regex("।(\\S)"), "। $1")
        return t
    }

    private fun normalizeUrduTerms(input: String): String {
        var t = input
        // Common Urdu historical markers, titles, and units for smooth natural pronunciation
        t = t.replace(Regex("\\bB\\.C\\.E\\.?", RegexOption.IGNORE_CASE), "قبل مسیح")
        t = t.replace(Regex("\\bBCE\\b", RegexOption.IGNORE_CASE), "قبل مسیح")
        t = t.replace(Regex("\\bBC\\b", RegexOption.IGNORE_CASE), "قبل مسیح")
        t = t.replace(Regex("\\bC\\.E\\.?", RegexOption.IGNORE_CASE), "عیسوی")
        t = t.replace(Regex("\\bCE\\b", RegexOption.IGNORE_CASE), "عیسوی")
        t = t.replace(Regex("\\bAD\\b", RegexOption.IGNORE_CASE), "عیسوی")
        t = t.replace("ق۔م۔", "قبل مسیح")
        t = t.replace("ق.م.", "قبل مسیح")
        t = t.replace(Regex("\\bDr\\.", RegexOption.IGNORE_CASE), "ڈاکٹر ")
        t = t.replace(Regex("\\bProf\\.", RegexOption.IGNORE_CASE), "پروفیسر ")
        t = t.replace(Regex("\\b(\\d+)\\s*km\\b", RegexOption.IGNORE_CASE), "$1 کلومیٹر")
        t = t.replace(Regex("(\\d+)\\s*%"), "$1 فیصد")
        t = t.replace("&", " اور ")
        // Ensure Urdu full stop and question mark always have clean spacing for soothing pauses
        t = t.replace(Regex("۔(\\S)"), "۔ $1")
        t = t.replace(Regex("؟(\\S)"), "؟ $1")
        t = t.replace(Regex("،(\\S)"), "، $1")
        return t
    }
}
