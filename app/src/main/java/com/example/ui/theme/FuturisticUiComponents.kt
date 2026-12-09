package com.example.ui.theme

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ai.GeminiAccountPrefs

/**
 * Ambient deep cosmic obsidian backdrop with subtle cyan-gold futuristic cinema illumination
 * and fine geometric studio grid lines.
 */
@Composable
fun FuturisticStudioBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val bgColor = MaterialTheme.colorScheme.background
    val cyanGlow = MaterialTheme.colorScheme.secondary
    val goldGlow = MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .drawBehind {
                // Top-left cyan futuristic nebula glow
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(cyanGlow.copy(alpha = 0.14f), Color.Transparent),
                        center = Offset(size.width * 0.12f, size.height * 0.08f),
                        radius = size.width * 0.85f
                    ),
                    radius = size.width * 0.85f,
                    center = Offset(size.width * 0.12f, size.height * 0.08f)
                )
                // Bottom-right subtle champagne gold illumination
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(goldGlow.copy(alpha = 0.10f), Color.Transparent),
                        center = Offset(size.width * 0.90f, size.height * 0.88f),
                        radius = size.width * 0.78f
                    ),
                    radius = size.width * 0.78f,
                    center = Offset(size.width * 0.90f, size.height * 0.88f)
                )
                // Ultra-subtle precision cinema grid
                val gridStep = 72.dp.toPx()
                val lineColor = Color.White.copy(alpha = 0.025f)
                var x = gridStep
                while (x < size.width) {
                    drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += gridStep
                }
                var y = gridStep
                while (y < size.height) {
                    drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += gridStep
                }
            },
        content = content
    )
}

/**
 * Frosted glassmorphic studio panel with subtle cyan-gold directional hairline border.
 */
@Composable
fun FuturisticGlassCard(
    modifier: Modifier = Modifier,
    accentCyan: Boolean = false,
    cornerRadius: Dp = 20.dp,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val borderBrush = Brush.linearGradient(
        colors = if (accentCyan) {
            listOf(
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.62f),
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            )
        } else {
            listOf(
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.28f)
            )
        }
    )
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        shape = RoundedCornerShape(cornerRadius),
        tonalElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, borderBrush, RoundedCornerShape(cornerRadius))
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

/**
 * Compact live status pill used in futuristic top headers and studio cards.
 */
@Composable
fun FuturisticStatusChip(
    label: String,
    accentColor: Color,
    containerColor: Color,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(999.dp)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            color = containerColor,
            shape = shape,
            modifier = modifier.border(1.dp, accentColor.copy(alpha = 0.55f), shape)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = accentColor,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    } else {
        Surface(
            color = containerColor,
            shape = shape,
            modifier = modifier.border(1.dp, accentColor.copy(alpha = 0.50f), shape)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = accentColor,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Sleek modal allowing users to connect/disconnect their free personal Google AI Studio Gemini API Key
 * (unlocking uninterrupted AI research, script, storyboard, and image creation on any device/APK)
 * or switch their signed-in Google Account.
 */
@Composable
fun AiEngineConnectionDialog(
    userEmail: String,
    onDismiss: () -> Unit,
    onKeyUpdated: (Boolean) -> Unit,
    onSwitchGoogleAccount: () -> Unit
) {
    val context = LocalContext.current
    var hasPersonalKey by remember(context) { mutableStateOf(GeminiAccountPrefs.hasPersonalApiKey(context)) }
    var keyDraft by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Bolt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column {
                    Text("Google Gemini AI Engine", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = if (hasPersonalKey) "Personal Gemini Key Active" else "Connected via Firebase AI Logic",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hasPersonalKey) VerifiedEmerald else MaterialTheme.colorScheme.secondary
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "GOOGLE ACCOUNT",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = userEmail.ifBlank { "Signed-in Google Account" },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        TextButton(onClick = {
                            onDismiss()
                            onSwitchGoogleAccount()
                        }) {
                            Icon(Icons.Filled.SwapHoriz, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Switch")
                        }
                    }
                }

                Text(
                    text = if (hasPersonalKey) {
                        "Your personal Google AI Studio Gemini key is stored privately on this device and powers Research, Script, Storyboard, and Gemini Image creation with zero App Check limits."
                    } else {
                        "If Firebase App Check blocks a standalone APK on your phone, connect your free personal Google AI Studio Gemini API key below. It is saved privately on-device and powers every AI stage."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (hasPersonalKey) {
                    Surface(
                        color = VerifiedContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.CheckCircle, null, tint = VerifiedEmerald, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Personal Gemini API Key Connected",
                                style = MaterialTheme.typography.labelMedium,
                                color = VerifiedEmerald
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            GeminiAccountPrefs.clearPersonalApiKey(context)
                            hasPersonalKey = false
                            onKeyUpdated(false)
                            Toast.makeText(context, "Disconnected personal Gemini key.", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dialog_disconnect_gemini_key_button")
                    ) {
                        Text("Disconnect Key & Use Firebase AI Logic")
                    }
                } else {
                    OutlinedTextField(
                        value = keyDraft,
                        onValueChange = { keyDraft = it },
                        label = { Text("Paste Google AI Studio Gemini Key") },
                        placeholder = { Text("AIza...") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        leadingIcon = { Icon(Icons.Filled.Key, null, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dialog_gemini_api_key_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Get Free Key", maxLines = 1)
                        }
                        Button(
                            onClick = {
                                if (keyDraft.trim().length >= 16) {
                                    GeminiAccountPrefs.setPersonalApiKey(context, keyDraft.trim())
                                    hasPersonalKey = true
                                    keyDraft = ""
                                    onKeyUpdated(true)
                                    Toast.makeText(context, "Gemini Key connected! Ready to produce.", Toast.LENGTH_SHORT).show()
                                    onDismiss()
                                } else {
                                    Toast.makeText(context, "Please paste a valid Google AI Studio API key.", Toast.LENGTH_SHORT).show()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dialog_save_gemini_key_button")
                        ) {
                            Text("Connect Key", fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        }
    )
}
