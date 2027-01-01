package com.example.cloudnest.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.cloudnest.CloudNestApp
import com.example.cloudnest.R
import com.example.cloudnest.data.Category
import com.example.cloudnest.data.CloudFile
import com.example.cloudnest.data.ThumbCache
import java.text.DateFormat
import java.util.Date
import java.util.Locale

fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes / 1024.0
    var i = 0
    while (value >= 1024 && i < units.lastIndex) {
        value /= 1024
        i++
    }
    return String.format(Locale.getDefault(), "%.1f %s", value, units[i])
}

fun formatDateTime(ms: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

fun fileIcon(mime: String): ImageVector = when {
    mime.startsWith("image/") -> Icons.Filled.Image
    mime.startsWith("video/") -> Icons.Filled.Movie
    mime.startsWith("audio/") -> Icons.Filled.AudioFile
    mime == "application/pdf" -> Icons.Filled.PictureAsPdf
    mime.contains("zip") || mime.contains("compressed") || mime.contains("rar") -> Icons.Filled.FolderZip
    else -> Icons.Filled.InsertDriveFile
}

fun Category.icon(): ImageVector = when (this) {
    Category.PHOTO -> Icons.Filled.Image
    Category.VIDEO -> Icons.Filled.Movie
    Category.AUDIO -> Icons.Filled.AudioFile
    Category.DOCUMENT -> Icons.Filled.Description
    Category.APP -> Icons.Filled.Android
    Category.ARCHIVE -> Icons.Filled.FolderZip
    Category.OTHER -> Icons.Filled.InsertDriveFile
}

@Composable
fun Category.label(): String = stringResource(
    when (this) {
        Category.PHOTO -> R.string.cat_photo
        Category.VIDEO -> R.string.cat_video
        Category.AUDIO -> R.string.cat_audio
        Category.DOCUMENT -> R.string.cat_doc
        Category.APP -> R.string.cat_app
        Category.ARCHIVE -> R.string.cat_archive
        Category.OTHER -> R.string.cat_other
    }
)

/** Thumbnail that is fetched from Telegram once, cached, and faded in. */
@Composable
fun CloudThumb(
    file: CloudFile,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
) {
    val app = LocalContext.current.applicationContext as CloudNestApp
    val bitmap by produceState<ImageBitmap?>(null, file.thumbId) {
        value = ThumbCache.load(app, app.api, file.thumbId)
    }
    val loaded = bitmap
    val fade by animateFloatAsState(if (loaded != null) 1f else 0f, tween(300), label = "thumb")
    Box(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            file.category.icon(),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
            modifier = Modifier.alpha(1f - fade),
        )
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(fade),
            )
            if (file.category == Category.VIDEO) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .size(28.dp)
                        .background(Color(0x99000000), CircleShape),
                )
            }
        }
    }
}

@Composable
fun PulseDot(active: Boolean, color: Color, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val ringScale by transition.animateFloat(
        initialValue = 1f,
        targetValue = 2.4f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart),
        label = "scale",
    )
    val ringAlpha by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart),
        label = "alpha",
    )
    Box(modifier.size(16.dp), contentAlignment = Alignment.Center) {
        if (active) {
            Box(
                Modifier
                    .size(8.dp)
                    .scale(ringScale)
                    .alpha(ringAlpha)
                    .background(color, CircleShape)
            )
        }
        Box(
            Modifier
                .size(8.dp)
                .background(color, CircleShape)
        )
    }
}

@Composable
fun CountUpText(target: Int, style: TextStyle, color: Color = Color.Unspecified) {
    val value by animateIntAsState(target, tween(900), label = "count")
    Text(value.toString(), style = style, color = color)
}

/** A ring that fills with [progress], or spins when [progress] is null. */
@Composable
fun ProgressRing(
    progress: Float?,
    modifier: Modifier,
    trackColor: Color,
    color: Color,
    strokeWidth: Dp = 10.dp,
    content: @Composable () -> Unit,
) {
    val animated by animateFloatAsState(progress ?: 0f, tween(600), label = "ring")
    val spin by rememberInfiniteTransition(label = "spin").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)),
        label = "rotation",
    )
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(
            Modifier
                .fillMaxSize()
                .padding(strokeWidth / 2)
        ) {
            val stroke = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
            drawArc(trackColor, 0f, 360f, false, Offset.Zero, size, style = stroke)
            if (progress == null) {
                drawArc(color, spin, 100f, false, Offset.Zero, size, style = stroke)
            } else {
                drawArc(color, -90f, 360f * animated, false, Offset.Zero, size, style = stroke)
            }
        }
        content()
    }
}

