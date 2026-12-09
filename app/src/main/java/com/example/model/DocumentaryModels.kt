package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

enum class DocumentaryCategory(
    val displayName: String,
    val shortName: String,
    val editorialStyle: String,
    val defaultColorGrade: ColorGradePreset,
    val defaultSoundscape: SoundscapePreset,
    val defaultVisualStyle: HistoricalVisualStyle
) {
    HISTORICAL(
        "Historical Documentary", "Historical",
        "Archival investigative tone with chronological dates, source verification, and period cinematography.",
        ColorGradePreset.ARCHIVAL_AMBER, SoundscapePreset.HISTORICAL_ORCHESTRAL,
        HistoricalVisualStyle.HISTORICAL_CITY_RECONSTRUCTION
    ),
    ISLAMIC_HISTORY(
        "Islamic History", "Islamic History",
        "Scholarly Islamic historiography citing classical chronicles, architectural heritage, and manuscript illumination.",
        ColorGradePreset.ARCHIVAL_AMBER, SoundscapePreset.SACRED_OUD_AMBIENT,
        HistoricalVisualStyle.MANUSCRIPT_STYLE_GRAPHIC
    ),
    BIOGRAPHY(
        "Biography Documentary", "Biography",
        "Character-driven historical portrait balancing primary letters, turning points, and lasting legacy.",
        ColorGradePreset.SEPIA_CHRONICLE, SoundscapePreset.CHAMBER_STRINGS,
        HistoricalVisualStyle.PERIOD_APPROPRIATE_CLOTHING
    ),
    WAR_HISTORY(
        "War History", "War History",
        "Strategic campaign breakdown with animated battlefield geography, logistics, and human consequences.",
        ColorGradePreset.OBSIDIAN_NOIR, SoundscapePreset.TACTICAL_PERCUSSION,
        HistoricalVisualStyle.ANIMATED_GEOGRAPHICAL_MAP
    ),
    ANCIENT_CIVILIZATIONS(
        "Ancient Civilizations", "Ancient Worlds",
        "Sweeping archaeological and historical reconstruction of bronze-age and classical societies.",
        ColorGradePreset.ARCHIVAL_AMBER, SoundscapePreset.HISTORICAL_ORCHESTRAL,
        HistoricalVisualStyle.ANCIENT_ARCHITECTURE
    ),
    ARCHAEOLOGICAL(
        "Archaeological Documentary", "Archaeology",
        "Field excavation methodology, artifact provenance, stratigraphy, and museum presentation.",
        ColorGradePreset.NATURAL_MUSEUM, SoundscapePreset.MYSTERY_DRONE,
        HistoricalVisualStyle.MUSEUM_STYLE_PRESENTATION
    ),
    SCIENCE(
        "Science Documentary", "Science",
        "Evidence-led scientific history tracing breakthroughs, experiments, and paradigm shifts.",
        ColorGradePreset.CINEMA_TEAL_OCHRE, SoundscapePreset.COSMIC_SYNTH,
        HistoricalVisualStyle.TIMELINE_ANIMATION
    ),
    SPACE(
        "Space Documentary", "Space",
        "Astrophysics and exploration narrative with deep-space vistas, orbital mechanics, and mission logs.",
        ColorGradePreset.CINEMA_TEAL_OCHRE, SoundscapePreset.COSMIC_SYNTH,
        HistoricalVisualStyle.CINEMATIC_ENVIRONMENTAL_SHOT
    ),
    NATURE(
        "Nature Documentary", "Nature",
        "Observational natural history cinematography highlighting ecosystems, biodiversity, and geological time.",
        ColorGradePreset.NATURAL_MUSEUM, SoundscapePreset.NATURAL_ETHNO_WIND,
        HistoricalVisualStyle.HISTORICAL_LANDSCAPE
    ),
    MYSTERY(
        "Mystery Documentary", "Mystery",
        "Forensic historical inquiry strictly separating verifiable clues from competing theories and legends.",
        ColorGradePreset.OBSIDIAN_NOIR, SoundscapePreset.MYSTERY_DRONE,
        HistoricalVisualStyle.HISTORICAL_MAP
    ),
    EDUCATIONAL(
        "Educational Documentary", "Educational",
        "Structured academic explainer with clear timelines, definitions, and structured chapter takeaways.",
        ColorGradePreset.NATURAL_MUSEUM, SoundscapePreset.CHAMBER_STRINGS,
        HistoricalVisualStyle.TIMELINE_ANIMATION
    ),
    POLITICAL_HISTORY(
        "Political History", "Political",
        "Diplomatic and constitutional chronicle citing treaties, speeches, and institutional transformations.",
        ColorGradePreset.SEPIA_CHRONICLE, SoundscapePreset.HISTORICAL_ORCHESTRAL,
        HistoricalVisualStyle.HISTORICAL_MAP
    ),
    ARCHITECTURE_HERITAGE(
        "Architecture & Heritage", "Heritage",
        "Structural craftsmanship, urban design, and conservation study of monuments and cultural sites.",
        ColorGradePreset.ARCHIVAL_AMBER, SoundscapePreset.CHAMBER_STRINGS,
        HistoricalVisualStyle.ANCIENT_ARCHITECTURE
    );

    companion object {
        fun fromRaw(raw: String): DocumentaryCategory =
            entries.firstOrNull { it.name == raw } ?: HISTORICAL
    }
}

