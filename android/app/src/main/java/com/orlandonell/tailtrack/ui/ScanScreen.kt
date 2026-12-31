package com.orlandonell.tailtrack.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import com.orlandonell.tailtrack.data.LogbookScanner
import com.orlandonell.tailtrack.domain.Format
import com.orlandonell.tailtrack.domain.LogbookScanParser
import com.orlandonell.tailtrack.domain.NNumber
import com.orlandonell.tailtrack.domain.ScannedEntry
import com.orlandonell.tailtrack.model.Flight
import com.orlandonell.tailtrack.ui.theme.TailTheme
import kotlinx.coroutines.launch

/** Photograph a paper logbook page; on-device ML Kit text recognition turns its rows into logbook entries. */
@Composable
fun ScanScreen(nav: NavController) {
    val container = rememberContainer()
    val ctx = LocalContext.current
    val c = TailTheme.colors
    val scope = rememberCoroutineScope()
    var camera by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var scanned by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val entries = remember { mutableStateListOf<ScannedEntry>() }

    fun process(bmp: Bitmap) = scope.launch {
        scanning = true; error = null; camera = false
        try {
            val rows = LogbookScanner.recognizeRows(bmp)
            entries.clear(); entries += LogbookScanParser.parse(rows, { container.airports.lookup(it) })
            scanned = true
            if (entries.isEmpty()) error = "No logbook rows were recognised. Try a flatter, brighter photo with the table filling the frame."
        } catch (e: Exception) { error = "Couldn't read that image." }
        scanning = false
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            if (bmp != null) process(bmp) else error = "Couldn't open that image."
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) camera = true else error = "Camera access is off. Choose a photo from your gallery instead." }

    TailScreen("Scan Logbook Page", onBack = { nav.popBackStack() }, actions = {
        val n = entries.count { it.include }
        TextButton({
            val ids = ArrayList<String>()
            entries.filter { it.include }.forEach { e ->
                val f = Flight(tailNumber = NNumber.normalize(e.tailNumber), departure = container.airports.lookup(e.fromIdent), destination = container.airports.lookup(e.toIdent),
                    startedTracking = e.date, takeoffTime = if (e.hours > 0) e.date else null,
                    landingTime = if (e.hours > 0) e.date + (e.hours * 3_600_000).toLong() else null, notes = "Imported from logbook scan.")
                container.logbook.add(f); ids += f.id
            }
            container.pathFinder.findPaths(ids)
            nav.popBackStack()
        }, enabled = n > 0) { Text("Import $n") }
    }) {
        Spacer(Modifier.height(8.dp))
        if (camera) {
            CameraCapture(onCaptured = { process(it) }, onError = { error = it; camera = false })
        } else {
            TailCard {
                Text("Photograph a page of your paper logbook. Text is read on your phone — the photo never leaves it.", color = c.ink)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) camera = true else permission.launch(Manifest.permission.CAMERA) }) { Text("Take photo") }
                    OutlinedButton({ gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("Choose photo") }
                }
            }
        }
        if (scanning) Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.height(20.dp).width(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("Reading the page…", color = c.secondary) }
        error?.let { Text(it, Modifier.padding(8.dp), color = MaterialTheme.colorScheme.error) }
        if (scanned && !scanning && entries.isNotEmpty()) {
            SectionTitle("Review ${entries.size} entries")
            entries.forEachIndexed { i, e ->
                TailCard(modifier = Modifier.padding(bottom = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(e.include, { entries[i] = e.copy(include = it) })
                        Text(Format.date(e.date), fontWeight = FontWeight.SemiBold, color = c.ink)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(e.tailNumber, { entries[i] = e.copy(tailNumber = it.uppercase()) }, Modifier.weight(1f), label = { Text("Tail") }, singleLine = true)
                        OutlinedTextField("%.1f".format(e.hours), { entries[i] = e.copy(hours = it.toDoubleOrNull() ?: e.hours) }, Modifier.weight(0.7f), label = { Text("Hours") }, singleLine = true)
                    }
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(e.fromIdent, { entries[i] = e.copy(fromIdent = it.uppercase()) }, Modifier.weight(1f), label = { Text("From") }, singleLine = true)
                        OutlinedTextField(e.toIdent, { entries[i] = e.copy(toIdent = it.uppercase()) }, Modifier.weight(1f), label = { Text("To") }, singleLine = true)
                    }
                }
            }
            FooterNote("Check each row against the page before importing — handwriting is hard to read, and this is your logbook.")
        }
    }
}

@Composable
private fun CameraCapture(onCaptured: (Bitmap) -> Unit, onError: (String) -> Unit) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build() }
    Column {
        Box(Modifier.fillMaxWidth().height(460.dp).clip(RoundedCornerShape(18.dp))) {
            AndroidView(factory = { context ->
                PreviewView(context).also { view ->
                    val future = ProcessCameraProvider.getInstance(context)
                    future.addListener({
                        runCatching {
                            val provider = future.get()
                            val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                            provider.unbindAll()
                            provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                        }.onFailure { onError("Couldn't start the camera.") }
                    }, ContextCompat.getMainExecutor(context))
                }
            }, modifier = Modifier.fillMaxWidth().height(460.dp))
        }
        Button({
            capture.takePicture(ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val bmp = image.toBitmap()
                    val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(image.imageInfo.rotationDegrees.toFloat()) }, true)
                    image.close(); onCaptured(rotated)
                }
                override fun onError(exception: ImageCaptureException) { onError("Couldn't take the photo.") }
            })
        }, Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("Capture page") }
    }
}
