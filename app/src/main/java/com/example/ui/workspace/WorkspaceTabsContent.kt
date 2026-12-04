package com.example.ui.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.DocumentaryProject
import com.example.model.DocumentaryScene
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.DisputedAmber
import com.example.ui.theme.DisputedContainer
import com.example.ui.theme.DocumentaryCrimson
import com.example.ui.theme.VerifiedContainer
import com.example.ui.theme.VerifiedEmerald
import java.io.File

@Composable
fun StoryboardTabContent(
    scenes: List<DocumentaryScene>,
    busySceneIds: Set<String>,
    sceneErrors: Map<String, String>,
    onRegenerateVisual: (DocumentaryScene) -> Unit,
    onReviseWithAi: (DocumentaryScene, String, Boolean) -> Unit,
    onSaveManualEdit: (DocumentaryScene, String, String, String, String, String, Boolean) -> Unit
) {
    var editingScene by remember { mutableStateOf<DocumentaryScene?>(null) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(scenes, key = { it.id.ifBlank { it.orderIndex.toString() } }) { scene ->
            val isBusy = scene.id in busySceneIds
            val errorMsg = sceneErrors[scene.id]
            val imageFile = remember(scene.localImagePath) {
                scene.localImagePath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
            }

            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                    .testTag("scene_card_${scene.orderIndex}")
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "SCENE ${scene.orderIndex + 1} • ${scene.chapterTitle.uppercase()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(
                            label = if (scene.reconstructionLabeled) "RECONSTRUCTION" else scene.factStatus,
                            color = if (scene.factStatus == "DISPUTED") DisputedAmber else VerifiedEmerald,
                            container = if (scene.factStatus == "DISPUTED") DisputedContainer else VerifiedContainer
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(scene.sceneTitle, style = MaterialTheme.typography.titleLarge)

                    val meta = listOf(scene.dateLabel, scene.locationLabel, "${scene.durationSeconds}s")
                        .filter { it.isNotBlank() }
                        .joinToString(" • ")
                    if (meta.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    // Generated Historical Visual Preview or Transparent Loading / Error State
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            isBusy -> {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        "Generating historical visual (30–60s)...",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                            imageFile != null -> {
                                AsyncImage(
                                    model = imageFile,
                                    contentDescription = scene.sceneTitle,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            else -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(16.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Image,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = errorMsg ?: "No historical visual generated yet.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (errorMsg != null) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (errorMsg != null && imageFile != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = errorMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "NARRATION (${scene.visualStyleEnum().displayName})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(scene.narrationText, style = MaterialTheme.typography.bodyMedium)

                    if (scene.citationRef.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Citation: ${scene.citationRef}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    if (scene.disputedNote.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Disputed Account Note: ${scene.disputedNote}",
                            style = MaterialTheme.typography.bodySmall,
                            color = DisputedAmber
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { editingScene = scene },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("revise_scene_button_${scene.orderIndex}")
                        ) {
                            Icon(Icons.Filled.Edit, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Revise Scene")
                        }
                        Button(
                            onClick = { onRegenerateVisual(scene) },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("regen_visual_button_${scene.orderIndex}")
                        ) {
                            Icon(Icons.Filled.Refresh, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (imageFile == null) "Generate Visual" else "Regenerate")
                        }
                    }
                }
            }
        }
    }

    editingScene?.let { scene ->
        SceneRevisionDialog(
            scene = scene,
            onDismiss = { editingScene = null },
            onAiRevise = { note, regenVisual ->
                onReviseWithAi(scene, note, regenVisual)
                editingScene = null
            },
            onManualSave = { title, narration, visualPrompt, date, loc, recLabel ->
                onSaveManualEdit(scene, title, narration, visualPrompt, date, loc, recLabel)
                editingScene = null
            }
        )
    }
}

@Composable
private fun SceneRevisionDialog(
    scene: DocumentaryScene,
    onDismiss: () -> Unit,
    onAiRevise: (String, Boolean) -> Unit,
    onManualSave: (String, String, String, String, String, Boolean) -> Unit
) {
    var aiMode by remember { mutableStateOf(true) }
    var directorNote by remember { mutableStateOf("") }
    var regenVisual by remember { mutableStateOf(true) }

    var title by remember { mutableStateOf(scene.sceneTitle) }
    var narration by remember { mutableStateOf(scene.narrationText) }
    var visualPrompt by remember { mutableStateOf(scene.visualPrompt) }
    var dateLabel by remember { mutableStateOf(scene.dateLabel) }
    var locationLabel by remember { mutableStateOf(scene.locationLabel) }
    var reconstructionLabeled by remember { mutableStateOf(scene.reconstructionLabeled) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Revise Scene ${scene.orderIndex + 1}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { aiMode = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("AI Revision", fontWeight = if (aiMode) FontWeight.Bold else FontWeight.Normal)
                    }
                    OutlinedButton(
                        onClick = { aiMode = false },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Manual Edit", fontWeight = if (!aiMode) FontWeight.Bold else FontWeight.Normal)
                    }
                }

                if (aiMode) {
                    OutlinedTextField(
                        value = directorNote,
                        onValueChange = { directorNote = it },
                        label = { Text("Director Revision Note") },
                        placeholder = { Text("e.g., Switch visual to an animated map and cite primary chronicle") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = regenVisual, onCheckedChange = { regenVisual = it })
                        Text("Also regenerate historical visual", style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Scene Title") }, singleLine = true)
                    OutlinedTextField(value = dateLabel, onValueChange = { dateLabel = it }, label = { Text("Date Label") }, singleLine = true)
                    OutlinedTextField(value = locationLabel, onValueChange = { locationLabel = it }, label = { Text("Location") }, singleLine = true)
                    OutlinedTextField(value = narration, onValueChange = { narration = it }, label = { Text("Narration") }, minLines = 3, maxLines = 5)
                    OutlinedTextField(value = visualPrompt, onValueChange = { visualPrompt = it }, label = { Text("Visual Prompt") }, minLines = 2, maxLines = 4)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = reconstructionLabeled, onCheckedChange = { reconstructionLabeled = it })
                        Text("Label as AI Historical Reconstruction", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (aiMode) {
                        if (directorNote.isNotBlank()) onAiRevise(directorNote, regenVisual)
                    } else {
                        onManualSave(title, narration, visualPrompt, dateLabel, locationLabel, reconstructionLabeled)
                    }
                }
            ) {
                Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (aiMode) "Apply AI Revision" else "Save Changes")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun ResearchSourcesTabContent(project: DocumentaryProject) {
    val sources = remember(project.sources) { project.parsedSources() }
    val timeline = remember(project.timelineEvents) { project.parsedTimeline() }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            InfoBlockCard(title = "Verified Research Synthesis", icon = Icons.Filled.MenuBook) {
                Text(
                    text = project.researchSummary.ifBlank { "No research summary recorded." },
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        if (project.establishedFacts.isNotEmpty()) {
            item {
                InfoBlockCard(title = "Established Historical Consensus", icon = Icons.Filled.CheckCircle) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        project.establishedFacts.forEach { fact ->
                            Row(verticalAlignment = Alignment.Top) {
                                Text("• ", color = VerifiedEmerald, fontWeight = FontWeight.Bold)
                                Text(fact, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }

        if (project.disputedAccounts.isNotEmpty()) {
            item {
                InfoBlockCard(title = "Disputed Accounts & Scholarly Debates", icon = Icons.Filled.WarningAmber) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        project.disputedAccounts.forEach { item ->
                            Surface(
                                color = DisputedContainer,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = item,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = DisputedAmber,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (timeline.isNotEmpty()) {
            item {
                InfoBlockCard(title = "Chronological Timeline", icon = Icons.Filled.Timeline) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        timeline.forEach { ev ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = "${ev.dateLabel}  •  ${ev.location}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(ev.title, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        ev.summary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (project.pronunciationGuide.isNotEmpty()) {
            item {
                InfoBlockCard(title = "Historical Name Pronunciation Guide", icon = Icons.Filled.RecordVoiceOver) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        project.pronunciationGuide.forEach { entry ->
                            Text("• $entry", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        item {
            InfoBlockCard(title = "Citations & Bibliography (${sources.size})", icon = Icons.Filled.MenuBook) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sources.forEachIndexed { idx, src ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "${idx + 1}. ${src.title}",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "${src.authorOrOrigin} (${src.year}) • ${src.reliability}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun QualityControlTabContent(
    project: DocumentaryProject,
    qcRunning: Boolean,
    onRerunAudit: () -> Unit
) {
    val checks = remember(project.qcChecks) { project.parsedQcChecks() }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "PRE-RENDER QUALITY CONTROL",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (project.qcScore > 0) "Audit Score: ${project.qcScore} / 100" else "Audit Pending",
                                style = MaterialTheme.typography.headlineMedium
                            )
                        }
                        Button(
                            onClick = onRerunAudit,
                            enabled = !qcRunning,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("rerun_qc_audit_button")
                        ) {
                            if (qcRunning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Filled.FactCheck, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Re-run QC")
                            }
                        }
                    }
                    if (project.qcSummary.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = project.qcSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        items(checks) { item ->
            val (fg, bg, icon) = when (item.status.uppercase()) {
                "PASS" -> Triple(VerifiedEmerald, VerifiedContainer, Icons.Filled.CheckCircle)
                "WARNING" -> Triple(DisputedAmber, DisputedContainer, Icons.Filled.WarningAmber)
                else -> Triple(DocumentaryCrimson, CrimsonContainer, Icons.Filled.ErrorOutline)
            }
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(icon, contentDescription = item.status, tint = fg, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(item.category, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            StatusPill(label = item.status.uppercase(), color = fg, container = bg)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = item.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoBlockCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun StatusPill(label: String, color: Color, container: Color) {
    Surface(color = container, shape = RoundedCornerShape(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}
