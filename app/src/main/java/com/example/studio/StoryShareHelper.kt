package com.example.studio

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.StoryProject
import java.io.File

object StoryShareHelper {

    fun shareMovie(context: Context, project: StoryProject): Boolean {
        val file = File(project.videoPath)
        if (!file.exists()) return false
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val captionText = buildString {
            if (project.title.isNotBlank()) appendLine(project.title)
            if (project.caption.isNotBlank()) appendLine(project.caption)
            if (project.hashtags.isNotBlank()) append(project.hashtags)
        }.trim()

        // Copy caption to clipboard too, since TikTok/Instagram sometimes ignore EXTRA_TEXT for videos
        if (captionText.isNotBlank()) {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("Film Caption", captionText))
        }

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            if (captionText.isNotBlank()) {
                putExtra(Intent.EXTRA_TEXT, captionText)
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(context.contentResolver, project.title, uri)
        }
        val chooser = Intent.createChooser(shareIntent, "Sangira video MP4 ku mbuga zawe").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    fun shareMovieToPlatform(
        context: Context,
        project: StoryProject,
        platform: RogPublishPlatform,
    ): Boolean {
        val file = File(project.videoPath)
        if (!file.exists()) return false
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val captionText = buildString {
            if (project.title.isNotBlank()) appendLine(project.title)
            if (project.caption.isNotBlank()) appendLine(project.caption)
            if (project.hashtags.isNotBlank()) append(project.hashtags)
        }.trim()

        if (captionText.isNotBlank()) {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("${platform.label} Caption", captionText))
        }

        val targetedIntent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            if (captionText.isNotBlank()) putExtra(Intent.EXTRA_TEXT, captionText)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            clipData = ClipData.newUri(context.contentResolver, project.title, uri)
            `package` = platform.packageHint
        }
        val launchedDirect = runCatching {
            context.startActivity(targetedIntent)
            true
        }.getOrDefault(false)
        if (launchedDirect) return true
        return shareMovie(context, project)
    }

    fun playMovie(context: Context, project: StoryProject): Boolean {
        val file = File(project.videoPath)
        if (!file.exists()) return false
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(viewIntent)
            true
        }.getOrDefault(false)
    }
}
