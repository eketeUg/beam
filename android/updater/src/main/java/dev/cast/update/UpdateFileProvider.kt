package dev.cast.update

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * Serves exactly one file, the downloaded update APK, to Android's package installer.
 * Read-only, not exported; access is granted per Intent.
 */
class UpdateFileProvider : ContentProvider() {
    companion object {
        const val NAME = "update.apk"
        fun file(ctx: android.content.Context) = File(File(ctx.cacheDir, "updates"), NAME)
        fun uri(ctx: android.content.Context): Uri = Uri.parse("content://${ctx.packageName}.updates/$NAME")
    }

    private fun target(uri: Uri): File {
        if (uri.lastPathSegment != NAME) throw FileNotFoundException(uri.toString())
        val f = file(context!!)
        if (!f.exists()) throw FileNotFoundException(uri.toString())
        return f
    }

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("read only")
        return ParcelFileDescriptor.open(target(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri) = "application/vnd.android.package-archive"

    override fun query(uri: Uri, projection: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor {
        val f = target(uri)
        return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf(NAME, f.length())) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}
