package com.vcam.module

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.vcam.module.databinding.ActivityMainBinding
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val pickVideoLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { importMedia(it, VCamConfig.MEDIA_TYPE_VIDEO) }
        }

    private val pickImageLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { importMedia(it, VCamConfig.MEDIA_TYPE_IMAGE) }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val prefs = getSharedPreferences(VCamConfig.PREFS_NAME, Context.MODE_PRIVATE)
        binding.switchEnable.isChecked = prefs.getBoolean(VCamConfig.KEY_ENABLED, false)
        binding.switchLoop.isChecked = prefs.getBoolean(VCamConfig.KEY_LOOP, true)
        updateMediaLabel(
            prefs.getString(VCamConfig.KEY_MEDIA_TYPE, null),
            prefs.getString(VCamConfig.KEY_MEDIA_NAME, null)
        )

        binding.switchEnable.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(VCamConfig.KEY_ENABLED, isChecked).apply()
        }

        binding.switchLoop.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(VCamConfig.KEY_LOOP, isChecked).apply()
        }

        binding.btnPickVideo.setOnClickListener {
            pickVideoLauncher.launch(arrayOf("video/*"))
        }

        binding.btnPickImage.setOnClickListener {
            pickImageLauncher.launch(arrayOf("image/*"))
        }

        binding.btnOpenLspatch.setOnClickListener {
            openLspatchOrDownload()
        }
    }

    private fun openLspatchOrDownload() {
        val launchIntent = packageManager.getLaunchIntentForPackage("org.lsposed.lspatch")
        if (launchIntent != null) {
            startActivity(launchIntent)
        } else {
            val browserIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://github.com/JingMatrix/LSPatch/releases")
            )
            startActivity(browserIntent)
        }
    }

    private fun importMedia(uri: Uri, mediaType: String) {
        val targetName = if (mediaType == VCamConfig.MEDIA_TYPE_IMAGE) {
            VCamConfig.IMAGE_FILENAME
        } else {
            VCamConfig.VIDEO_FILENAME
        }
        val destFile = File(filesDir, targetName)

        try {
            contentResolver.openInputStream(uri)?.use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: error("Unable to open selected file")

            val displayName = resolveDisplayName(uri) ?: targetName
            getSharedPreferences(VCamConfig.PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString(VCamConfig.KEY_MEDIA_TYPE, mediaType)
                .putString(VCamConfig.KEY_MEDIA_NAME, displayName)
                .apply()

            updateMediaLabel(mediaType, displayName)
            Toast.makeText(this, "Saved $displayName", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Failed to import: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }

    private fun updateMediaLabel(mediaType: String?, name: String?) {
        binding.tvSelectedMedia.text = if (mediaType != null && name != null) {
            "Selected ($mediaType): $name"
        } else {
            "No media selected"
        }
    }
}
