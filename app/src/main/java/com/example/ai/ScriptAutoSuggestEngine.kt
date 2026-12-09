package com.example.ai

import com.example.model.ColorGradePreset
import com.example.model.DEFAULT_DOCUMENTARY_CHAPTERS
import com.example.model.DocumentaryCategory
import com.example.model.NarrationPreset
import com.example.model.OutputFormat
import com.example.model.SoundscapePreset
import com.example.model.TransitionMode
import java.util.Locale
import kotlin.math.ceil

/**
 * Complete set of production settings recommended from a user's documentary script or topic.
 */
data class ScriptProductionSuggestion(
    val suggestedTopic: String = "",
    val category: DocumentaryCategory = DocumentaryCategory.HISTORICAL,
    val narrationPreset: NarrationPreset = NarrationPreset.CALM_MALE_ENGLISH,
    val durationMinutes: Int = 10,
    val recommendedFrameCount: Int = 16,
    val outputFormat: OutputFormat = OutputFormat.YOUTUBE_16_9,
    val colorGrade: ColorGradePreset = ColorGradePreset.ARCHIVAL_AMBER,
    val soundscape: SoundscapePreset = SoundscapePreset.HISTORICAL_ORCHESTRAL,
    val preferredTransition: TransitionMode = TransitionMode.CROSSFADE,
    val suggestedChapters: List<String> = DEFAULT_DOCUMENTARY_CHAPTERS,
    val detectedLanguage: String = "English",
    val wordCount: Int = 0,
    val reasoning: String = "",
    val fromAi: Boolean = false
)

/**
 * Pure-Kotlin instant script analyzer that immediately suggests language, calm/decent male voice,
 * documentary category, runtime, frame count, aspect ratio, color LUT, soundscape, transition style,
 * and chapter structure whenever a user writes or pastes a script — before or alongside Gemini AI deep analysis.
 */
object ScriptAutoSuggestEngine {

    private val DEVANAGARI_REGEX = Regex("[\\u0900-\\u097F]")
    private val ARABIC_SCRIPT_REGEX = Regex("[\\u0600-\\u06FF]")
    private val URDU_SPECIFIC_REGEX = Regex("[\\u0679\\u0688\\u0691\\u06BA\\u06BE\\u06C1\\u06D2\\u067E\\u0686\\u06AF]")
    private val CHAPTER_BRACKET_REGEX = Regex("^\\s*\\[([^\\]]{3,80})]\\s*.*$")
    private val CHAPTER_HEADING_REGEX = Regex("^\\s*(?:chapter|part|act|scene|अध्याय|भाग|باب|حصہ)\\s*\\d*\\s*[:\\-–.]\\s*(.{3,80})$", RegexOption.IGNORE_CASE)

    private val HINGLISH_MARKERS = setOf(
        "itihaas", "itihas", "kahani", "duniya", "samrajya", "raja", "sultan", "yudh", "yuddh",
        "bharat", "hindustan", "doston", "aaj", "hum", "jaante", "jante", "kaise", "kyun", "kyon",
        "sadi", "shatabdi", "khalifa", "mughal", "prashasan", "sabhyata", "rahasya", "vigyan", "safar"
    )

    private val ROMAN_URDU_MARKERS = setOf(
        "urdu", "tarikh", "tareekh", "dastan", "dastaan", "khilafat", "tehzeeb", "ilm", "mazhab",
        "dunya", "waqia", "waqiat", "badshah", "saltanat", "qissa", "safar", "mutala", "bayan",
        "azeem", "ulama", "ulema", "zindagi", "shama", "muqaddas", "hikmat", "meeras", "meeraas",
        "dour", "daur", "qaum", "shahadat", "dastoor", "farman", "shahi", "khandan", "daryaft", "hukumat"
    )

