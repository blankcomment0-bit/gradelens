package com.example.ui

import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.grading.ColorGradeProfile
import com.example.grading.LookSourceType
import com.example.ui.theme.AmberPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RecCrimson
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.TealSecondary
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun CameraStudioScreen(
    viewModel: CineGradeViewModel,
    hasAudioPermission: Boolean
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    var focusReticle by remember { mutableStateOf<Offset?>(null) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.onPhotoPicked(uri)
        }
    }

    fun launchPhotoPicker() {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    LaunchedEffect(lifecycleOwner, previewView) {
        viewModel.bindCamera(lifecycleOwner, previewView)
    }

    LaunchedEffect(focusReticle) {
        if (focusReticle != null) {
            delay(1100)
            focusReticle = null
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatus()
        }
    }

    if (uiState.activeSheet != StudioSheet.NONE) {
        BackHandler { viewModel.closeSheet() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        // Full-bleed Live Graded Camera Preview
        AndroidView(
            factory = {
                previewView.apply {
                    setOnTouchListener { v, event ->
                        if (event.action == MotionEvent.ACTION_UP) {
                            focusReticle = Offset(event.x, event.y)
                            viewModel.focusAt(event.x, event.y)
                            v.performClick()
                        }
                        true
                    }
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .testTag("camera_preview_surface")
        )

        // Subtle top & bottom gradient scrims for legible HUD controls
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(ObsidianBg.copy(alpha = 0.78f), Color.Transparent)
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(310.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, ObsidianBg.copy(alpha = 0.90f))
                    )
                )
        )

        // Tap-to-focus reticle
        focusReticle?.let { pt ->
            val reticlePx = with(LocalDensity.current) { 64.dp.toPx() }
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (pt.x - reticlePx / 2f).roundToInt(),
                            (pt.y - reticlePx / 2f).roundToInt()
                        )
                    }
                    .size(64.dp)
                    .border(1.5.dp, AmberPrimary, CircleShape)
            )
        }

        // Split-screen labels when Split Compare is active
        AnimatedVisibility(
            visible = uiState.splitCompare,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SplitBadge(text = "ORIGINAL", accent = Color.White)
                SplitBadge(text = "PHOTO GRADE", accent = AmberPrimary)
            }
        }

        // TOP HUD BAR
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Active Reference Photo Pill (tapping opens Inspector / Fine Tune)
                ActiveReferencePill(
                    profile = uiState.activeProfile,
                    intensityPct = (uiState.adjustments.intensity * 100).roundToInt(),
                    isExtracting = uiState.isExtractingPhoto,
                    onClick = { viewModel.openSheet(StudioSheet.INSPECTOR) }
                )

                // Top-Right Hardware & Comparison Controls
                Surface(
                    color = StudioSurface.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.border(
                        1.dp,
                        Color.White.copy(alpha = 0.12f),
                        RoundedCornerShape(24.dp)
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    ) {
                        IconButton(
                            onClick = { viewModel.toggleSplitCompare() },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("split_compare_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Compare,
                                contentDescription = stringResource(R.string.cd_split_compare),
                                tint = if (uiState.splitCompare) AmberPrimary else Color.White
                            )
                        }
                        IconButton(
                            onClick = { viewModel.toggleTorch() },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("torch_button")
                        ) {
                            Icon(
                                imageVector = if (uiState.torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                contentDescription = stringResource(R.string.cd_toggle_flash),
                                tint = if (uiState.torchEnabled) AmberPrimary else Color.White
                            )
                        }
                        IconButton(
                            onClick = { viewModel.toggleMic() },
                            enabled = !uiState.isRecording,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .alpha(if (uiState.isRecording) 0.45f else 1f)
                                .testTag("mic_toggle_button")
                        ) {
                            Icon(
                                imageVector = if (uiState.micEnabled && hasAudioPermission) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                                contentDescription = stringResource(R.string.cd_toggle_mic),
                                tint = if (uiState.micEnabled && hasAudioPermission) Color.White else RecCrimson
                            )
                        }
                        IconButton(
                            onClick = { viewModel.flipCamera(lifecycleOwner, previewView) },
                            enabled = !uiState.isRecording,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .alpha(if (uiState.isRecording) 0.45f else 1f)
                                .testTag("flip_camera_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Cameraswitch,
                                contentDescription = stringResource(R.string.cd_flip_camera),
                                tint = Color.White
                            )
                        }
                    }
                }
            }

            // Live Recording Timer Pill
            AnimatedVisibility(
                visible = uiState.isRecording,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                RecordingTimerPill(durationMs = uiState.recordingDurationMs)
            }
        }

        // BOTTOM CINEMA CONTROL DECK
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Intensity Quick Slider + Fine Tune Trigger
            if (uiState.activeProfile.sourceType != LookSourceType.ORIGINAL) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "GRADE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = uiState.adjustments.intensity,
                        onValueChange = {
                            viewModel.updateAdjustments(uiState.adjustments.copy(intensity = it))
                        },
                        valueRange = 0f..1f,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_intensity_slider"),
                        colors = SliderDefaults.colors(
                            thumbColor = AmberPrimary,
                            activeTrackColor = AmberPrimary,
                            inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                        )
                    )
                    Text(
                        text = "${(uiState.adjustments.intensity * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberPrimary,
                        modifier = Modifier.width(38.dp)
                    )
                }
            }

            // Reference Photo & Looks Strip
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.testTag("looks_carousel")
            ) {
                item(key = "upload_photo_action") {
                    UploadPhotoTile(
                        isExtracting = uiState.isExtractingPhoto,
                        onClick = { launchPhotoPicker() }
                    )
                }

                items(uiState.allLooks, key = { it.id }) { look ->
                    LookPresetTile(
                        profile = look,
                        isSelected = look.id == uiState.activeProfile.id,
                        onClick = { viewModel.selectLook(look) }
                    )
                }
            }

            // Primary Shutter Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Clips Gallery Button
                Surface(
                    onClick = { viewModel.openSheet(StudioSheet.CLIPS_GALLERY) },
                    shape = RoundedCornerShape(18.dp),
                    color = StudioSurfaceElevated.copy(alpha = 0.85f),
                    modifier = Modifier
                        .size(width = 72.dp, height = 52.dp)
                        .border(
                            1.dp,
                            Color.White.copy(alpha = 0.14f),
                            RoundedCornerShape(18.dp)
                        )
                        .testTag("clips_gallery_button")
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VideoLibrary,
                            contentDescription = stringResource(R.string.cd_clips_gallery),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        if (uiState.recordedClips.isNotEmpty()) {
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = uiState.recordedClips.size.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberPrimary
                            )
                        }
                    }
                }

                // Cinema Record / Stop Button
                CinemaShutterButton(
                    isRecording = uiState.isRecording,
                    onClick = { viewModel.toggleRecording(hasAudioPermission) }
                )

                // Tune / Photo Color DNA Button
                Surface(
                    onClick = { viewModel.openSheet(StudioSheet.INSPECTOR) },
                    shape = RoundedCornerShape(18.dp),
                    color = StudioSurfaceElevated.copy(alpha = 0.85f),
                    modifier = Modifier
                        .size(width = 72.dp, height = 52.dp)
                        .border(
                            1.dp,
                            Color.White.copy(alpha = 0.14f),
                            RoundedCornerShape(18.dp)
                        )
                        .testTag("fine_tune_button")
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = stringResource(R.string.cd_inspect_grade),
                            tint = TealSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "TUNE",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }
        }

        // Snackbar notifications
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 64.dp)
        )
    }

    // Bottom Sheets
    when (uiState.activeSheet) {
        StudioSheet.INSPECTOR -> {
            InspectorSheet(
                profile = uiState.activeProfile,
                adjustments = uiState.adjustments,
                onAdjustmentsChange = viewModel::updateAdjustments,
                onResetFineTune = viewModel::resetFineTune,
                onUploadPhotoClick = { launchPhotoPicker() },
                onRenameLook = viewModel::renameAndSaveActiveLook,
                onDeleteLook = { viewModel.deleteSavedLook(uiState.activeProfile) },
                onDismiss = viewModel::closeSheet
            )
        }
        StudioSheet.CLIPS_GALLERY -> {
            ClipsGallerySheet(
                clips = uiState.recordedClips,
                playingClip = uiState.playingClip,
                onPlayClip = viewModel::playClip,
                onClosePlayer = viewModel::closePlayer,
                onDeleteClip = viewModel::deleteClip,
                onDismiss = viewModel::closeSheet
            )
        }
        StudioSheet.NONE -> Unit
    }
}

