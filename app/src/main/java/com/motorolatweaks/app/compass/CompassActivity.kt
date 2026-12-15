package com.motorolatweaks.app.compass

import android.hardware.SensorManager
import android.location.Location
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.motorolatweaks.app.ui.theme.MotorolaTweaksTheme
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class CompassActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MotorolaTweaksTheme {
                CompassScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompassScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current

    var settings by remember { mutableStateOf(CompassManager.getSettings(context)) }
    var location by remember { mutableStateOf<Location?>(null) }
    var declinationDeg by remember { mutableFloatStateOf(0f) }

    var smoothedAzimuth by remember { mutableStateOf<Float?>(null) }
    var pitchDeg by remember { mutableFloatStateOf(0f) }
    var rollDeg by remember { mutableFloatStateOf(0f) }
    var accuracy by remember { mutableIntStateOf(SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM) }
    var magneticFieldUt by remember { mutableStateOf<Float?>(null) }
    var lastCardinalBucket by remember { mutableStateOf<Int?>(null) }
    var showCalibrationDialog by remember { mutableStateOf(false) }

    fun reloadSettingsAndLocation() {
        val updated = CompassManager.getSettings(context)
        settings = updated
        if (updated.trueNorthEnabled && updated.hasLocationPermission) {
            val loc = CompassManager.getBestLastLocation(context)
            location = loc
            declinationDeg = if (loc != null) CompassManager.computeDeclinationDeg(loc) else 0f
        } else {
            location = null
            declinationDeg = 0f
        }
    }

    val trueNorthActive = settings.trueNorthEnabled && location != null

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> reloadSettingsAndLocation()
                Lifecycle.Event.ON_PAUSE -> {
                    smoothedAzimuth?.let { deg ->
                        CompassManager.saveLastHeading(context, deg, trueNorthActive)
                        CompassManager.notifyTileAndWidget(context)
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val sensorEngine = remember(context) { CompassSensorEngine(context) }

    LaunchedEffect(settings.hasMagnetometer, settings.smoothing, trueNorthActive, declinationDeg) {
        if (!settings.hasMagnetometer) return@LaunchedEffect
        sensorEngine.observeReadings().collect { reading ->
            val targetAzimuth = if (trueNorthActive) {
                CompassManager.normalizeDegrees(reading.magneticAzimuthDeg + declinationDeg)
            } else {
                reading.magneticAzimuthDeg
            }
            val nextAzimuth = CompassSensorEngine.smoothAngleDeg(
                previous = smoothedAzimuth,
                target = targetAzimuth,
                alpha = settings.smoothing.alpha
            )
            smoothedAzimuth = nextAzimuth
            pitchDeg = reading.pitchDeg
            rollDeg = reading.rollDeg
            accuracy = reading.accuracy
            magneticFieldUt = reading.magneticFieldUt

            if (settings.hapticsEnabled) {
                val bucket = (((nextAzimuth + 45f) % 360f) / 90f).toInt()
                val prev = lastCardinalBucket
                if (prev != null && prev != bucket) {
                    val distToCardinal = listOf(0f, 90f, 180f, 270f).minOf { cardinal ->
                        val d = abs(nextAzimuth - cardinal)
                        minOf(d, 360f - d)
                    }
                    if (distToCardinal <= 6f) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
                lastCardinalBucket = bucket
            }
        }
    }

    val displayAzimuth = smoothedAzimuth ?: settings.lastAzimuthDeg ?: 0f
    val displayDegInt = CompassManager.normalizeDegrees(displayAzimuth).roundToInt() % 360

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Compass", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = when {
                                !settings.hasMagnetometer -> "No magnetometer detected"
                                trueNorthActive -> String.format(
                                    Locale.US,
                                    "True North • Declination %+.1f°",
                                    declinationDeg
                                )
                                settings.trueNorthEnabled && !settings.hasLocationPermission ->
                                    "Magnetic North • Location needed for True North"
                                else -> "Magnetic North"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showCalibrationDialog = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "Calibration & accuracy"
                        )
                    }
                    IconButton(onClick = { CompassManager.openTweaksSettings(context) }) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Compass settings in Motorola Tweaks"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!settings.hasMagnetometer) {
                NoSensorCard()
            } else {
                // Accuracy & magnetic interference status pill
                AccuracyChip(
                    accuracy = accuracy,
                    magneticFieldUt = magneticFieldUt,
                    onClick = { showCalibrationDialog = true }
                )

                // Main heading readout
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${displayDegInt}°",
                        style = TextStyle(
                            fontSize = 56.sp,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    )
                    Text(
                        text = CompassManager.formatCardinal16(displayAzimuth),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                // Compass Dial + Spirit Level
                CompassDialCanvas(
                    azimuthDeg = displayAzimuth,
                    pitchDeg = pitchDeg,
                    rollDeg = rollDeg,
                    modifier = Modifier
                        .widthIn(max = 340.dp)
                        .fillMaxWidth()
                        .aspectRatio(1f)
                )

                // Tilt & Magnetic Field info card
                SensorMetricsCard(
                    pitchDeg = pitchDeg,
                    rollDeg = rollDeg,
                    magneticFieldUt = magneticFieldUt
                )

                // Reference & Location card
                ReferenceInfoCard(
                    trueNorthEnabled = settings.trueNorthEnabled,
                    hasLocationPermission = settings.hasLocationPermission,
                    location = location,
                    declinationDeg = declinationDeg,
                    onOpenTweaks = { CompassManager.openTweaksSettings(context) }
                )
            }
        }
    }

    if (showCalibrationDialog) {
        CalibrationDialog(
            accuracy = accuracy,
            magneticFieldUt = magneticFieldUt,
            onDismiss = { showCalibrationDialog = false }
        )
    }
}

