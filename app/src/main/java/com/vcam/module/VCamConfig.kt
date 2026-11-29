package com.vcam.module

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor

data class VCamSettings(
    val enabled: Boolean,
    val loop: Boolean,
    val mediaType: String // "video" or "image"
)

object VCamConfig {
    const val PREFS_NAME = "vcam_prefs"
    const val KEY_ENABLED = "enabled"
    const val KEY_LOOP = "loop"
    const val KEY_MEDIA_TYPE = "media_type"
    const val KEY_MEDIA_NAME = "media_name"

    const val MEDIA_TYPE_VIDEO = "video"
    const val MEDIA_TYPE_IMAGE = "image"

    const val VIDEO_FILENAME = "virtual.mp4"
    const val IMAGE_FILENAME = "virtual.jpg"

    const val AUTHORITY = "com.vcam.module.provider"
    val CONFIG_URI: Uri = Uri.parse("content://$AUTHORITY/config")
    val MEDIA_URI: Uri = Uri.parse("content://$AUTHORITY/media")

    fun loadFromProvider(context: Context): VCamSettings? {
        return try {
            context.contentResolver.query(CONFIG_URI, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val enabled = cursor.getInt(cursor.getColumnIndexOrThrow(KEY_ENABLED)) == 1
                    val loop = cursor.getInt(cursor.getColumnIndexOrThrow(KEY_LOOP)) == 1
                    val mediaType = cursor.getString(cursor.getColumnIndexOrThrow(KEY_MEDIA_TYPE))
                        ?: MEDIA_TYPE_VIDEO
                    VCamSettings(enabled, loop, mediaType)
                } else {
                    null
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun openMediaFd(context: Context): ParcelFileDescriptor? {
        return try {
            context.contentResolver.openFileDescriptor(MEDIA_URI, "r")
        } catch (_: Throwable) {
            null
        }
    }
}
