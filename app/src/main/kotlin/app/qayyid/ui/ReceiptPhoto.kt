package app.qayyid.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.S
import app.qayyid.data.ReceiptPhotos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The photo of a receipt, on one debt or one payment: attach it, see it, take it off again.
 *
 * The picker is the system photo picker ([ActivityResultContracts.PickVisualMedia]), which is the route that needs no permission
 * at all - not READ_MEDIA_IMAGES, not CAMERA - so the app's no-permission rule and the Play Data safety answer stay as they are.
 * The bytes are copied into the app's own files ([ReceiptPhotos]) and the URI is never stored: a URI from the picker expires,
 * and a receipt that disappears when the phone restarts is worse than no receipt.
 *
 * What is drawn is the photo itself, scaled to the card, not a thumbnail the app made: a receipt is read by its numbers, and a
 * second lossy copy of it is not worth the pixels it saves.
 */
@Composable
fun ReceiptPhotoSection(entryId: String, onMessage: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // Bumped after a change so the section reads the folder again instead of trusting what it drew last time.
    var version by remember(entryId) { mutableStateOf(0) }
    var busy by remember(entryId) { mutableStateOf(false) }
    val photo = remember(entryId, version) { ReceiptPhotos.read(ctx, entryId) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                // A picker can hand over a file that cannot be read, and a provider can answer with a stream that fails
                // halfway: both are the same answer here, and neither may leave a half-written photo behind.
                val bytes = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                when {
                    bytes == null -> "failed"
                    !ReceiptPhotos.accepts(bytes.size.toLong()) -> "big"
                    !ReceiptPhotos.save(ctx, entryId, bytes) -> "failed"
                    else -> "saved"
                }
            }
            busy = false
            when (outcome) {
                "big" -> onMessage(S.receiptTooBig)
                "failed" -> onMessage(S.receiptFailed)
                else -> { version++; onMessage(S.receiptSaved) }
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(S.receiptPhoto, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        if (photo != null) {
            val bitmap = remember(photo) { BitmapFactory.decodeByteArray(photo, 0, photo.size)?.asImageBitmap() }
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = S.receiptPhoto,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).testTag("receipt_photo_image"),
                )
            }
        }
        if (photo == null) {
            SoftButton(S.receiptAttach, "receipt_attach", Modifier.fillMaxWidth(), enabled = !busy) {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        } else {
            SoftButton(S.receiptRemove, "receipt_remove", Modifier.fillMaxWidth(), enabled = !busy) {
                if (ReceiptPhotos.remove(ctx, entryId)) { version++; onMessage(S.receiptRemoved) }
            }
        }
    }
}