@Composable
private fun ActiveReferencePill(
    profile: ColorGradeProfile,
    intensityPct: Int,
    isExtracting: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = StudioSurface.copy(alpha = 0.78f),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier
            .widthIn(max = 200.dp)
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(22.dp))
            .semantics(mergeDescendants = true) {}
            .testTag("active_look_pill")
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isExtracting) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(StudioSurfaceElevated),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = AmberPrimary,
                        strokeWidth = 2.dp
                    )
                }
            } else {
                LookThumbnail(
                    profile = profile,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
            }

            Column {
                Text(
                    text = profile.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    profile.paletteColors.take(4).forEach { argb ->
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                        )
                    }
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = if (profile.sourceType == LookSourceType.ORIGINAL) "RAW" else "$intensityPct%",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun UploadPhotoTile(
    isExtracting: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .width(72.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = !isExtracting, onClick = onClick)
            .testTag("upload_photo_button")
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(AmberPrimary.copy(alpha = 0.16f))
                .border(1.5.dp, AmberPrimary, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (isExtracting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    color = AmberPrimary,
                    strokeWidth = 2.5.dp
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.AddPhotoAlternate,
                    contentDescription = stringResource(R.string.cd_upload_photo),
                    tint = AmberPrimary,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
        Text(
            text = "Upload",
            style = MaterialTheme.typography.labelMedium,
            color = AmberPrimary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun LookPresetTile(
    profile: ColorGradeProfile,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) AmberPrimary else Color.White.copy(alpha = 0.16f),
        animationSpec = spring(),
        label = "lookBorder"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .width(72.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("look_tile_${profile.id}")
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(16.dp))
                .border(if (isSelected) 2.dp else 1.dp, borderColor, RoundedCornerShape(16.dp))
        ) {
            LookThumbnail(
                profile = profile,
                modifier = Modifier.fillMaxSize()
            )
            if (profile.sourceType != LookSourceType.ORIGINAL) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(ObsidianBg.copy(alpha = 0.72f))
                        .padding(vertical = 3.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    profile.paletteColors.take(4).forEach { argb ->
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 1.5.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                        )
                    }
                }
            }
        }
        Text(
            text = profile.name,
            style = MaterialTheme.typography.labelMedium,
            color = if (isSelected) AmberPrimary else Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CinemaShutterButton(
    isRecording: Boolean,
    onClick: () -> Unit
) {
    val innerSize by animateDpAsState(
        targetValue = if (isRecording) 28.dp else 58.dp,
        animationSpec = spring(),
        label = "shutterSize"
    )
    val innerCorner by animateDpAsState(
        targetValue = if (isRecording) 8.dp else 29.dp,
        animationSpec = spring(),
        label = "shutterCorner"
    )
    val ringColor by animateColorAsState(
        targetValue = if (isRecording) RecCrimson else Color.White,
        label = "shutterRing"
    )

    Box(
        modifier = Modifier
            .size(76.dp)
            .clip(CircleShape)
            .border(3.dp, ringColor, CircleShape)
            .background(ObsidianBg.copy(alpha = 0.35f))
            .clickable(onClick = onClick)
            .testTag("record_shutter_button"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(innerCorner))
                .background(RecCrimson)
        )
    }
}

@Composable
private fun RecordingTimerPill(durationMs: Long) {
    val transition = rememberInfiniteTransition(label = "recPulse")
    val dotAlpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(600),
            repeatMode = RepeatMode.Reverse
        ),
        label = "recDotAlpha"
    )
    Surface(
        color = ObsidianBg.copy(alpha = 0.80f),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .border(1.dp, RecCrimson.copy(alpha = 0.65f), RoundedCornerShape(20.dp))
            .testTag("recording_timer_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .alpha(dotAlpha)
                    .clip(CircleShape)
                    .background(RecCrimson)
            )
            Text(
                text = formatDuration(durationMs),
                style = MaterialTheme.typography.labelLarge,
                color = Color.White
            )
            Text(
                text = "LIVE LUT",
                style = MaterialTheme.typography.labelSmall,
                color = AmberPrimary
            )
        }
    }
}

@Composable
private fun SplitBadge(text: String, accent: Color) {
    Surface(
        color = ObsidianBg.copy(alpha = 0.68f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}
