package com.scanly.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.scanly.app.data.Prefs
import java.io.File

val Brand = Color(0xFF3D5AFE)
val BrandDark = Color(0xFF2536C9)
val Mint = Color(0xFF00D9A5)
val BrandGradient = Brush.linearGradient(listOf(Color(0xFF4F6BFF), Color(0xFF7B4DFF)))

private val Light = lightColorScheme(
    primary = Brand, onPrimary = Color.White, primaryContainer = Color(0xFFE3E8FF), onPrimaryContainer = Color(0xFF0B1B7A),
    secondary = Mint, background = Color(0xFFF5F6FB), surface = Color.White, surfaceVariant = Color(0xFFEEF0F8),
    onSurface = Color(0xFF14172B), onSurfaceVariant = Color(0xFF5B6078), outlineVariant = Color(0xFFDDE0EE),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF8C9EFF), onPrimary = Color(0xFF0B1B7A), primaryContainer = Color(0xFF26338F), onPrimaryContainer = Color(0xFFE3E8FF),
    secondary = Mint, background = Color(0xFF0E1018), surface = Color(0xFF171A26), surfaceVariant = Color(0xFF212536),
    onSurface = Color(0xFFE8EAF6), onSurfaceVariant = Color(0xFFA2A8C3), outlineVariant = Color(0xFF30344A),
)

@Composable
fun ScanlyTheme(content: @Composable () -> Unit) {
    val dark = when (Prefs.theme) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        shapes = Shapes(small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(24.dp)),
        content = content,
    )
}

/** Loads a page image from disk and reloads whenever the file changes. */
@Composable
fun FileImage(file: File, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop, version: Long = file.lastModified()) {
    val ctx = LocalContext.current
    AsyncImage(
        model = ImageRequest.Builder(ctx).data(file).memoryCacheKey("${file.path}@$version")
            .diskCachePolicy(CachePolicy.DISABLED).crossfade(true).build(),
        contentDescription = null, modifier = modifier, contentScale = scale,
    )
}

@Composable
fun GradientBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.background(BrandGradient)) { content() }
}

fun Modifier.card(): Modifier = this.clip(RoundedCornerShape(16.dp))