@Composable
private fun NoSensorCard() {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = "Compass Sensor Unavailable",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Text(
                text = "This device does not report a hardware magnetometer or rotation vector sensor.",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
        }
    }
}

@Composable
private fun AccuracyChip(
    accuracy: Int,
    magneticFieldUt: Float?,
    onClick: () -> Unit
) {
    val interference = magneticFieldUt != null && (magneticFieldUt < 22f || magneticFieldUt > 70f)
    val (label, containerColor, contentColor) = when {
        accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW -> Triple(
            "Accuracy: Low (Tap to calibrate)",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer
        )
        interference -> Triple(
            "Magnetic interference (${magneticFieldUt.roundToInt()} µT)",
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer
        )
        accuracy == SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> Triple(
            "Accuracy: Medium",
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer
        )
        else -> Triple(
            "Accuracy: High",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer
        )
    }

    AssistChip(
        onClick = onClick,
        label = { Text(label, fontWeight = FontWeight.Medium) },
        leadingIcon = {
            Icon(
                imageVector = if (accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW || interference) {
                    Icons.Rounded.WarningAmber
                } else {
                    Icons.Rounded.Explore
                },
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
        },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = containerColor,
            labelColor = contentColor,
            leadingIconContentColor = contentColor
        )
    )
}

