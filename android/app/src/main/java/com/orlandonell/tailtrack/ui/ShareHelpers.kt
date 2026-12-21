package com.orlandonell.tailtrack.ui

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** Writes content to the cache and opens the Android share sheet via FileProvider. */
object ShareHelpers {
    fun shareFile(context: Context, name: String, mime: String, write: (File) -> Unit) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(dir, name).also(write)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun shareText(context: Context, name: String, text: String, mime: String = "text/plain") =
        shareFile(context, name, mime) { it.writeText(text) }
}