enum class HistoricalVisualStyle(val displayName: String, val promptDirective: String) {
    HISTORICAL_CITY_RECONSTRUCTION(
        "Historical City Reconstruction",
        "Historically accurate architectural reconstruction of a period cityscape, dramatic volumetric sunlight, painterly documentary realism"
    ),
    ANCIENT_ARCHITECTURE(
        "Ancient Architecture",
        "Monumental period-accurate architectural study showing authentic masonry, arches, and proportions in cinematic lighting"
    ),
    HISTORICAL_LANDSCAPE(
        "Historical Landscape",
        "Wide sweeping period-accurate geographical landscape free of modern structures, atmospheric documentary cinema lens"
    ),
    PERIOD_APPROPRIATE_CLOTHING(
        "Period-Appropriate Clothing",
        "Historically researched period attire, authentic woven textiles and regional silhouettes in natural museum-grade lighting"
    ),
    HISTORICAL_MAP(
        "Historical Map",
        "Detailed antique cartographic map on aged vellum parchment showing historical borders, trade routes, and compass rose"
    ),
    ANIMATED_GEOGRAPHICAL_MAP(
        "Animated Geographical Map",
        "Tactical topographic relief map with illuminated golden expedition routes, borders, and elevated editorial cartography"
    ),
    TIMELINE_ANIMATION(
        "Timeline Animation",
        "Editorial chronological parchment graphic composition with historical milestones, architectural emblems, and gilded dividers"
    ),
    MANUSCRIPT_STYLE_GRAPHIC(
        "Manuscript-Style Graphic",
        "Museum-grade illuminated historical manuscript aesthetic, fine ink linework, gold leaf accents, traditional pigments"
    ),
    MUSEUM_STYLE_PRESENTATION(
        "Museum-Style Presentation",
        "High-resolution museum gallery lighting showcasing authentic period artifacts, inscriptions, and curated archival framing"
    ),
    CINEMATIC_ENVIRONMENTAL_SHOT(
        "Cinematic Environmental Shot",
        "Widescreen anamorphic documentary establishing shot, rich atmospheric depth, authentic era details, subtle film grain"
    );

    companion object {
        fun fromRaw(raw: String): HistoricalVisualStyle =
            entries.firstOrNull { it.name == raw } ?: CINEMATIC_ENVIRONMENTAL_SHOT
    }
}