    fun analyzeInstant(topic: String, script: String): ScriptProductionSuggestion? {
        val combined = listOf(topic.trim(), script.trim()).filter { it.isNotBlank() }.joinToString("\n")
        if (combined.length < 12) return null

        val lower = combined.lowercase(Locale.US)
        val scriptTrimmed = script.trim()
        val scriptWords = scriptTrimmed.split(Regex("\\s+")).count { it.isNotBlank() }

        // 1. Detect script language accurately (Devanagari Hindi, Urdu, Arabic, Hinglish, English)
        val devanagariChars = DEVANAGARI_REGEX.findAll(combined).count()
        val arabicChars = ARABIC_SCRIPT_REGEX.findAll(combined).count()
        val urduSpecific = URDU_SPECIFIC_REGEX.findAll(combined).count()
        val hinglishHits = HINGLISH_MARKERS.count { marker ->
            Regex("\\b$marker\\b").containsMatchIn(lower)
        }
        val romanUrduHits = ROMAN_URDU_MARKERS.count { marker ->
            Regex("\\b$marker\\b").containsMatchIn(lower)
        }

        val detectedLanguage = when {
            devanagariChars >= 8 -> "Hindi"
            arabicChars >= 8 && urduSpecific >= 2 -> "Urdu"
            arabicChars >= 8 -> "Arabic"
            (romanUrduHits >= 2 && romanUrduHits > hinglishHits) || (romanUrduHits >= 3 && romanUrduHits >= hinglishHits) -> "Urdu"
            hinglishHits >= 3 -> "Hindi"
            else -> "English"
        }

        // 2. Detect Documentary Category from English + Hindi + Urdu/Arabic domain vocabulary
        val category = detectCategory(lower, combined)

        // 3. Detect narrative tone (dramatic / educational / calm storytelling)
        val isDramatic = listOf(
            "battle", "war", "siege", "conquest", "fall of", "collapse", "mystery", "secret", "betrayal", "tragedy",
            "युद्ध", "लड़ाई", "संघर्ष", "पतन", "रहस्य", "विनाश", "क्रांति", "आक्रमण"
        ).any { it in lower || it in combined }

        val isScholarly = listOf(
            "research", "evidence", "manuscript", "archive", "chronicle", "professor", "study", "analysis", "explain", "science",
            "शोध", "प्रमाण", "अभिलेख", "पांडुलिपि", "विज्ञान", "अध्ययन", "तथ्य", "विश्लेषण"
        ).any { it in lower || it in combined }

        // 4. Pick best free male voice matching script language & tone
        val narrationPreset = when (detectedLanguage) {
            "Hindi" -> when {
                isDramatic -> NarrationPreset.HINDI_DEEP_STORYTELLER
                isScholarly -> NarrationPreset.HINDI_DECENT_SCHOLAR
                else -> NarrationPreset.HINDI_CALM_MALE
            }
            "Urdu" -> NarrationPreset.URDU_SOOTHING_JALEEL
            "Arabic" -> NarrationPreset.ARABIC_NARRATION
            else -> when {
                isDramatic && category in listOf(DocumentaryCategory.WAR_HISTORY, DocumentaryCategory.MYSTERY) ->
                    NarrationPreset.DRAMATIC_CINEMATIC
                isDramatic -> NarrationPreset.POWERFUL_STORYTELLER
                isScholarly || category in listOf(DocumentaryCategory.EDUCATIONAL, DocumentaryCategory.SCIENCE, DocumentaryCategory.ARCHAEOLOGICAL) ->
                    NarrationPreset.DECENT_BRITISH_MALE
                category == DocumentaryCategory.BIOGRAPHY || category == DocumentaryCategory.NATURE ->
                    NarrationPreset.WARM_BARITONE_ENGLISH
                else -> NarrationPreset.CALM_MALE_ENGLISH
            }
        }

        // 5. Compute realistic target duration & frame count from script length (at ~130 WPM calm documentary pace)
        val estimatedSeconds = if (scriptWords >= 25) {
            (scriptWords / 2.15f).toInt().coerceAtLeast(30)
        } else {
            // Topic-only or very brief note: check if user explicitly wrote "10 min" / "15 minute" / "shorts"
            extractExplicitDurationMinutes(lower)?.times(60) ?: 600 // default 10m documentary
        }
        val explicitMins = extractExplicitDurationMinutes(lower)
        val durationMinutes = when {
            explicitMins != null -> explicitMins.coerceIn(1, 60)
            scriptWords >= 25 -> ceil(estimatedSeconds / 60.0).toInt().coerceIn(1, 60)
            else -> 10
        }

        // 6. Pick output format (Shorts 9:16 for crisp <=90s scripts or explicit reels/shorts keywords; else 16:9 YouTube)
        val wantsShorts = listOf("shorts", "reel", "reels", "tiktok", "vertical", "9:16", "60 second", "1 minute")
            .any { it in lower }
        val wantsSquare = listOf("square", "1:1", "instagram post").any { it in lower }
        val outputFormat = when {
            wantsShorts || (scriptWords in 25..190 && explicitMins == null) -> OutputFormat.SHORTS_9_16
            wantsSquare -> OutputFormat.SQUARE_1_1
            else -> OutputFormat.YOUTUBE_16_9
        }

        // 7. Compute optimal unique frame count matching runtime & script length
        val plan = DocumentaryAiService.computeTargetStoryboardPlan(durationMinutes, scriptTrimmed)
        val recommendedFrameCount = if (outputFormat == OutputFormat.SHORTS_9_16 && durationMinutes <= 2) {
            6
        } else {
            plan.frameCount
        }

        // 8. Pick color grade, soundscape, and smooth transition matching category & mood
        val colorGrade = category.defaultColorGrade
        val soundscape = category.defaultSoundscape
        val preferredTransition = when (category) {
            DocumentaryCategory.WAR_HISTORY, DocumentaryCategory.POLITICAL_HISTORY -> TransitionMode.MAP_WIPE
            DocumentaryCategory.MYSTERY -> TransitionMode.DIP_TO_BLACK
            DocumentaryCategory.ARCHITECTURE_HERITAGE, DocumentaryCategory.ANCIENT_CIVILIZATIONS, DocumentaryCategory.SPACE ->
                TransitionMode.KEN_BURNS_PUSH
            DocumentaryCategory.ISLAMIC_HISTORY, DocumentaryCategory.BIOGRAPHY -> TransitionMode.IRIS_DISSOLVE
            else -> TransitionMode.CROSSFADE
        }

        // 9. Extract chapters directly from script headings if available, else keep structured arc
        val extractedChapters = extractChaptersFromScript(scriptTrimmed)
        val suggestedChapters = if (extractedChapters.size >= 3) {
            extractedChapters.take(12)
        } else {
            DEFAULT_DOCUMENTARY_CHAPTERS
        }

        // 10. Suggest a clean topic if topic box is empty and script was pasted
        val suggestedTopic = if (topic.isBlank() && scriptTrimmed.isNotBlank()) {
            scriptTrimmed.lineSequence()
                .map { it.replace(Regex("^\\[[^\\]]+]\\s*"), "").trim() }
                .firstOrNull { it.length >= 12 }
                ?.take(120)
                .orEmpty()
        } else {
            topic.trim()
        }

        val reason = buildString {
            append("Detected $detectedLanguage")
            if (scriptWords >= 25) append(" ($scriptWords words ≈ ${durationMinutes}m)")
            append(" • ${category.shortName} • ${narrationPreset.displayName.substringBefore(" —")} voice • ${outputFormat.ratioLabel}")
        }

        return ScriptProductionSuggestion(
            suggestedTopic = suggestedTopic,
            category = category,
            narrationPreset = narrationPreset,
            durationMinutes = durationMinutes,
            recommendedFrameCount = recommendedFrameCount,
            outputFormat = outputFormat,
            colorGrade = colorGrade,
            soundscape = soundscape,
            preferredTransition = preferredTransition,
            suggestedChapters = suggestedChapters,
            detectedLanguage = detectedLanguage,
            wordCount = scriptWords,
            reasoning = reason,
            fromAi = false
        )
    }

