package com.potesnroll.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import java.io.File

/** Réduit les photos avant envoi sur le forum (JPEG, côté max réglable, orientation corrigée). */
object Photos {
    private const val SMALL_ENOUGH = 700 * 1024L
    private val IMAGE_TYPES = setOf("image/jpeg", "image/jpg", "image/png", "image/webp", "image/heic", "image/heif")

    fun enabled(ctx: Context) = Prefs.bool(ctx, "photo_compress", true)
    fun maxSide(ctx: Context) = Prefs.string(ctx, "photo_max")?.toIntOrNull() ?: 2048

    fun dir(ctx: Context) = File(ctx.cacheDir, "images").apply { mkdirs() }

    /** Supprime les photos préparées de plus d'un jour. */
    fun cleanup(ctx: Context) {
        val limit = System.currentTimeMillis() - 24 * 3600 * 1000L
        dir(ctx).listFiles()?.filter { it.lastModified() < limit }?.forEach { it.delete() }
    }

    fun process(ctx: Context, uris: Array<Uri>): Array<Uri> {
        val max = maxSide(ctx)
        return uris.mapIndexed { i, u ->
            try {
                compress(ctx, u, max, i)
            } catch (_: Throwable) {
                u
            }
        }.toTypedArray()
    }

    /**
     * Fichiers reçus d'une autre appli (« Partager ») : copiés dans le cache de l'appli, réduits
     * si ce sont des photos, car l'accès accordé par l'autre appli est temporaire.
     */
    fun importShared(ctx: Context, uris: List<Uri>): Array<Uri> {
        val max = maxSide(ctx)
        return uris.mapIndexedNotNull { i, u ->
            try {
                val done = if (enabled(ctx)) compress(ctx, u, max, i) else u
                if (done != u) done else copy(ctx, u, i)
            } catch (_: Throwable) {
                try {
                    copy(ctx, u, i)
                } catch (_: Throwable) {
                    null
                }
            }
        }.toTypedArray()
    }

    private fun copy(ctx: Context, uri: Uri, index: Int): Uri {
        val raw = displayName(ctx, uri) ?: "fichier_$index"
        val name = raw.replace(Regex("[^A-Za-z0-9._-]"), "_").takeLast(60).ifEmpty { "fichier_$index" }
        val out = File(dir(ctx), "${System.currentTimeMillis() % 100000}_${index}_$name")
        ctx.contentResolver.openInputStream(uri)!!.use { input -> out.outputStream().use { input.copyTo(it) } }
        return FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", out)
    }

    private fun displayName(ctx: Context, uri: Uri): String? = try {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }

    private fun size(ctx: Context, uri: Uri): Long = try {
        ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
    } catch (_: Exception) {
        -1L
    }

    private fun compress(ctx: Context, uri: Uri, max: Int, index: Int): Uri {
        val cr = ctx.contentResolver
        val mime = cr.getType(uri)?.lowercase()
        if (mime != null && mime !in IMAGE_TYPES) return uri // GIF, vidéos, documents : intacts

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return uri
        val bytes = size(ctx, uri)
        if (maxOf(w, h) <= max && bytes in 0..SMALL_ENOUGH) return uri

        var sample = 1
        while (maxOf(w, h) / (sample * 2) >= max) sample *= 2
        var bmp = cr.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return uri

        val scale = max.toFloat() / maxOf(bmp.width, bmp.height)
        if (scale < 1f) {
            val scaled = Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
            if (scaled != bmp) bmp.recycle()
            bmp = scaled
        }

        val orientation = try {
            cr.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees != 0f) {
            val m = Matrix().apply { postRotate(degrees) }
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (rotated != bmp) bmp.recycle()
            bmp = rotated
        }

        // JPEG n'a pas de transparence : fond blanc pour les PNG transparents
        if (bmp.hasAlpha()) {
            val flat = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
            Canvas(flat).apply { drawColor(Color.WHITE); drawBitmap(bmp, 0f, 0f, null) }
            bmp.recycle()
            bmp = flat
        }

        val base = (displayName(ctx, uri) ?: "photo").substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9_-]"), "_").take(40).ifEmpty { "photo" }
        val out = File(dir(ctx), "${base}_${System.currentTimeMillis() % 100000}_$index.jpg")
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        bmp.recycle()

        // Si la version « compressée » est plus lourde (rare), on garde l'originale
        if (bytes > 0 && out.length() >= bytes && maxOf(w, h) <= max) {
            out.delete(); return uri
        }
        return FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", out)
    }
}
