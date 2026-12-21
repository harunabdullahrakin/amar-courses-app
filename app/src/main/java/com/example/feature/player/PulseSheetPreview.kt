package com.example.feature.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.domain.model.DownloadedSheetFile
import com.example.domain.model.LessonMaterialDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class SheetPage(val bitmap: Bitmap, val pageCount: Int)

private fun renderSheetPage(sheet: DownloadedSheetFile, pageNumber: Int): SheetPage? {
    val file = File(sheet.filePath)
    return when {
        sheet.mimeType == "application/pdf" || sheet.fileName.endsWith(".pdf", ignoreCase = true) -> {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    renderer.openPage(pageNumber).use { page ->
                        val scale = (1600f / maxOf(page.width, page.height)).coerceAtMost(2f)
                        val bitmap = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1),
                            (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        SheetPage(bitmap, renderer.pageCount)
                    }
                }
            }
        }
        sheet.mimeType.startsWith("image/") -> {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?.let { SheetPage(it, 1) }
        }
        else -> null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PulseSheetPreview(
    title: String,
    document: LessonMaterialDocument,
    fetchFile: suspend () -> Result<DownloadedSheetFile>,
    onOpenFull: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var file by remember(document) { mutableStateOf<DownloadedSheetFile?>(null) }
    var preview by remember(document) { mutableStateOf<SheetPage?>(null) }
    var loading by remember(document) { mutableStateOf(true) }
    var error by remember(document) { mutableStateOf<String?>(null) }
    var saving by remember(document) { mutableStateOf(false) }
    var pageNumber by remember(document) { mutableIntStateOf(0) }
    var attempt by remember(document) { mutableIntStateOf(0) }
    LaunchedEffect(document, pageNumber, attempt) {
        loading = true
        error = null
        try {
            val local = file ?: fetchFile().getOrThrow().also { file = it }
            preview = withContext(Dispatchers.IO) { renderSheetPage(local, pageNumber) }
            if (preview == null) error = "Preview isn’t available for this file type."
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "The lecture sheet couldn’t be previewed."
        } finally {
            loading = false
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().heightIn(max = 680.dp).verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text("Lecture Sheet", style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onDismiss) { Text("Close") }
            }
            Text(title)
            Text(document.title, style = MaterialTheme.typography.labelSmall)
            when {
                loading -> CircularProgressIndicator()
                error != null -> {
                    Text(error.orEmpty())
                    if (file == null) TextButton(onClick = { attempt++ }) { Text("Retry") }
                }
                else -> preview?.let { current ->
                    Image(current.bitmap.asImageBitmap(), "Lecture sheet page ${pageNumber + 1}",
                        Modifier.fillMaxWidth().heightIn(max = 500.dp), contentScale = ContentScale.Fit)
                    if (current.pageCount > 1) Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = pageNumber > 0, onClick = { pageNumber-- }) { Text("Previous") }
                        Text("${pageNumber + 1} / ${current.pageCount}", style = MaterialTheme.typography.labelSmall)
                        TextButton(enabled = pageNumber < current.pageCount - 1, onClick = { pageNumber++ }) { Text("Next") }
                    }
                }
            }
            Button(
                modifier = Modifier.fillMaxWidth(),
                enabled = !loading && !saving,
                onClick = {
                    saving = true
                    scope.launch {
                        try {
                            if (file == null) file = fetchFile().getOrThrow()
                            Toast.makeText(context, "Lecture sheet saved", Toast.LENGTH_SHORT).show()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            error = "The lecture sheet couldn’t be saved."
                        } finally {
                            saving = false
                        }
                    }
                }
            ) { Text(if (file == null) "Download Full Sheet" else "Saved on this device") }
            TextButton(enabled = file != null, onClick = { onDismiss(); onOpenFull() }) { Text("Open full sheet") }
        }
    }
}
