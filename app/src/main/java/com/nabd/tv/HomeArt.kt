package com.nabd.tv

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Scale
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileNotFoundException

/**
 * Pictures of the tiles on the Android TV home screen. The launcher would otherwise fetch them from the provider itself, and an
 * unreachable or refused picture stays an empty tile; so the app saves a small copy and [HomeArtProvider] hands it over.
 */
object HomeArt {
    /** [wide] = landscape picture, so the tile gets a frame of the same shape. */
    data class Art(val uri: Uri, val wide: Boolean)

    private const val KEEP_MS = 30L * 24 * 60 * 60_000
    private val NAME = Regex("[0-9a-f]{24}\\.(jpg|png)")

    /** Only names this app writes: the provider is open to other apps and must never reach another file. */
    fun validName(name: String?): Boolean = name != null && NAME.matches(name)

    fun dir(ctx: Context) = File(ctx.filesDir, "home_art")

    /** Saved copies of [urls]; the ones that could not be loaded are missing from the result. */
    suspend fun load(ctx: Context, urls: List<String>): Map<String, Art> = coroutineScope {
        val gate = Semaphore(4)
        urls.filter { it.startsWith("http") }.distinct()
            .map { u -> async { gate.withPermit { u to one(ctx, u) } } }.awaitAll()
            .mapNotNull { (u, a) -> a?.let { u to it } }.toMap()
    }

    private suspend fun one(ctx: Context, url: String): Art? {
        val base = WatchNext.keyOf(url)
        listOf("$base.jpg", "$base.png").map { File(dir(ctx), it) }.firstOrNull { it.length() > 0 }?.let { f ->
            f.setLastModified(System.currentTimeMillis())
            return art(ctx, f)
        }
        val req = ImageRequest.Builder(ctx).data(cardSized(url)).size(480, 480).scale(Scale.FILL)
            .allowHardware(false).memoryCachePolicy(CachePolicy.DISABLED).build()
        val pic = withTimeoutOrNull(12_000) { ctx.imageLoader.execute(req).drawable } ?: return null
        return runCatching {
            val bmp = pic.toBitmap()
            dir(ctx).mkdirs()
            val f = File(dir(ctx), base + if (bmp.hasAlpha()) ".png" else ".jpg")
            val tmp = File.createTempFile("art", null, dir(ctx))
            tmp.outputStream().use { bmp.compress(if (bmp.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 88, it) }
            if (tmp.renameTo(f)) art(ctx, f) else { tmp.delete(); null }
        }.getOrNull()
    }

    private fun art(ctx: Context, f: File): Art {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        return Art(Uri.parse("content://${ctx.packageName}.homeart/${f.name}"), o.outWidth > o.outHeight)
    }

    /** Copies no tile has asked for in a month. */
    fun clean(ctx: Context) {
        val old = System.currentTimeMillis() - KEEP_MS
        dir(ctx).listFiles()?.forEach { if (it.lastModified() < old) it.delete() }
    }
}

/** Read-only door to the pictures in [HomeArt.dir], for the launcher. */
class HomeArtProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val name = uri.lastPathSegment
        val ctx = context
        if (mode != "r" || ctx == null || !HomeArt.validName(name)) throw FileNotFoundException()
        return ParcelFileDescriptor.open(File(HomeArt.dir(ctx), name!!), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri) = if (uri.lastPathSegment?.endsWith(".png") == true) "image/png" else "image/jpeg"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
}