    private fun extractExplicitDurationMinutes(lower: String): Int? {
        val m = Regex("\\b(\\d{1,2})\\s*(?:min|mins|minute|minutes|मिनट)\\b").find(lower)
        return m?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..120 }
    }

    private fun extractChaptersFromScript(script: String): List<String> {
        if (script.isBlank()) return emptyList()
        val found = mutableListOf<String>()
        script.lineSequence().forEach { line ->
            val bracketMatch = CHAPTER_BRACKET_REGEX.matchEntire(line)
            val headingMatch = CHAPTER_HEADING_REGEX.matchEntire(line)
            val label = (bracketMatch?.groupValues?.getOrNull(1) ?: headingMatch?.groupValues?.getOrNull(1))
                ?.trim()
                ?.take(100)
            if (!label.isNullOrBlank() && found.none { it.equals(label, ignoreCase = true) }) {
                found.add(label)
            }
        }
        return found.mapIndexed { idx, title ->
            if (title.firstOrNull()?.isDigit() == true) title else "${idx + 1}. $title"
        }
    }

    private fun detectCategory(lower: String, raw: String): DocumentaryCategory {
        val scores = mutableMapOf<DocumentaryCategory, Int>()
        fun score(cat: DocumentaryCategory, keywords: List<String>) {
            val hits = keywords.count { kw -> kw in lower || kw in raw }
            if (hits > 0) scores[cat] = (scores[cat] ?: 0) + hits
        }

        score(
            DocumentaryCategory.ISLAMIC_HISTORY,
            listOf(
                "islam", "islamic", "caliph", "caliphate", "abbasid", "umayyad", "ottoman", "andalus", "cordoba",
                "baghdad", "bayt al-hikma", "house of wisdom", "mecca", "medina", "quran", "mosque", "sultan",
                "mughal", "saladin", "khwarizmi", "ibn sina", "ibn khaldun", "khilafat",
                "इस्लाम", "इस्लामिक", "खिलाफत", "मक्का", "मदीना", "बगदाद", "उस्मानिया", "मुगल", "सुल्तान", "मस्जिद", "अरब",
                "اسلام", "اسلامی", "خلافت", "بغداد", "بیت الحکمت", "تاریخ", "عثمانیہ", "سلطان", "مسجد"
            )
        )
        score(
            DocumentaryCategory.WAR_HISTORY,
            listOf(
                "battle", "war", "army", "siege", "military", "invasion", "conquest", "soldier", "world war", "campaign",
                "legion", "frontline", "artillery", "navy", "panipat", "waterloo", "stalingrad",
                "युद्ध", "लड़ाई", "सेना", "आक्रमण", "विजय", "सैनिक", "विश्व युद्ध", "पानीपत", "मोर्चा"
            )
        )
        score(
            DocumentaryCategory.ANCIENT_CIVILIZATIONS,
            listOf(
                "ancient", "egypt", "pharaoh", "mesopotamia", "sumer", "babylon", "indus", "harappa", "mohenjo",
                "roman", "rome", "greece", "sparta", "athens", "maya", "inca", "aztec", "persia", "alexandria", "maurya", "gupta",
                "प्राचीन", "सभ्यता", "मिस्र", "हड़प्पा", "सिंधु", "रोम", "यूनान", "मौर्य", "गुप्त", "मेसोपोटामिया"
            )
        )
        score(
            DocumentaryCategory.ARCHAEOLOGICAL,
            listOf(
                "archaeolog", "excavation", "artifact", "ruins", "tomb", "fossil", "inscription", "relic", "dig site",
                "पुरातत्व", "खुदाई", "अवशेष", "शिलालेख", "मकबरा", "खंडहर"
            )
        )
        score(
            DocumentaryCategory.SPACE,
            listOf(
                "space", "nasa", "isro", "apollo", "mars", "moon", "galaxy", "black hole", "cosmos", "astronaut",
                "planet", "telescope", "orbit", "universe", "voyager",
                "अंतरिक्ष", "ब्रह्मांड", "चांद", "मंगल", "ग्रह", "इसरो", "नासा", "आकाशगंगा", "ब्लैक होल"
            )
        )
        score(
            DocumentaryCategory.SCIENCE,
            listOf(
                "science", "scientific", "physics", "quantum", "dna", "medicine", "vaccine", "invention", "laboratory",
                "experiment", "discovery", "electricity", "mathematics", "evolution", "chemistry",
                "विज्ञान", "वैज्ञानिक", "खोज", "आविष्कार", "प्रयोग", "भौतिकी", "चिकित्सा", "गणित"
            )
        )
        score(
            DocumentaryCategory.NATURE,
            listOf(
                "nature", "wildlife", "forest", "amazon", "ocean", "glacier", "himalaya", "ecosystem", "species",
                "river", "desert", "volcano", "climate", "animal", "migration",
                "प्रकृति", "वन्यजीव", "जंगल", "महासागर", "हिमालय", "नदी", "पर्यावरण", "ज्वालामुखी"
            )
        )
        score(
            DocumentaryCategory.MYSTERY,
            listOf(
                "mystery", "unsolved", "vanished", "disappear", "enigma", "secret", "atlantis", "bermuda", "coded",
                "cipher", "lost city", "conspiracy", "unknown",
                "रहस्य", "अनसुलझा", "गायब", "गुप्त", "खोया हुआ", "पहेली"
            )
        )
        score(
            DocumentaryCategory.BIOGRAPHY,
            listOf(
                "biography", "life of", "born in", "childhood", "legacy of", "portrait of", "memoir", "story of",
                "scientist", "leader", "philosopher", "poet", "emperor", "queen",
                "जीवनी", "जीवन गाथा", "जन्म", "बचपन", "कहानी", "व्यक्तित्व", "विरासत"
            )
        )
        score(
            DocumentaryCategory.POLITICAL_HISTORY,
            listOf(
                "constitution", "treaty", "parliament", "democracy", "independence", "revolution", "republic",
                "diplomacy", "cold war", "partition", "empire politics", "geopolitics",
                "संविधान", "आजादी", "स्वतंत्रता", "क्रांति", "लोकतंत्र", "राजनीति", "संधि", "विभाजन"
            )
        )
        score(
            DocumentaryCategory.ARCHITECTURE_HERITAGE,
            listOf(
                "architecture", "monument", "cathedral", "taj mahal", "dome", "palace", "fort", "temple", "pyramid",
                "heritage", "engineering", "stonework", "minaret", "citadel",
                "वास्तुकला", "स्मारक", "ताजमहल", "किला", "मंदिर", "गुंबद", "विरासत", "धरोहर", "महल"
            )
        )
        score(
            DocumentaryCategory.EDUCATIONAL,
            listOf(
                "explained", "how did", "why did", "guide to", "course", "lesson", "economics", "finance", "history of",
                "समझिए", "कैसे बना", "क्यों हुआ", "पाठ", "अर्थव्यवस्था", "शिक्षा"
            )
        )

        return scores.maxByOrNull { it.value }?.key ?: DocumentaryCategory.HISTORICAL
    }
}