@Composable
private fun CompassDialCanvas(
    azimuthDeg: Float,
    pitchDeg: Float,
    rollDeg: Float,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val surfaceVariant = MaterialTheme.colorScheme.surfaceContainerHigh
    val outline = MaterialTheme.colorScheme.outline
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant
    val primary = MaterialTheme.colorScheme.primary
    val errorColor = MaterialTheme.colorScheme.error
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    val cardinalTextSizePx = with(density) { 18.sp.toPx() }
    val degreeTextSizePx = with(density) { 11.sp.toPx() }

    val isLevel = abs(pitchDeg) < 1.8f && abs(rollDeg) < 1.8f

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f * 0.90f
            val center = Offset(size.width / 2f, size.height / 2f)

            // Outer dial background
            drawCircle(
                color = surfaceVariant,
                radius = radius,
                center = center
            )
            drawCircle(
                color = outlineVariant,
                radius = radius,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )

            // Fixed top lubber triangle (points to device heading)
            val lubberTipY = center.y - radius - 2.dp.toPx()
            val lubberBaseY = lubberTipY - 12.dp.toPx()
            val lubberHalfW = 7.dp.toPx()
            val lubberPath = Path().apply {
                moveTo(center.x, lubberTipY)
                lineTo(center.x - lubberHalfW, lubberBaseY)
                lineTo(center.x + lubberHalfW, lubberBaseY)
                close()
            }
            drawPath(lubberPath, color = primary)

            // Fixed center lubber line at top inside ring
            drawLine(
                color = primary,
                start = Offset(center.x, center.y - radius + 2.dp.toPx()),
                end = Offset(center.x, center.y - radius + 24.dp.toPx()),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Rotating compass rose
            rotate(degrees = -azimuthDeg, pivot = center) {
                for (deg in 0 until 360 step 5) {
                    val isCardinal = deg % 90 == 0
                    val isMajor = deg % 30 == 0
                    val isMedium = deg % 15 == 0
                    val tickLen = when {
                        isCardinal -> 18.dp.toPx()
                        isMajor -> 14.dp.toPx()
                        isMedium -> 9.dp.toPx()
                        else -> 5.dp.toPx()
                    }
                    val tickColor = when {
                        deg == 0 -> errorColor
                        isMajor -> onSurface
                        else -> outline
                    }
                    val tickWidth = when {
                        deg == 0 -> 3.dp.toPx()
                        isMajor -> 2.dp.toPx()
                        else -> 1.2.dp.toPx()
                    }
                    val angleRad = (deg - 90) * PI / 180.0
                    val cosA = cos(angleRad).toFloat()
                    val sinA = sin(angleRad).toFloat()
                    val outerR = radius - 6.dp.toPx()
                    val innerR = outerR - tickLen

                    drawLine(
                        color = tickColor,
                        start = Offset(center.x + outerR * cosA, center.y + outerR * sinA),
                        end = Offset(center.x + innerR * cosA, center.y + innerR * sinA),
                        strokeWidth = tickWidth,
                        cap = StrokeCap.Round
                    )

                    if (isMajor) {
                        val labelRadius = radius - 34.dp.toPx()
                        val lx = center.x + labelRadius * cosA
                        val ly = center.y + labelRadius * sinA
                        val text = when (deg) {
                            0 -> "N"
                            90 -> "E"
                            180 -> "S"
                            270 -> "W"
                            else -> deg.toString()
                        }
                        val paint = android.graphics.Paint().apply {
                            isAntiAlias = true
                            textAlign = android.graphics.Paint.Align.CENTER
                            textSize = if (isCardinal) cardinalTextSizePx else degreeTextSizePx
                            typeface = android.graphics.Typeface.create(
                                android.graphics.Typeface.DEFAULT,
                                if (isCardinal) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL
                            )
                            color = when {
                                deg == 0 -> errorColor.toArgb()
                                isCardinal -> onSurface.toArgb()
                                else -> onSurfaceVariant.toArgb()
                            }
                        }
                        drawContext.canvas.nativeCanvas.save()
                        drawContext.canvas.nativeCanvas.translate(lx, ly)
                        drawContext.canvas.nativeCanvas.rotate(deg.toFloat())
                        val fontMetrics = paint.fontMetrics
                        val baselineOffset = -(fontMetrics.ascent + fontMetrics.descent) / 2f
                        drawContext.canvas.nativeCanvas.drawText(text, 0f, baselineOffset, paint)
                        drawContext.canvas.nativeCanvas.restore()
                    }
                }

                // North pointer wedge inside ring
                val northNeedle = Path().apply {
                    moveTo(center.x, center.y - radius * 0.48f)
                    lineTo(center.x - 8.dp.toPx(), center.y - radius * 0.30f)
                    lineTo(center.x + 8.dp.toPx(), center.y - radius * 0.30f)
                    close()
                }
                drawPath(northNeedle, color = errorColor)
            }

            // Center Spirit Level ring + crosshair
            val levelRadius = radius * 0.25f
            drawCircle(
                color = if (isLevel) primary.copy(alpha = 0.16f) else Color.Transparent,
                radius = levelRadius,
                center = center
            )
            drawCircle(
                color = if (isLevel) primary else outlineVariant,
                radius = levelRadius,
                center = center,
                style = Stroke(width = 1.5.dp.toPx())
            )
            drawLine(
                color = outlineVariant,
                start = Offset(center.x - levelRadius * 0.65f, center.y),
                end = Offset(center.x + levelRadius * 0.65f, center.y),
                strokeWidth = 1.dp.toPx()
            )
            drawLine(
                color = outlineVariant,
                start = Offset(center.x, center.y - levelRadius * 0.65f),
                end = Offset(center.x, center.y + levelRadius * 0.65f),
                strokeWidth = 1.dp.toPx()
            )

            // Bubble offset clamped inside level circle
            val maxBubbleTravel = levelRadius - 10.dp.toPx()
            val normX = (rollDeg / 45f).coerceIn(-1f, 1f)
            val normY = (-pitchDeg / 45f).coerceIn(-1f, 1f)
            val dist = sqrt(normX * normX + normY * normY)
            val scale = if (dist > 1f) 1f / dist else 1f
            val bubbleCenter = Offset(
                x = center.x + normX * scale * maxBubbleTravel,
                y = center.y + normY * scale * maxBubbleTravel
            )
            drawCircle(
                color = if (isLevel) primary else onSurfaceVariant.copy(alpha = 0.7f),
                radius = 8.dp.toPx(),
                center = bubbleCenter
            )
        }
    }
}

