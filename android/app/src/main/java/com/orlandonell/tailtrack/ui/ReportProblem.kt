package com.orlandonell.tailtrack.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.orlandonell.tailtrack.AppContainer
import com.orlandonell.tailtrack.BuildConfig
import com.orlandonell.tailtrack.data.AppLog
import com.orlandonell.tailtrack.domain.ProblemReport
import com.orlandonell.tailtrack.ui.theme.TailTheme
import java.io.File
import java.util.Locale

fun buildProblemReport(container: AppContainer): ProblemReport {
    val s = container.tracker.state.value
    val flight = s.flight?.let { "${it.tailNumber} · ${it.routeTitle} (${s.phase.label})" }
    return ProblemReport(
        deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
        androidVersion = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        appVersion = BuildConfig.VERSION_NAME, appBuild = BuildConfig.VERSION_CODE.toString(),
        language = Locale.getDefault().toLanguageTag(), isPro = container.pro.isPro.value, trackedFlight = flight,
    )
}

/**
 * "Report a Problem": shows what will be sent, lets the user attach a screenshot, then opens their email app with
 * the message prefilled (ACTION_SEND). With no email app it falls back to the share sheet, and a copy button.
 * There is deliberately no shake gesture: the user always opens this themselves.
 */
@Composable
fun ReportProblemDialog(onDismiss: () -> Unit) {
    val container = rememberContainer()
    val ctx = LocalContext.current
    val c = TailTheme.colors
    val isPro by container.pro.isPro.collectAsState()   // recompose if entitlement changes
    val report = remember(isPro) { buildProblemReport(container) }
    var includeLog by remember { mutableStateOf(true) }
    var screenshot by remember { mutableStateOf<Uri?>(null) }
    var copied by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { screenshot = it }

    AlertDialog(onDismiss, title = { Text("Report a Problem") },
        text = { androidx.compose.foundation.layout.Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("This opens an email to ${ProblemReport.RECIPIENT} with the details below filled in. You'll see everything and tap Send yourself.")
            Text(report.details, Modifier.padding0(), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = c.secondary)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Attach recent app log", Modifier.weight(1f)); Switch(includeLog, { includeLog = it })
            }
            Text("The last 200 lines of TailTrack's activity log: times and short events only. No names, locations, photos or logbook entries.",
                style = MaterialTheme.typography.bodySmall, color = c.secondary)
            TextButton({ picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                Text(if (screenshot == null) "Attach a screenshot (optional)" else "Screenshot attached — choose a different one") }
            if (screenshot != null) TextButton({ screenshot = null }) { Text("Remove screenshot") }
            TextButton({ copy(ctx, report.plainText(if (includeLog) AppLog.recentText() else null)); copied = true }) {
                Text(if (copied) "Copied to the clipboard" else "Copy the report instead") }
        } },
        confirmButton = { TextButton({ AppLog.flush(); send(ctx, report, includeLog, screenshot); onDismiss() }) { Text("Write the Email") } },
        dismissButton = { TextButton(onDismiss) { Text("Close") } })
}

private fun Modifier.padding0(): Modifier = this.then(Modifier.padding(vertical = 8.dp))

private fun copy(ctx: Context, text: String) {
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("TailTrack problem report", text))
}

/** Writes attachments to the cache and opens an email app; falls back to the share sheet, then the clipboard. */
private fun send(ctx: Context, report: ProblemReport, includeLog: Boolean, screenshot: Uri?) {
    val dir = File(ctx.cacheDir, "shared").apply { mkdirs() }
    val uris = ArrayList<Uri>()
    fun share(f: File) = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
    if (includeLog) uris += share(File(dir, ProblemReport.LOG_FILE_NAME).also { it.writeText(AppLog.recentText()) })
    if (screenshot != null) runCatching {
        val bmp = ctx.contentResolver.openInputStream(screenshot)?.use { BitmapFactory.decodeStream(it) }
        if (bmp != null) {
            val scale = (1600f / maxOf(bmp.width, bmp.height)).coerceAtMost(1f)
            val out = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
            val f = File(dir, "screenshot.jpg"); f.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 70, it) }
            uris += share(f)
        }
    }
    val intent = (if (uris.size > 1) Intent(Intent.ACTION_SEND_MULTIPLE) else Intent(Intent.ACTION_SEND)).apply {
        type = "message/rfc822"   // email apps only
        putExtra(Intent.EXTRA_EMAIL, arrayOf(ProblemReport.RECIPIENT))
        putExtra(Intent.EXTRA_SUBJECT, report.subject)
        putExtra(Intent.EXTRA_TEXT, report.body)
        when (uris.size) {
            0 -> {}
            1 -> putExtra(Intent.EXTRA_STREAM, uris[0])
            else -> putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        if (uris.isNotEmpty()) {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri("attachments", uris[0]).also { cd -> uris.drop(1).forEach { cd.addItem(ClipData.Item(it)) } }
        }
    }
    try {
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        // No email app: share sheet with the same information, and the text is on the clipboard too.
        copy(ctx, report.plainText(if (includeLog) AppLog.recentText() else null))
        val plain = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, report.subject)
            .putExtra(Intent.EXTRA_TEXT, report.plainText(if (includeLog) AppLog.recentText() else null))
        ctx.startActivity(Intent.createChooser(plain, "Send problem report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