@Composable
fun NameDialog(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text(stringResource(R.string.field_name)) },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text.trim()) }, enabled = text.isNotBlank()) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.action_delete)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
fun ConfirmActionDialog(
    title: String,
    body: String,
    action: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

fun Color.darken(factor: Float): Color = Color(red * factor, green * factor, blue * factor, alpha)

fun Category.color(): Color = when (this) {
    Category.PHOTO -> Color(0xFFF472B6)
    Category.VIDEO -> Color(0xFFA78BFA)
    Category.AUDIO -> Color(0xFF38BDF8)
    Category.DOCUMENT -> Color(0xFF34D399)
    Category.APP -> Color(0xFFFB923C)
    Category.ARCHIVE -> Color(0xFFFBBF24)
    Category.OTHER -> Color(0xFF94A3B8)
}

/** A rounded card with a gradient hairline border. A tappable card springs in slightly when pressed. */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    val line = MaterialTheme.colorScheme.outlineVariant
    val hairline = Brush.linearGradient(listOf(line.copy(alpha = 0.9f), line.copy(alpha = 0.2f)))
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && onClick != null) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 500f),
        label = "press",
    )
    val tap = if (onClick != null) {
        Modifier
            .clip(shape)
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick)
    } else {
        Modifier
    }
    Surface(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(tap),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, hairline),
    ) {
        Column(content = content)
    }
}

/** Two soft glows in the accent colours behind the whole app. */
fun Modifier.aurora(primary: Color, second: Color): Modifier = drawBehind {
    drawRect(
        Brush.radialGradient(
            colors = listOf(primary.copy(alpha = 0.16f), Color.Transparent),
            center = Offset(size.width * 0.1f, size.height * 0.02f),
            radius = size.width * 0.9f,
        )
    )
    drawRect(
        Brush.radialGradient(
            colors = listOf(second.copy(alpha = 0.12f), Color.Transparent),
            center = Offset(size.width * 0.95f, size.height * 0.75f),
            radius = size.width * 0.85f,
        )
    )
}

/** A light band that sweeps across the surface while [enabled]. Costs nothing when it is off. */
@Composable
fun Modifier.shimmerSweep(enabled: Boolean): Modifier {
    if (!enabled) return this
    val transition = rememberInfiniteTransition(label = "shimmer")
    val x by transition.animateFloat(
        initialValue = -0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(tween(3200, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmerX",
    )
    return drawWithContent {
        drawContent()
        val start = x * size.width
        drawRect(
            Brush.linearGradient(
                colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.12f), Color.Transparent),
                start = Offset(start, 0f),
                end = Offset(start + size.width * 0.35f, size.height),
            )
        )
    }
}

/** A check mark that draws itself. */
@Composable
fun AnimatedCheck(color: Color, modifier: Modifier = Modifier, strokeWidth: Dp = 4.dp) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(650, easing = FastOutSlowInEasing)) }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.18f, h * 0.54f)
            lineTo(w * 0.42f, h * 0.76f)
            lineTo(w * 0.82f, h * 0.28f)
        }
        val measure = PathMeasure()
        measure.setPath(path, false)
        val visible = Path()
        measure.getSegment(0f, measure.length * progress.value, visible, true)
        drawPath(visible, color, style = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** A rounded square with a solid gradient and a white icon. */
@Composable
fun GradientBadge(icon: ImageVector, color: Color, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(size / 3))
            .background(Brush.linearGradient(listOf(color, color.darken(0.65f)))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(size / 2))
    }
}

/** A small rounded square with a tinted icon, used as the leading mark of cards and rows. */
@Composable
fun IconBadge(icon: ImageVector, tint: Color, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(size / 3))
            .background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size / 2))
    }
}