@Composable
private fun SensorMetricsCard(
    pitchDeg: Float,
    rollDeg: Float,
    magneticFieldUt: Float?
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            MetricColumn(
                label = "Pitch",
                value = String.format(Locale.US, "%+.0f°", pitchDeg)
            )
            MetricColumn(
                label = "Roll",
                value = String.format(Locale.US, "%+.0f°", rollDeg)
            )
            MetricColumn(
                label = "Field",
                value = if (magneticFieldUt != null) {
                    "${magneticFieldUt.roundToInt()} µT"
                } else {
                    "—"
                }
            )
        }
    }
}

@Composable
private fun MetricColumn(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun ReferenceInfoCard(
    trueNorthEnabled: Boolean,
    hasLocationPermission: Boolean,
    location: Location?,
    declinationDeg: Float,
    onOpenTweaks: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenTweaks() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.LocationOn,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (trueNorthEnabled && location != null) {
                        "True North Active"
                    } else {
                        "Magnetic North"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                val subtitle = when {
                    trueNorthEnabled && location != null -> {
                        val alt = if (location.hasAltitude()) {
                            " • ${location.altitude.roundToInt()} m"
                        } else {
                            ""
                        }
                        String.format(
                            Locale.US,
                            "%.4f°, %.4f°%s (Decl. %+.1f°)",
                            location.latitude,
                            location.longitude,
                            alt,
                            declinationDeg
                        )
                    }
                    trueNorthEnabled && !hasLocationPermission ->
                        "Location permission not granted in Motorola Tweaks."
                    trueNorthEnabled ->
                        "Waiting for a recent system location fix."
                    else ->
                        "Tap to configure True North, smoothing, or haptics in Motorola Tweaks."
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CalibrationDialog(
    accuracy: Int,
    magneticFieldUt: Float?,
    onDismiss: () -> Unit
) {
    val accuracyLabel = when (accuracy) {
        SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> "High"
        SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> "Medium"
        SensorManager.SENSOR_STATUS_ACCURACY_LOW -> "Low"
        else -> "Unreliable"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Compass Calibration") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Current accuracy: $accuracyLabel" +
                        (magneticFieldUt?.let { " (${it.roundToInt()} µT)" } ?: ""),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "1. Move away from magnets, speakers, metal desks, or magnetic phone cases.\n" +
                        "2. Slowly wave your phone in a figure-8 pattern 3–4 times while tilting your wrist.\n" +
                        "3. Normal Earth magnetic field strength is roughly 25–65 µT.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        }
    )
}
