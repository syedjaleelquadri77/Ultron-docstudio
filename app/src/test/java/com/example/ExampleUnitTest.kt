package com.example

import com.example.ai.DocumentaryAiService
import com.example.ai.ScriptAutoSuggestEngine
import com.example.media.DocumentaryExportEngine
import com.example.media.NarrationPronunciationNormalizer
import com.example.media.NarrationTrackMuxer
import com.example.media.SceneImageEditSpec
import com.example.media.SceneImageEditorEngine
import com.example.media.SceneImageFilter
import com.example.media.TtsMaleVoiceSelector
import com.example.media.VideoStitchOptions
import com.example.model.CameraMotion
import com.example.model.ColorGradePreset
import com.example.model.DocumentaryCategory
import com.example.model.DocumentaryProject
import com.example.model.DocumentaryScene
import com.example.model.HistoricalVisualStyle
import com.example.model.NarrationPreset
import com.example.model.OutputFormat
import com.example.model.SoundscapePreset
import com.example.model.TransitionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun buildSrtContent_producesValidMonotonicTimecodes() {
        val scenes = listOf(
            DocumentaryScene(
                orderIndex = 0,
                sceneTitle = "Opening",
                narrationText = "In the ninth century, Baghdad became a beacon of scholarship.",
                subtitleCue = "In the ninth century, Baghdad became a beacon of scholarship.",
                durationSeconds = 12
            ),
            DocumentaryScene(
                orderIndex = 1,
                sceneTitle = "Translation Movement",
                narrationText = "Scholars translated Greek, Persian, and Sanskrit manuscripts.",
                subtitleCue = "Scholars translated Greek, Persian, and Sanskrit manuscripts.",
                durationSeconds = 15
            )
        )

        val srt = DocumentaryExportEngine.buildSrtContent(scenes)
        assertTrue(srt.contains("00:00:03,000 --> 00:00:15,000"))
        assertTrue(srt.contains("00:00:15,000 --> 00:00:30,000"))
        assertTrue(srt.contains("Baghdad became a beacon"))
    }

    @Test
    fun buildScreenplayMarkdown_includesReconstructionAndCitations() {
        val project = DocumentaryProject(
            title = "The House of Wisdom",
            historicalPeriod = "9th Century CE",
            category = DocumentaryCategory.ISLAMIC_HISTORY.name,
            narrationPreset = NarrationPreset.ARABIC_NARRATION.name,
            establishedFacts = listOf("Al-Khwarizmi worked in Baghdad."),
            disputedAccounts = listOf("Exact architectural layout remains debated."),
            sources = listOf(
                mapOf(
                    "title" to "The House of Wisdom",
                    "authorOrOrigin" to "Jonathan Lyons",
                    "year" to "2009",
                    "reliability" to "Academic"
                )
            )
        )
        val scenes = listOf(
            DocumentaryScene(
                orderIndex = 0,
                chapterTitle = "1. Cinematic Opening",
                sceneTitle = "Dawn on the Tigris",
                narrationText = "Dawn breaks over the Tigris.",
                reconstructionLabeled = true,
                citationRef = "Lyons (2009)"
            )
        )

        val md = DocumentaryExportEngine.buildScreenplayMarkdown(project, scenes)
        assertTrue(md.contains("# The House of Wisdom"))
        assertTrue(md.contains("AI Historical Reconstruction"))
        assertTrue(md.contains("[DISPUTED] Exact architectural layout remains debated."))
        assertTrue(md.contains("Jonathan Lyons"))
    }

    @Test
    fun enumSafeFallbacks_handleUnknownSchemaValuesGracefully() {
        assertEquals(DocumentaryCategory.HISTORICAL, DocumentaryCategory.fromRaw("UNKNOWN_CAT"))
        assertEquals(NarrationPreset.DEEP_MALE, NarrationPreset.fromRaw("UNKNOWN_VOICE"))
        assertEquals(OutputFormat.YOUTUBE_16_9, OutputFormat.fromRaw("UNKNOWN_FMT"))
        assertEquals(ColorGradePreset.ARCHIVAL_AMBER, ColorGradePreset.fromRaw("UNKNOWN_LUT"))
        assertEquals(SoundscapePreset.HISTORICAL_ORCHESTRAL, SoundscapePreset.fromRaw("UNKNOWN_SOUND"))
        assertEquals(
            HistoricalVisualStyle.CINEMATIC_ENVIRONMENTAL_SHOT,
            HistoricalVisualStyle.fromRaw("UNKNOWN_STYLE")
        )
    }

    @Test
    fun transitionAndCameraMotion_roundTripWithinFirestoreLimit() {
        val encoded = DocumentaryScene.encodeTransitionAndMotion(
            TransitionMode.MAP_WIPE,
            CameraMotion.PAN_RIGHT
        )
        assertTrue(encoded.length <= 60)
        val scene = DocumentaryScene(orderIndex = 2, transitionStyle = encoded)
        assertEquals(TransitionMode.MAP_WIPE, scene.transitionMode())
        assertEquals(CameraMotion.PAN_RIGHT, scene.cameraMotion())
    }

    @Test
    fun enforceUniqueStoryboardFrames_deduplicatesConsecutivePromptsStylesAndMotions() {
        val duplicatePrompt = "Marble courtyard of Baghdad library filled with brass astrolabes and parchment scrolls"
        val scenes = listOf(
            DocumentaryScene(
                orderIndex = 0,
                sceneTitle = "Courtyard Opening",
                visualStyle = HistoricalVisualStyle.ANCIENT_ARCHITECTURE.name,
                visualPrompt = duplicatePrompt,
                narrationText = "In early ninth-century Baghdad, scholars gathered around astronomical instruments.",
                locationLabel = "Baghdad",
                dateLabel = "820 CE",
                transitionStyle = DocumentaryScene.encodeTransitionAndMotion(TransitionMode.CROSSFADE, CameraMotion.ZOOM_IN)
            ),
            DocumentaryScene(
                orderIndex = 1,
                sceneTitle = "Translation Hall",
                visualStyle = HistoricalVisualStyle.ANCIENT_ARCHITECTURE.name,
                visualPrompt = duplicatePrompt,
                narrationText = "Across the river, translators studied Syriac and Greek treatises by oil lamp.",
                locationLabel = "Tigris Quarter",
                dateLabel = "825 CE",
                transitionStyle = DocumentaryScene.encodeTransitionAndMotion(TransitionMode.CROSSFADE, CameraMotion.ZOOM_IN)
            )
        )

        val cleaned = DocumentaryAiService.enforceUniqueStoryboardFrames(
            scenes = scenes,
            historicalPeriod = "9th Century CE",
            preferredTransition = null
        )

        assertEquals(2, cleaned.size)
        assertNotEquals(cleaned[0].visualStyle, cleaned[1].visualStyle)
        assertNotEquals(cleaned[0].cameraMotion(), cleaned[1].cameraMotion())
        assertNotEquals(cleaned[0].transitionMode(), cleaned[1].transitionMode())
        assertNotEquals(cleaned[0].visualPrompt, cleaned[1].visualPrompt)
        assertTrue(cleaned[1].visualPrompt.contains("Translation Hall"))
    }

    @Test
    fun sceneImageEditorEngine_buildsValidColorMatrixAndDimensions() {
        val identity = SceneImageEditorEngine.buildColorMatrixValues(SceneImageEditSpec())
        assertEquals(20, identity.size)
        assertEquals(1f, identity[0], 0.001f)
        assertEquals(1f, identity[6], 0.001f)
        assertEquals(1f, identity[12], 0.001f)
        assertEquals(1f, identity[18], 0.001f)

        val editedSpec = SceneImageEditSpec(
            filter = SceneImageFilter.ARCHIVAL_SEPIA,
            brightness = 0.1f,
            contrast = 1.2f,
            saturation = 0.85f,
            warmth = 0.15f,
            rotationDegrees = 90
        )
        assertTrue(editedSpec.hasAnyEdits())
        val graded = SceneImageEditorEngine.buildColorMatrixValues(editedSpec)
        assertEquals(20, graded.size)
        assertTrue(graded.all { it.isFinite() })
        assertEquals(1280 to 720, SceneImageEditorEngine.targetDimensionsFor(OutputFormat.YOUTUBE_16_9))
        assertEquals(720 to 1280, SceneImageEditorEngine.targetDimensionsFor(OutputFormat.SHORTS_9_16))
        assertEquals(1080 to 1080, SceneImageEditorEngine.targetDimensionsFor(OutputFormat.SQUARE_1_1))
    }

    @Test
    fun pronunciationNormalizer_expandsEnglishAndHindiTermsCleanly() {
        val rawEnglish = "In **323 BCE** [1], King Louis XIV & Dr. Sharma marched 45 km (ca. 1660 CE). Smooth narration continues!"
        val normalizedEnglish = NarrationPronunciationNormalizer.normalizeForSpeech(
            rawEnglish,
            NarrationPreset.CALM_MALE_ENGLISH
        )
        assertTrue(normalizedEnglish.contains("323 Before Common Era"))
        assertTrue(normalizedEnglish.contains("Louis the Fourteenth"))
        assertTrue(normalizedEnglish.contains("Doctor Sharma"))
        assertTrue(normalizedEnglish.contains("45 kilometers"))
        assertTrue(normalizedEnglish.contains("circa 1660 Common Era"))
        assertTrue(!normalizedEnglish.contains("**") && !normalizedEnglish.contains("[1]"))

        val englishChunks = NarrationPronunciationNormalizer.splitIntoSmoothSentences(
            rawEnglish,
            NarrationPreset.CALM_MALE_ENGLISH
        )
        assertEquals(2, englishChunks.size)

        val rawHindi = "322 ई.पू. में डॉ. वर्मा ने 120 कि.मी. की यात्रा की।इतिहास में 100% सटीकता महत्वपूर्ण है।"
        val normalizedHindi = NarrationPronunciationNormalizer.normalizeForSpeech(
            rawHindi,
            NarrationPreset.HINDI_CALM_MALE
        )
        assertTrue(normalizedHindi.contains("ईसा पूर्व"))
        assertTrue(normalizedHindi.contains("डॉक्टर"))
        assertTrue(normalizedHindi.contains("किलोमीटर"))
        assertTrue(normalizedHindi.contains("100 प्रतिशत"))

        val hindiChunks = NarrationPronunciationNormalizer.splitIntoSmoothSentences(
            rawHindi,
            NarrationPreset.HINDI_CALM_MALE
        )
        assertEquals(2, hindiChunks.size)
    }

    @Test
    fun maleVoiceSelector_prefersGenuineFreeMaleVoicesInHindiAndEnglish() {
        val hindiMaleScore = TtsMaleVoiceSelector.scoreVoiceNameForPreset(
            voiceNameRaw = "hi-in-x-hid-local",
            voiceCountryRaw = "IN",
            quality = 400,
            requiresNetwork = false,
            preset = NarrationPreset.HINDI_CALM_MALE
        )
        val hindiFemaleScore = TtsMaleVoiceSelector.scoreVoiceNameForPreset(
            voiceNameRaw = "hi-in-x-hia-local",
            voiceCountryRaw = "IN",
            quality = 400,
            requiresNetwork = false,
            preset = NarrationPreset.HINDI_CALM_MALE
        )
        assertTrue("Expected Hindi male voice to outrank female voice", hindiMaleScore > hindiFemaleScore + 150)

        val englishCalmMaleScore = TtsMaleVoiceSelector.scoreVoiceNameForPreset(
            voiceNameRaw = "en-in-x-end-local",
            voiceCountryRaw = "IN",
            quality = 400,
            requiresNetwork = false,
            preset = NarrationPreset.CALM_MALE_ENGLISH
        )
        val englishFemaleScore = TtsMaleVoiceSelector.scoreVoiceNameForPreset(
            voiceNameRaw = "en-in-x-ena-local",
            voiceCountryRaw = "IN",
            quality = 400,
            requiresNetwork = false,
            preset = NarrationPreset.CALM_MALE_ENGLISH
        )
        assertTrue("Expected English male voice to outrank female voice", englishCalmMaleScore > englishFemaleScore + 150)

        val britishMaleScore = TtsMaleVoiceSelector.scoreVoiceNameForPreset(
            voiceNameRaw = "en-gb-x-gbb-local",
            voiceCountryRaw = "GB",
            quality = 400,
            requiresNetwork = false,
            preset = NarrationPreset.DECENT_BRITISH_MALE
        )
        val britishFemaleScore = TtsMaleVoiceSelector.scoreVoiceNameForPreset(
            voiceNameRaw = "en-gb-x-gba-local",
            voiceCountryRaw = "GB",
            quality = 400,
            requiresNetwork = false,
            preset = NarrationPreset.DECENT_BRITISH_MALE
        )
        assertTrue("Expected British male voice to outrank female voice", britishMaleScore > britishFemaleScore + 150)
        assertTrue(NarrationPreset.englishMalePresets.all { it.isMale })
        assertTrue(NarrationPreset.hindiMalePresets.all { it.isMale })
    }

    @Test
    fun estimateTotalDurationSeconds_respectsIntroOutroAndSceneDurations() {
        val scenes = listOf(
            DocumentaryScene(orderIndex = 0, durationSeconds = 10),
            DocumentaryScene(orderIndex = 1, durationSeconds = 14)
        )
        assertEquals(
            30,
            DocumentaryExportEngine.estimateTotalDurationSeconds(
                scenes,
                VideoStitchOptions(includeIntroSlate = true, includeOutroCredits = true)
            )
        )
        assertEquals(
            24,
            DocumentaryExportEngine.estimateTotalDurationSeconds(
                scenes,
                VideoStitchOptions(includeIntroSlate = false, includeOutroCredits = false)
            )
        )
        assertEquals(0, DocumentaryExportEngine.estimateTotalDurationSeconds(emptyList()))
    }

    @Test
    fun fullLengthDocumentaries_preserve10And15MinuteRuntimesWithout3MinCap() {
        val plan10 = DocumentaryAiService.computeTargetStoryboardPlan(durationMinutes = 10)
        assertEquals(16, plan10.frameCount)
        assertTrue("10m plan should target ~37s/frame", plan10.targetSecondsPerFrame in 35..40)
        assertTrue("10m plan should target >=75 words/frame", plan10.targetWordsPerFrame >= 75)

        val plan15 = DocumentaryAiService.computeTargetStoryboardPlan(durationMinutes = 15)
        assertEquals(20, plan15.frameCount)
        assertEquals(45, plan15.targetSecondsPerFrame)

        // 16 frames x 38s = 608s (> 10 minutes) + 6s intro/outro = 614s (NOT capped at 180s!)
        val tenMinScenes = List(16) { idx -> DocumentaryScene(orderIndex = idx, durationSeconds = 38) }
        val totalTenMinSec = DocumentaryExportEngine.estimateTotalDurationSeconds(tenMinScenes)
        assertEquals(614, totalTenMinSec)

        // 20 frames x 45s = 900s (15 minutes) + 6s intro/outro = 906s
        val fifteenMinScenes = List(20) { idx -> DocumentaryScene(orderIndex = idx, durationSeconds = 45) }
        val totalFifteenMinSec = DocumentaryExportEngine.estimateTotalDurationSeconds(fifteenMinScenes)
        assertEquals(906, totalFifteenMinSec)

        assertEquals(24, DocumentaryExportEngine.selectAdaptiveFps(120))
        assertEquals(15, DocumentaryExportEngine.selectAdaptiveFps(600))
        assertEquals(12, DocumentaryExportEngine.selectAdaptiveFps(900))

        val multiSentence = "First historical sentence describing seventh century Arabia in vivid detail for the opening. Second detailed sentence exploring caravan routes across Mecca and Medina across the desert. Third concluding sentence about cultural transformation."
        val startSub = DocumentaryExportEngine.selectSubtitleSliceForProgress(multiSentence, 0.05f)
        val endSub = DocumentaryExportEngine.selectSubtitleSliceForProgress(multiSentence, 0.90f)
        assertTrue(startSub.startsWith("First historical"))
        assertTrue(endSub.startsWith("Third concluding"))

        val longSentences = List(20) { "Sentence number $it with rich historical context for smooth Hindi and English narration." }
        val chunks = NarrationTrackMuxer.groupSentencesIntoTtsChunks(longSentences, maxChars = 400)
        assertTrue(chunks.size >= 4)
        assertTrue(chunks.all { it.length <= 400 })
    }

    @Test
    fun scriptAutoSuggestEngine_matchesLanguageVoiceCategoryDurationAndChapters() {
        val hindiScript = """
            [प्रारंभ: बगदाद का स्वर्ण युग]
            आठवीं और नौवीं शताब्दी में बगदाद इस्लामिक खिलाफत और विज्ञान का सबसे बड़ा केंद्र था।
            [ज्ञान का मंदिर]
            यहाँ विद्वानों ने प्राचीन पांडुलिपियों का अनुवाद और गहन शोध किया।
            [ऐतिहासिक विरासत]
            इस अध्ययन और प्रमाण ने पूरी दुनिया के इतिहास को नई दिशा दी।
        """.trimIndent()
        val hindiSuggestion = ScriptAutoSuggestEngine.analyzeInstant(
            topic = "बगदाद और इस्लामिक इतिहास (15 min)",
            script = hindiScript
        )
        assertNotNull(hindiSuggestion)
        assertEquals("Hindi", hindiSuggestion!!.detectedLanguage)
        assertEquals(DocumentaryCategory.ISLAMIC_HISTORY, hindiSuggestion.category)
        assertTrue(hindiSuggestion.narrationPreset in NarrationPreset.hindiMalePresets)
        assertEquals(15, hindiSuggestion.durationMinutes)
        assertEquals(OutputFormat.YOUTUBE_16_9, hindiSuggestion.outputFormat)
        assertEquals(3, hindiSuggestion.suggestedChapters.size)

        val warScript = "In 1815, the decisive military battle and siege at Waterloo reshaped European empires. " +
            "Soldiers, artillery, and cavalry clashed on the frontline across muddy hills in a dramatic war campaign."
        val warSuggestion = ScriptAutoSuggestEngine.analyzeInstant(
            topic = "The Battle of Waterloo",
            script = warScript
        )
        assertNotNull(warSuggestion)
        assertEquals("English", warSuggestion!!.detectedLanguage)
        assertEquals(DocumentaryCategory.WAR_HISTORY, warSuggestion.category)
        assertEquals(NarrationPreset.DRAMATIC_CINEMATIC, warSuggestion.narrationPreset)
        assertEquals(TransitionMode.MAP_WIPE, warSuggestion.preferredTransition)
        assertEquals(OutputFormat.SHORTS_9_16, warSuggestion.outputFormat)
    }
}
