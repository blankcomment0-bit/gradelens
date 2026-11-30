package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.grading.ColorGradeProfile
import com.example.grading.FineTuneAdjustments
import com.example.grading.LookSourceType
import com.example.ui.theme.AmberPrimary
import com.example.ui.theme.RecCrimson
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.TealSecondary
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InspectorSheet(
    profile: ColorGradeProfile,
    adjustments: FineTuneAdjustments,
    onAdjustmentsChange: (FineTuneAdjustments) -> Unit,
    onResetFineTune: () -> Unit,
    onUploadPhotoClick: () -> Unit,
    onRenameLook: (String) -> Unit,
    onDeleteLook: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var lookNameInput by remember(profile.id, profile.name) { mutableStateOf(profile.name) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioSurface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Photo Color DNA",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = profile.moodLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TealSecondary
                    )
                }

                OutlinedButton(
                    onClick = onUploadPhotoClick,
                    modifier = Modifier.testTag("inspector_upload_photo_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddPhotoAlternate,
                        contentDescription = null,
                        tint = AmberPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Change Photo", color = AmberPrimary)
                }
            }

            // Reference Photo + Extracted Palette + 3-Way Color Balance Card
            Surface(
                color = StudioSurfaceElevated,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LookThumbnail(
                        profile = profile,
                        modifier = Modifier
                            .size(84.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "EXTRACTED PALETTE",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            profile.paletteColors.take(5).forEach { argb ->
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb))
                                        .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ZoneTintChip("SHD", profile.shadowTintRgb)
                            ZoneTintChip("MID", profile.midtoneTintRgb)
                            ZoneTintChip("HIL", profile.highlightTintRgb)
                        }
                    }
                }
            }

            // Rename / Delete controls for user-uploaded custom photo looks
            if (profile.sourceType == LookSourceType.CUSTOM_PHOTO) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = lookNameInput,
                        onValueChange = { lookNameInput = it },
                        label = { Text("Look Preset Name") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("rename_look_input"),
                        shape = RoundedCornerShape(12.dp)
                    )
                    Button(
                        onClick = { onRenameLook(lookNameInput) },
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("save_look_name_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AmberPrimary,
                            contentColor = Color(0xFF1A1000)
                        )
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = "Save name")
                    }
                    IconButton(
                        onClick = onDeleteLook,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("delete_look_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete saved look",
                            tint = RecCrimson
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Live Fine-Tuning",
                    style = MaterialTheme.typography.titleMedium
                )
                TextButton(
                    onClick = onResetFineTune,
                    modifier = Modifier.testTag("reset_finetune_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Reset")
                }
            }

            FineTuneSlider(
                label = "Grade Intensity",
                value = adjustments.intensity,
                valueRange = 0f..1f,
                displayText = "${(adjustments.intensity * 100).roundToInt()}%",
                testTag = "slider_intensity",
                onValueChange = { onAdjustmentsChange(adjustments.copy(intensity = it)) }
            )

            FineTuneSlider(
                label = "Contrast Punch",
                value = adjustments.contrast,
                valueRange = -0.35f..0.35f,
                displayText = formatSignedPercent(adjustments.contrast),
                testTag = "slider_contrast",
                onValueChange = { onAdjustmentsChange(adjustments.copy(contrast = it)) }
            )

            FineTuneSlider(
                label = "Color Richness",
                value = adjustments.saturation,
                valueRange = -0.50f..0.50f,
                displayText = formatSignedPercent(adjustments.saturation),
                testTag = "slider_saturation",
                onValueChange = { onAdjustmentsChange(adjustments.copy(saturation = it)) }
            )

            FineTuneSlider(
                label = "Warmth / Coolness",
                value = adjustments.warmth,
                valueRange = -0.35f..0.35f,
                displayText = formatSignedPercent(adjustments.warmth),
                testTag = "slider_warmth",
                onValueChange = { onAdjustmentsChange(adjustments.copy(warmth = it)) }
            )

            FineTuneSlider(
                label = "Film Black Fade",
                value = adjustments.fade,
                valueRange = 0f..0.22f,
                displayText = "${(adjustments.fade * 100).roundToInt()}%",
                testTag = "slider_fade",
                onValueChange = { onAdjustmentsChange(adjustments.copy(fade = it)) }
            )
        }
    }
}

@Composable
private fun ZoneTintChip(label: String, tint: Triple<Float, Float, Float>) {
    val r = (0.5f + tint.first * 2.2f).coerceIn(0f, 1f)
    val g = (0.5f + tint.second * 2.2f).coerceIn(0f, 1f)
    val b = (0.5f + tint.third * 2.2f).coerceIn(0f, 1f)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(Color(r, g, b))
                .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun FineTuneSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    displayText: String,
    testTag: String,
    onValueChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = displayText,
                style = MaterialTheme.typography.labelSmall,
                color = AmberPrimary
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier.testTag(testTag),
            colors = SliderDefaults.colors(
                thumbColor = AmberPrimary,
                activeTrackColor = AmberPrimary,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f)
            )
        )
    }
}

@Composable
fun LookThumbnail(
    profile: ColorGradeProfile,
    modifier: Modifier = Modifier
) {
    when {
        profile.sourceType == LookSourceType.ORIGINAL -> {
            Box(
                modifier = modifier
                    .background(StudioSurfaceElevated)
                    .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "RAW",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        profile.thumbnailFilePath != null -> {
            AsyncImage(
                model = File(profile.thumbnailFilePath),
                contentDescription = profile.name,
                contentScale = ContentScale.Crop,
                modifier = modifier
            )
        }
        profile.thumbnailResId != null -> {
            AsyncImage(
                model = profile.thumbnailResId,
                contentDescription = profile.name,
                contentScale = ContentScale.Crop,
                modifier = modifier
            )
        }
        else -> {
            Box(
                modifier = modifier.background(StudioSurfaceElevated)
            )
        }
    }
}

private fun formatSignedPercent(value: Float): String {
    val pct = (value * 100).roundToInt()
    return if (pct > 0) "+$pct%" else "$pct%"
}
