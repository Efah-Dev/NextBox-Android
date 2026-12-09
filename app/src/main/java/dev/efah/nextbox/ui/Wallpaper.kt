package dev.efah.nextbox.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import dev.efah.nextbox.data.Prefs
import dev.efah.nextbox.ui.theme.Nb
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * How solid the cards are ([NbCard] with its default colour): below 1 while a
 * background picture shows through them (设置 → 外观 → 背景图片).
 */
val LocalCardAlpha = staticCompositionLocalOf { 1f }

/**
 * The background picture: a copy of the chosen picture in the app's files,
 * made smaller to the screen (Prefs.bgImage holds its path), drawn under every
 * page in place of the coloured lights (see GlowBackground).
 */
object Wallpaper {
    /** The longest side the copy keeps: sharp on any phone, light to draw. */
    private const val MAX_SIDE = 2400

    /** Copies the picture at uri into the app's files and sets it; the path, or an error. */
    suspend fun import(context: Context, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val side = maxOf(bounds.outWidth, bounds.outHeight)
            require(side > 0) { T("无法读取这张图片") }
            var sample = 1
            while (side / (sample * 2) >= MAX_SIDE) sample *= 2
            val bmp = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: error(T("无法读取这张图片"))
            val scale = MAX_SIDE.toFloat() / maxOf(bmp.width, bmp.height)
            val out = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
            val dir = File(context.filesDir, "background").apply { mkdirs() }
            val file = File(dir, "background-${System.currentTimeMillis()}.jpg")
            file.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            dir.listFiles()?.filter { it != file }?.forEach { it.delete() }
            file.absolutePath
        }.onSuccess { Prefs.setBgImage(it) }
    }

    /** Removes the picture. */
    fun clear(context: Context) {
        File(context.filesDir, "background").listFiles()?.forEach { it.delete() }
        Prefs.setBgImage("")
    }
}

/** The background picture, cropped to the screen; null while there is none (or it cannot be read). */
@Composable
fun rememberWallpaper(): ImageBitmap? {
    val path by Prefs.bgImage.collectAsState()
    val bmp by produceState<ImageBitmap?>(null, path) {
        value = if (path.isEmpty()) null else withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
        }
    }
    return bmp
}

/** Draws the background picture: blurred as set (Android 12+), a little darker in the dark theme. */
@Composable
fun WallpaperLayer(bitmap: ImageBitmap, modifier: Modifier = Modifier) {
    val c = Nb.c
    val blur by Prefs.bgBlur.collectAsState()
    val radius = when (blur) {
        "none" -> 0.dp
        "strong" -> 24.dp
        else -> 8.dp
    }
    Box(modifier.fillMaxSize().background(c.bg)) {
        Image(
            bitmap, null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().let { if (radius > 0.dp && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) it.blur(radius) else it },
        )
        if (c.dark) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)))
    }
}
