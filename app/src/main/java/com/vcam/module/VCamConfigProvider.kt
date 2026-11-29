package com.vcam.module

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

class VCamConfigProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val ctx = context ?: return null
        if (uri.lastPathSegment != "config") return null

        val prefs = ctx.getSharedPreferences(VCamConfig.PREFS_NAME, Context.MODE_PRIVATE)
        val enabled = if (prefs.getBoolean(VCamConfig.KEY_ENABLED, false)) 1 else 0
        val loop = if (prefs.getBoolean(VCamConfig.KEY_LOOP, true)) 1 else 0
        val mediaType = prefs.getString(VCamConfig.KEY_MEDIA_TYPE, VCamConfig.MEDIA_TYPE_VIDEO)
            ?: VCamConfig.MEDIA_TYPE_VIDEO

        return MatrixCursor(
            arrayOf(VCamConfig.KEY_ENABLED, VCamConfig.KEY_LOOP, VCamConfig.KEY_MEDIA_TYPE)
        ).apply {
            addRow(arrayOf(enabled, loop, mediaType))
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        if (uri.lastPathSegment != "media") return null

        val prefs = ctx.getSharedPreferences(VCamConfig.PREFS_NAME, Context.MODE_PRIVATE)
        val mediaType = prefs.getString(VCamConfig.KEY_MEDIA_TYPE, VCamConfig.MEDIA_TYPE_VIDEO)
        val fileName = if (mediaType == VCamConfig.MEDIA_TYPE_IMAGE) {
            VCamConfig.IMAGE_FILENAME
        } else {
            VCamConfig.VIDEO_FILENAME
        }

        val file = File(ctx.filesDir, fileName)
        if (!file.exists()) {
            throw FileNotFoundException("VCam media file not found: ${file.absolutePath}")
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0
}