enum class NarrationPreset(
    val displayName: String,
    val languageTag: String,
    val languageName: String,
    val voiceDirection: String,
    val ttsPitch: Float,
    val ttsSpeechRate: Float,
    val isMale: Boolean = true,
    val preferredVoiceTokens: List<String> = emptyList(),
    val auditionSample: String = ""
) {
    // --- FREE ENGLISH MALE VOICES (CALM, DECENT, SCHOLARLY & DEEP) ---
    CALM_MALE_ENGLISH(
        displayName = "Aarav — Calm & Decent Male (EN)",
        languageTag = "en-IN",
        languageName = "English",
        voiceDirection = "Gentle, composed, and crystal-clear male voice with balanced natural pronunciation.",
        ttsPitch = 0.94f,
        ttsSpeechRate = 0.90f,
        isMale = true,
        preferredVoiceTokens = listOf("en-in-x-end", "en-in-x-ene", "en-us-x-iom", "en-gb-x-gbb"),
        auditionSample = "Across centuries of quiet discovery, human knowledge endured through careful records and timeless architecture."
    ),
    DECENT_BRITISH_MALE(
        displayName = "Arthur — Decent Scholar Male (EN)",
        languageTag = "en-GB",
        languageName = "English",
        voiceDirection = "Polite, refined British documentary gentleman voice with crisp diction and calm authority.",
        ttsPitch = 0.93f,
        ttsSpeechRate = 0.91f,
        isMale = true,
        preferredVoiceTokens = listOf("en-gb-x-gbb", "en-gb-x-gbd", "en-gb-x-rjs", "en-us-x-iom"),
        auditionSample = "Beneath these weathered limestone arches lies a remarkable chronicle verified by primary historical archives."
    ),
    WARM_BARITONE_ENGLISH(
        displayName = "Marcus — Warm Baritone Male (EN)",
        languageTag = "en-US",
        languageName = "English",
        voiceDirection = "Smooth, warm, resonant male voice ideal for long-form immersive storytelling.",
        ttsPitch = 0.87f,
        ttsSpeechRate = 0.88f,
        isMale = true,
        preferredVoiceTokens = listOf("en-us-x-tpd", "en-us-x-iom", "en-au-x-aub", "en-gb-x-gbd"),
        auditionSample = "At dawn, the caravan routes awakened, connecting scholars, merchants, and artisans across three continents."
    ),
    DEEP_MALE(
        displayName = "Deep Male Documentary (EN)",
        languageTag = "en-US",
        languageName = "English",
        voiceDirection = "Authoritative deep baritone documentary narration with measured dramatic pauses.",
        ttsPitch = 0.80f,
        ttsSpeechRate = 0.86f,
        isMale = true,
        preferredVoiceTokens = listOf("en-us-x-tpd", "en-gb-x-gbd", "en-us-x-iom"),
        auditionSample = "History remembers not only empires built in stone, but the enduring ideas that outlived every border."
    ),
    CALM_EDUCATIONAL(
        displayName = "Calm Educational Male (EN)",
        languageTag = "en-GB",
        languageName = "English",
        voiceDirection = "Clear, articulate male academic broadcast voice ideal for complex chronology and learning.",
        ttsPitch = 0.95f,
        ttsSpeechRate = 0.92f,
        isMale = true,
        preferredVoiceTokens = listOf("en-gb-x-gbb", "en-in-x-end", "en-us-x-iom"),
        auditionSample = "Let us examine the chronological evidence step by step, separating verified consensus from disputed accounts."
    ),
    POWERFUL_STORYTELLER(
        displayName = "Powerful Storyteller Male (EN)",
        languageTag = "en-US",
        languageName = "English",
        voiceDirection = "Commanding epic male historical cadence with vivid emotional gravity and rhythm.",
        ttsPitch = 0.84f,
        ttsSpeechRate = 0.88f,
        isMale = true,
        preferredVoiceTokens = listOf("en-us-x-iom", "en-us-x-tpd", "en-gb-x-rjs"),
        auditionSample = "In a single decisive season, the balance of the ancient world shifted forever."
    ),
    DRAMATIC_CINEMATIC(
        displayName = "Dramatic Cinematic Male (EN)",
        languageTag = "en-US",
        languageName = "English",
        voiceDirection = "Suspenseful theatrical male voiceover with deliberate pacing and high-stakes emphasis.",
        ttsPitch = 0.82f,
        ttsSpeechRate = 0.84f,
        isMale = true,
        preferredVoiceTokens = listOf("en-us-x-tpd", "en-gb-x-gbd", "en-au-x-aub"),
        auditionSample = "Behind closed palace doors, a quiet treaty was signed that would reshape the next two centuries."
    ),
    ENGLISH_NARRATION(
        displayName = "English Broadcast Male (EN)",
        languageTag = "en-US",
        languageName = "English",
        voiceDirection = "Balanced international public-broadcasting male English documentary narration.",
        ttsPitch = 0.94f,
        ttsSpeechRate = 0.92f,
        isMale = true,
        preferredVoiceTokens = listOf("en-us-x-iom", "en-in-x-end", "en-gb-x-gbb"),
        auditionSample = "From primary manuscripts to modern archaeology, every detail tells part of a verified human story."
    ),

    // --- FREE HINDI MALE VOICES (CALM, DECENT, SCHOLARLY & DEEP — हिन्दी) ---
    HINDI_CALM_MALE(
        displayName = "Kabir — Calm & Decent Male (हिन्दी)",
        languageTag = "hi-IN",
        languageName = "Hindi",
        voiceDirection = "Shant, sabhya aur spasht purush awaz jo har shabd ka shuddh aur aaramdayak uchcharan karti hai.",
        ttsPitch = 0.95f,
        ttsSpeechRate = 0.89f,
        isMale = true,
        preferredVoiceTokens = listOf("hi-in-x-hid", "hi-in-x-hie", "hi-in-x-cfn", "hi-in"),
        auditionSample = "सदियों के इतिहास में, शांत शोध और प्रमाणित दस्तावेज़ों ने मानव सभ्यता की सच्ची कहानी को जीवित रखा है।"
    ),
    HINDI_DECENT_SCHOLAR(
        displayName = "Raghav — Decent Scholar Male (हिन्दी)",
        languageTag = "hi-IN",
        languageName = "Hindi",
        voiceDirection = "Shikshatmak aur vinamra purush documentary narrator, shuddh Hindi uchcharan ke saath.",
        ttsPitch = 0.98f,
        ttsSpeechRate = 0.92f,
        isMale = true,
        preferredVoiceTokens = listOf("hi-in-x-hie", "hi-in-x-hid", "hi-in"),
        auditionSample = "आइए इस ऐतिहासिक कालखंड के प्रमुख तथ्यों और अभिलेखों को क्रमबद्ध और स्पष्ट रूप से समझते हैं।"
    ),
    HINDI_DEEP_STORYTELLER(
        displayName = "Vikram — Deep Storyteller Male (हिन्दी)",
        languageTag = "hi-IN",
        languageName = "Hindi",
        voiceDirection = "Gambhir, prabhavshali aur ruchi-purn purush kathavachak awaz itihaas aur virasat ke liye.",
        ttsPitch = 0.85f,
        ttsSpeechRate = 0.85f,
        isMale = true,
        preferredVoiceTokens = listOf("hi-in-x-hid", "hi-in-x-hie", "hi-in"),
        auditionSample = "यह उस युग की गाथा है, जब प्राचीन नगरों की वास्तुकला और विद्वानों के ज्ञान ने पूरे विश्व को दिशा दी।"
    ),
    HINDI_NARRATION(
        displayName = "Hindi Documentary Male (हिन्दी)",
        languageTag = "hi-IN",
        languageName = "Hindi",
        voiceDirection = "Authoritative formal male Hindi documentary narration with crisp historical diction.",
        ttsPitch = 0.91f,
        ttsSpeechRate = 0.88f,
        isMale = true,
        preferredVoiceTokens = listOf("hi-in-x-hie", "hi-in-x-hid", "hi-in"),
        auditionSample = "प्राचीन पांडुलिपियों और पुरातत्व प्रमाणों के माध्यम से आज हम अतीत के अनसुने अध्यायों को देखते हैं।"
    ),

    // --- FREE URDU MALE VOICES (SMOOTH, SOOTHING, DEEP MALE & LITERARY — اردو) ---
    URDU_SOOTHING_JALEEL(
        displayName = "Jaleel — Smooth Soothing Male (اردو)",
        languageTag = "ur-PK",
        languageName = "Urdu",
        voiceDirection = "Smooth, warm, deeply soothing Urdu male documentary voice (Jaleel) with gentle calm cadence and crystal-clear classical Nastaliq Urdu pronunciation.",
        ttsPitch = 0.84f,
        ttsSpeechRate = 0.86f,
        isMale = true,
        preferredVoiceTokens = listOf("ur-pk-x-urm", "ur-pk-x-urd", "ur-pk-x-ure", "ur-pk-x-urc", "ur-in-x-urm", "ur-in-x-urd", "ur-pk", "ur-in", "ur-"),
        auditionSample = "السلام علیکم، میں جلیل ہوں۔ تاریخ کے ان مستند ابواب کو ایک پُرسکون، شائستہ اور صاف مردانہ اردو آواز میں سنیے۔"
    ),
    URDU_MALE_JALEEL_DEEP(
        displayName = "Jaleel Male — Deep Baritone (اردو)",
        languageTag = "ur-PK",
        languageName = "Urdu",
        voiceDirection = "Rich, authoritative, unmistakable deep male baritone Urdu voice (Jaleel Male) tailored for grand historical documentaries with flawless classical Urdu diction and natural pauses.",
        ttsPitch = 0.76f,
        ttsSpeechRate = 0.84f,
        isMale = true,
        preferredVoiceTokens = listOf("ur-pk-x-urm", "ur-pk-x-urd", "ur-pk-x-ure", "ur-in-x-urm", "ur-in-x-urd", "ur-pk", "ur-in", "ur-"),
        auditionSample = "خوش آمدید، میں جلیل ہوں۔ آئیے مستند تاریخی شواہد اور فصیح اردو بیان کے ساتھ گزشتہ صدیوں کی عظیم داستان کا مطالعہ کریں۔"
    ),
    URDU_NARRATION(
        displayName = "Urdu Broadcast Male (اردو)",
        languageTag = "ur-PK",
        languageName = "Urdu",
        voiceDirection = "Refined literary male Urdu documentary storytelling with accurate classical pronunciation.",
        ttsPitch = 0.86f,
        ttsSpeechRate = 0.88f,
        isMale = true,
        preferredVoiceTokens = listOf("ur-pk-x-urm", "ur-pk-x-urd", "ur-in-x-urm", "ur-in-x-urd", "ur-pk", "ur-in", "ur-"),
        auditionSample = "تاریخ کے مستند اوراق ہمیں گزشتہ صدیوں کی تہذیب اور علمی ورثے سے روشناس کراتے ہیں۔"
    ),

    // --- ADDITIONAL MULTILINGUAL & FEMALE PRESETS (PRESERVED FOR COMPATIBILITY) ---
    FEMALE_DOCUMENTARY(
        displayName = "Female Documentary Narrator (EN)",
        languageTag = "en-GB",
        languageName = "English",
        voiceDirection = "Warm, poised documentary narrator combining journalistic rigor with clarity.",
        ttsPitch = 1.06f,
        ttsSpeechRate = 0.93f,
        isMale = false,
        preferredVoiceTokens = listOf("en-gb-x-gba", "en-gb-x-gbc", "en-us-x-sfg", "en-in-x-enc"),
        auditionSample = "Through careful preservation and archival research, forgotten voices from history return to light."
    ),
    ARABIC_NARRATION(
        displayName = "Arabic Narration (العربية)",
        languageTag = "ar",
        languageName = "Arabic",
        voiceDirection = "Eloquent Modern Standard Arabic (Fusha) documentary broadcast narration.",
        ttsPitch = 0.90f,
        ttsSpeechRate = 0.88f,
        isMale = true,
        preferredVoiceTokens = listOf("ar-xa-x-ard", "ar-xa-x-arc", "ar-"),
        auditionSample = "في صفحات التاريخ الموثّق، تبقى المعرفة والعمران شاهداً حياً على حضارة الإنسان."
    );

    fun isUrdu(): Boolean = languageTag.startsWith("ur", ignoreCase = true)

    fun isJaleelUrdu(): Boolean = this == URDU_SOOTHING_JALEEL || this == URDU_MALE_JALEEL_DEEP

    /**
     * Realistic documentary speaking speed in words per second calibrated to this voice's speech rate
     * so automated voiceovers never get cut short during video stitching.
     */
    fun spokenWordsPerSecond(): Float = (2.28f * ttsSpeechRate).coerceIn(1.70f, 2.30f)

    companion object {
        fun fromRaw(raw: String): NarrationPreset =
            entries.firstOrNull { it.name == raw } ?: DEEP_MALE

        val englishMalePresets: List<NarrationPreset>
            get() = entries.filter { it.isMale && it.languageName == "English" }

        val hindiMalePresets: List<NarrationPreset>
            get() = entries.filter { it.isMale && it.languageName == "Hindi" }

        val urduMalePresets: List<NarrationPreset>
            get() = entries.filter { it.isMale && it.languageName == "Urdu" }
    }
}

