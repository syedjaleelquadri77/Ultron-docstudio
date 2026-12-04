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
    val ttsSpeechRate: Float
) {
    DEEP_MALE(
        "Deep Male Documentary", "en-US", "English",
        "Authoritative deep baritone documentary narration with measured dramatic pauses.",
        0.76f, 0.88f
    ),
    POWERFUL_STORYTELLER(
        "Powerful Historical Storyteller", "en-US", "English",
        "Commanding epic historical cadence with vivid emotional gravity and rhythm.",
        0.84f, 0.90f
    ),
    CALM_EDUCATIONAL(
        "Calm Educational Narrator", "en-GB", "English",
        "Clear, articulate academic broadcast voice ideal for complex chronology and learning.",
        0.98f, 0.94f
    ),
    DRAMATIC_CINEMATIC(
        "Dramatic Cinematic Narrator", "en-US", "English",
        "Suspenseful theatrical voiceover with deliberate pacing and high-stakes emphasis.",
        0.80f, 0.84f
    ),
    FEMALE_DOCUMENTARY(
        "Female Documentary Narrator", "en-GB", "English",
        "Warm, poised documentary narrator combining journalistic rigor with clarity.",
        1.14f, 0.93f
    ),
    ARABIC_NARRATION(
        "Arabic Narration (العربية)", "ar", "Arabic",
        "Eloquent Modern Standard Arabic (Fusha) documentary broadcast narration.",
        0.90f, 0.88f
    ),
    URDU_NARRATION(
        "Urdu Narration (اردو)", "ur", "Urdu",
        "Refined literary Urdu documentary storytelling with accurate classical pronunciation.",
        0.92f, 0.88f
    ),
    HINDI_NARRATION(
        "Hindi Narration (हिन्दी)", "hi", "Hindi",
        "Authoritative formal Hindi documentary narration with crisp historical diction.",
        0.94f, 0.90f
    ),
    ENGLISH_NARRATION(
        "English Broadcast", "en-US", "English",
        "Balanced international public-broadcasting English documentary narration.",
        0.95f, 0.94f
    );

    companion object {
        fun fromRaw(raw: String): NarrationPreset =
            entries.firstOrNull { it.name == raw } ?: DEEP_MALE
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
            val token = if ("|" in raw) raw.substringAfter("|").trim().uppercase() else raw.trim().uppercase()
            return entries.firstOrNull { it.name == token }
                ?: entries[fallbackIndex.coerceAtLeast(0) % entries.size]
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

    companion object {
        fun encodeTransitionAndMotion(transition: TransitionMode, motion: CameraMotion): String =
            "${transition.name}|${motion.name}"
    }
}
