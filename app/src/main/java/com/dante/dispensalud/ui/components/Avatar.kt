package com.dante.dispensalud.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dante.dispensalud.ui.theme.DispensaludColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Iniciales de un nombre: primera letra de las dos primeras palabras. */
fun initialsOf(name: String): String = name.trim()
    .split(Regex("\\s+"))
    .filter { it.isNotEmpty() }
    .take(2)
    .joinToString("") { it.first().uppercase() }
    .ifEmpty { "?" }

/**
 * Avatar local: intenta mostrar la foto referenciada por URI y, si falta o falla,
 * muestra las iniciales. Nunca depende de enlaces remotos.
 */
@Composable
fun PatientAvatar(name: String, photo: String?, modifier: Modifier = Modifier, size: Dp = 52.dp, subject: String? = null) {
    val bitmap = if(subject==null) rememberUriBitmap(photo, maxSizePx = 256) else rememberPrivatePhoto(subject,photo)
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(DispensaludColors.PrimaryContainer.copy(alpha = 0.35f))
            .border(1.5.dp, DispensaludColors.Primary.copy(alpha = 0.6f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        } else {
            Text(
                text = initialsOf(name),
                color = DispensaludColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.36f).sp,
            )
        }
    }
}

/** Decodifica una imagen local (content:// o file://) reducida, fuera del hilo principal. */
@Composable
fun rememberUriBitmap(uri: String?, maxSizePx: Int = 1280): ImageBitmap? {
    val context = LocalContext.current
    require(maxSizePx > 0)
    var bitmap by remember(uri, maxSizePx) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uri, maxSizePx) {
        bitmap = if (uri.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            decodeSampled(context, Uri.parse(uri), maxSizePx)
        }?.asImageBitmap()
    }
    return bitmap
}

internal fun decodeSampled(context: Context, uri: Uri, maxSizePx: Int): Bitmap? {
    require(maxSizePx > 0)
    return try {
        if (uri.scheme != "content" && uri.scheme != "file" && uri.scheme != "android.resource") return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        if (bounds.outWidth > 16384 || bounds.outHeight > 16384 || bounds.outWidth.toLong()*bounds.outHeight > 67108864) return null
        var sample = 1
        while (bounds.outWidth / sample > maxSizePx || bounds.outHeight / sample > maxSizePx) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        null
    }
}