enum class OutputFormat(
    val displayName: String,
    val ratioLabel: String,
    val aspectFloat: Float,
    val exportWidth: Int,
    val exportHeight: Int,
    val ultraHdLabel: String
) {
    YOUTUBE_16_9("YouTube 16:9", "16:9", 16f / 9f, 1280, 720, "4K 3840×2160"),
    SHORTS_9_16("Shorts 9:16", "9:16", 9f / 16f, 720, 1280, "4K 2160×3840"),
    SQUARE_1_1("Square 1:1", "1:1", 1f, 1024, 1024, "4K 2160×2160");

    companion object {
        fun fromRaw(raw: String): OutputFormat =
            entries.firstOrNull { it.name == raw } ?: YOUTUBE_16_9
    }
}

enum class ColorGradePreset(val displayName: String, val matrixValues: FloatArray) {
    ARCHIVAL_AMBER(
        "Archival Amber",
        floatArrayOf(
            1.08f, 0.04f, 0.00f, 0f, 8f,
            0.02f, 1.02f, 0.00f, 0f, 2f,
            0.00f, 0.00f, 0.86f, 0f, -6f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    CINEMA_TEAL_OCHRE(
        "Cinema Teal & Ochre",
        floatArrayOf(
            1.04f, 0.02f, -0.02f, 0f, 4f,
            0.00f, 1.02f, 0.04f, 0f, 0f,
            -0.02f, 0.06f, 1.08f, 0f, 4f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    SEPIA_CHRONICLE(
        "Sepia Chronicle",
        floatArrayOf(
            0.95f, 0.25f, 0.08f, 0f, 6f,
            0.14f, 0.82f, 0.06f, 0f, 2f,
            0.06f, 0.14f, 0.65f, 0f, -4f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    OBSIDIAN_NOIR(
        "Obsidian Noir",
        floatArrayOf(
            0.85f, 0.10f, 0.05f, 0f, -10f,
            0.08f, 0.88f, 0.06f, 0f, -10f,
            0.05f, 0.10f, 0.92f, 0f, -6f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    NATURAL_MUSEUM(
        "Natural Museum",
        floatArrayOf(
            1.02f, 0f, 0f, 0f, 2f,
            0f, 1.02f, 0f, 0f, 2f,
            0f, 0f, 1.02f, 0f, 2f,
            0f, 0f, 0f, 1f, 0f
        )
    );

    companion object {
        fun fromRaw(raw: String): ColorGradePreset =
            entries.firstOrNull { it.name == raw } ?: ARCHIVAL_AMBER
    }
}

enum class SoundscapePreset(val displayName: String, val baseFreqHz: Double, val harmonicFreqHz: Double) {
    HISTORICAL_ORCHESTRAL("Historical Orchestral Strings", 110.0, 164.81),
    SACRED_OUD_AMBIENT("Heritage Oud & Warm Drone", 123.47, 185.00),
    CHAMBER_STRINGS("Archival Chamber Strings", 130.81, 196.00),
    TACTICAL_PERCUSSION("Dramatic Low Pulse", 82.41, 123.47),
    COSMIC_SYNTH("Deep Space & Science Pad", 98.00, 146.83),
    MYSTERY_DRONE("Investigative Noir Drone", 92.50, 138.59),
    NATURAL_ETHNO_WIND("Atmospheric Wind & Horizon", 146.83, 220.00);

    companion object {
        fun fromRaw(raw: String): SoundscapePreset =
            entries.firstOrNull { it.name == raw } ?: HISTORICAL_ORCHESTRAL
    }
}

enum class ProductionStage(val label: String, val stepNumber: Int) {
    RESEARCH("Historical Research & Fact-Check", 1),
    SCRIPT("Documentary Script & Chronology", 2),
    STORYBOARD("Scene-by-Scene Storyboard", 3),
    NARRATION("Multilingual Narration & Pronunciation", 4),
    VISUAL_GENERATION("Historical Visual Generation", 5),
    EDITING("Automatic Editing & Overlays", 6),
    SOUND_DESIGN("Score & Sound Design", 7),
    SUBTITLES("Subtitle Synchronization", 8),
    QUALITY_CONTROL("Documentary Quality Control Audit", 9),
    FINAL_ASSEMBLY("Final Project Assembly & Cloud Save", 10)
}

data class ProductionProgress(
    val active: Boolean = false,
    val currentStage: ProductionStage = ProductionStage.RESEARCH,
    val detailMessage: String = "",
    val progressFraction: Float = 0f,
    val completedStages: Set<ProductionStage> = emptySet(),
    val errorMessage: String? = null
)

data class DocumentarySource(
    val title: String = "",
    val authorOrOrigin: String = "",
    val year: String = "",
    val reliability: String = "Primary / Scholarly",
    val url: String = ""
) {
    fun toMap(): Map<String, Any> = mapOf(
        "title" to title.take(200),
        "authorOrOrigin" to authorOrOrigin.take(160),
        "year" to year.take(40),
        "reliability" to reliability.take(80),
        "url" to url.take(300)
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): DocumentarySource = DocumentarySource(
            title = map["title"] as? String ?: "",
            authorOrOrigin = map["authorOrOrigin"] as? String ?: "",
            year = map["year"] as? String ?: "",
            reliability = map["reliability"] as? String ?: "Scholarly",
            url = map["url"] as? String ?: ""
        )
    }
}

data class TimelineMilestone(
    val dateLabel: String = "",
    val title: String = "",
    val location: String = "",
    val summary: String = ""
) {
    fun toMap(): Map<String, Any> = mapOf(
        "dateLabel" to dateLabel.take(60),
        "title" to title.take(160),
        "location" to location.take(120),
        "summary" to summary.take(320)
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): TimelineMilestone = TimelineMilestone(
            dateLabel = map["dateLabel"] as? String ?: "",
            title = map["title"] as? String ?: "",
            location = map["location"] as? String ?: "",
            summary = map["summary"] as? String ?: ""
        )
    }
}

data class QualityCheckItem(
    val category: String = "",
    val status: String = "PASS", // PASS, WARNING, FLAGGED
    val detail: String = ""
) {
    fun toMap(): Map<String, Any> = mapOf(
        "category" to category.take(100),
        "status" to status.take(20),
        "detail" to detail.take(400)
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): QualityCheckItem = QualityCheckItem(
            category = map["category"] as? String ?: "",
            status = map["status"] as? String ?: "PASS",
            detail = map["detail"] as? String ?: ""
        )
    }
}

data class ReferenceAttachment(
    val id: String,
    val name: String,
    val mimeType: String,
    val uriString: String,
    val extractedText: String? = null,
    val sizeBytes: Long = 0L
)

val DEFAULT_DOCUMENTARY_CHAPTERS = listOf(
    "1. Cinematic Opening",
    "2. Historical Background",
    "3. Main Characters & Locations",
    "4. Chronological Events",
    "5. Major Developments",
    "6. Consequences & Historical Significance",
    "7. Conclusion",
    "8. Sources & Credits"
)

@Keep
@IgnoreExtraProperties
data class DocumentaryProject(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val topic: String = "",
    val category: String = DocumentaryCategory.HISTORICAL.name,
    val narrationPreset: String = NarrationPreset.DEEP_MALE.name,
    val durationMinutes: Int = 10,
    val outputFormat: String = OutputFormat.YOUTUBE_16_9.name,
    val ultraHdEnabled: Boolean = true,
    val colorGrade: String = ColorGradePreset.ARCHIVAL_AMBER.name,
    val soundscape: String = SoundscapePreset.HISTORICAL_ORCHESTRAL.name,
    val status: String = "DRAFT",
    val logline: String = "",
    val historicalPeriod: String = "",
    val userTranscript: String = "",
    val chapters: List<String> = DEFAULT_DOCUMENTARY_CHAPTERS,
    val researchSummary: String = "",
    val establishedFacts: List<String> = emptyList(),
    val disputedAccounts: List<String> = emptyList(),
    val pronunciationGuide: List<String> = emptyList(),
    val sources: List<Map<String, Any?>> = emptyList(),
    val timelineEvents: List<Map<String, Any?>> = emptyList(),
    val qcScore: Int = 0,
    val qcSummary: String = "",
    val qcChecks: List<Map<String, Any?>> = emptyList(),
    val sceneCount: Int = 0,
    val exportedVideoPath: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun categoryEnum(): DocumentaryCategory = DocumentaryCategory.fromRaw(category)
    fun narrationEnum(): NarrationPreset = NarrationPreset.fromRaw(narrationPreset)
    fun outputFormatEnum(): OutputFormat = OutputFormat.fromRaw(outputFormat)
    fun colorGradeEnum(): ColorGradePreset = ColorGradePreset.fromRaw(colorGrade)
    fun soundscapeEnum(): SoundscapePreset = SoundscapePreset.fromRaw(soundscape)
    fun parsedSources(): List<DocumentarySource> = sources.map { DocumentarySource.fromMap(it) }
    fun parsedTimeline(): List<TimelineMilestone> = timelineEvents.map { TimelineMilestone.fromMap(it) }
    fun parsedQcChecks(): List<QualityCheckItem> = qcChecks.map { QualityCheckItem.fromMap(it) }
}

enum class TransitionMode(val displayName: String) {
    CROSSFADE("Smooth Crossfade"),
    DIP_TO_BLACK("Dip to Black"),
    KEN_BURNS_PUSH("Cinematic Push Glide"),
    MAP_WIPE("Directional Map Wipe"),
    IRIS_DISSOLVE("Soft Dissolve");

    companion object {
        fun fromRaw(raw: String): TransitionMode {
            val token = raw.substringBefore("|").trim().uppercase()
            return entries.firstOrNull { it.name == token } ?: CROSSFADE
        }
    }
}

enum class CameraMotion(val displayName: String) {
    ZOOM_IN("Slow Zoom In"),
    ZOOM_OUT("Slow Pull Back"),
    PAN_LEFT("Pan Left"),
    PAN_RIGHT("Pan Right"),
    DRIFT_UP("Tilt / Drift Up"),
    STATIC_FOCUS("Gentle Breathing Focus");

    companion object {
        fun fromRaw(raw: String, fallbackIndex: Int = 0): CameraMotion {
            val parts = raw.split("|")
            val token = when {
                parts.size >= 2 -> parts[1].trim().uppercase()
                else -> raw.trim().uppercase()
            }
            return entries.firstOrNull { it.name == token }
                ?: entries[fallbackIndex.coerceAtLeast(0) % entries.size]
        }
    }
}

enum class EditingEffect(
    val displayName: String,
    val shortName: String,
    val description: String
) {
    NONE("Clean Cinema", "Clean", "Pure master image with subtle natural depth"),
    CINEMA_BARS("2.39:1 Letterbox", "Letterbox", "Widescreen theatrical anamorphic letterbox bars"),
    FILM_GRAIN("35mm Film Grain", "35mm Grain", "Organic archival celluloid grain & soft warm halation"),
    GOLDEN_GLOW("Golden Light Leak", "Light Leak", "Warm directional amber sun-flare glow along edges"),
    DEEP_VIGNETTE("Dramatic Vignette", "Vignette", "Theatrical corner spotlight darkening"),
    DREAMY_BLOOM("Soft Glow Bloom", "Soft Bloom", "Luminous atmospheric cinema highlight lift"),
    ARCHIVAL_FRAME("Archival Matte", "Archival", "Curated vintage matte border & subtle dust flecks"),
    HOLO_GRID("Futuristic HUD", "HUD Scan", "Precision modern telemetry reticle & cyan scanlines");

    companion object {
        fun fromRaw(raw: String): EditingEffect {
            val parts = raw.split("|")
            val token = when {
                parts.size >= 3 -> parts[2].trim().uppercase()
                parts.size == 1 -> raw.trim().uppercase()
                else -> ""
            }
            return entries.firstOrNull { it.name == token } ?: NONE
        }
    }
}

@Keep
@IgnoreExtraProperties
data class DocumentaryScene(
    @DocumentId val id: String = "",
    val userId: String = "",
    val docId: String = "",
    val orderIndex: Int = 0,
    val chapterTitle: String = "",
    val sceneTitle: String = "",
    val visualStyle: String = HistoricalVisualStyle.CINEMATIC_ENVIRONMENTAL_SHOT.name,
    val narrationText: String = "",
    val visualPrompt: String = "",
    val durationSeconds: Int = 15,
    val reconstructionLabeled: Boolean = true,
    val factStatus: String = "ESTABLISHED", // ESTABLISHED, DISPUTED, RECONSTRUCTION
    val dateLabel: String = "",
    val locationLabel: String = "",
    val keyFigures: String = "",
    val subtitleCue: String = "",
    val soundCue: String = "",
    val transitionStyle: String = "CROSSFADE|ZOOM_IN",
    val citationRef: String = "",
    val disputedNote: String = "",
    val localImagePath: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun visualStyleEnum(): HistoricalVisualStyle = HistoricalVisualStyle.fromRaw(visualStyle)
    fun transitionMode(): TransitionMode = TransitionMode.fromRaw(transitionStyle)
    fun cameraMotion(): CameraMotion = CameraMotion.fromRaw(transitionStyle, orderIndex)
    fun editingEffect(): EditingEffect = EditingEffect.fromRaw(transitionStyle)

    companion object {
        fun encodeTransitionAndMotion(
            transition: TransitionMode,
            motion: CameraMotion,
            effect: EditingEffect = EditingEffect.NONE
        ): String = if (effect == EditingEffect.NONE) {
            "${transition.name}|${motion.name}"
        } else {
            "${transition.name}|${motion.name}|${effect.name}".take(60)
        }
    }
}
