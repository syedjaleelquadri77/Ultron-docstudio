package com.example

import com.example.media.DocumentaryExportEngine
import com.example.model.ColorGradePreset
import com.example.model.DocumentaryCategory
import com.example.model.DocumentaryProject
import com.example.model.DocumentaryScene
import com.example.model.HistoricalVisualStyle
import com.example.model.NarrationPreset
import com.example.model.OutputFormat
import com.example.model.SoundscapePreset
import org.junit.Assert.assertEquals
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
}
