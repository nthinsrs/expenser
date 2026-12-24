package app.expenser.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.center
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.window.Dialog
import app.expenser.data.ExpenserRepository
import app.expenser.data.NewReceipt
import app.expenser.resources.Res
import app.expenser.resources.choose_photo
import app.expenser.resources.close
import app.expenser.resources.receipt
import app.expenser.resources.remove_photo
import app.expenser.resources.take_photo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource

/** The photos of the entry being edited. Nothing is written until the entry itself is saved. */
@Stable
class ReceiptDraft {
    private val saved = mutableStateListOf<String>()
    private val new = mutableStateListOf<NewReceipt>()
    private val gone = mutableStateListOf<String>()
    var viewing by mutableStateOf<String?>(null)

    /** Photos that were taken but are not ready to be stored yet. Saving waits for them. */
    var coming by mutableIntStateOf(0)

    /** The camera is open. Stays true when the form or the whole app is closed meanwhile, so that the photo is still fetched. */
    var isTaking = false

    val ids: List<String> get() = saved + new.map { it.id }
    val added: List<NewReceipt> get() = new.toList()
    val removed: List<String> get() = gone.toList()

    fun load(ids: List<String>) {
        saved.clear()
        saved.addAll(ids)
    }

    fun add(photo: ByteArray) {
        new.add(NewReceipt(ExpenserRepository.newId(), photo))
    }

    fun remove(id: String) {
        if (saved.remove(id)) gone.add(id) else new.removeAll { it.id == id }
    }

    fun newData(id: String): ByteArray? = new.firstOrNull { it.id == id }?.data

    internal fun store() = StoredReceipts(saved.toList(), new.map { it.id }, gone.toList(), isTaking)

    internal fun restore(stored: StoredReceipts, photo: (String) -> ByteArray?) {
        load(stored.saved)
        stored.new.forEach { id -> photo(id)?.let { new.add(NewReceipt(id, it)) } }
        gone.addAll(stored.gone)
        isTaking = stored.isTaking
    }
}

@Serializable
internal class StoredReceipts(val saved: List<String>, val new: List<String>, val gone: List<String>, val isTaking: Boolean)

/** Small previews of the photos and a button to add one. */
@Composable
fun ReceiptStrip(repository: ExpenserRepository, draft: ReceiptDraft, onFailed: () -> Unit, more: @Composable () -> Unit = {}) {
    val picker = rememberPhotoPicker()
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }

    fun add(pick: suspend (onPicked: () -> Unit) -> PhotoResult) {
        menu = false
        scope.launch {
            var picked = false
            try {
                when (val result = pick { picked = true; draft.coming++ }) {
                    is PhotoResult.Picked -> draft.add(result.photo)
                    PhotoResult.Failed -> onFailed()
                    PhotoResult.Cancelled -> Unit
                }
                draft.isTaking = false
            } finally {
                if (picked) draft.coming--
            }
        }
    }

    // The camera was open when the form went away: after a while the app is locked, or Android ends it.
    LaunchedEffect(Unit) { if (draft.isTaking) add(picker::takenPhoto) }

    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        draft.ids.forEach { id ->
            val image = receiptImage(repository, draft, id, PREVIEW)
            Box(
                Modifier.size(PREVIEW).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable { draft.viewing = id },
            ) {
                if (image != null) {
                    Image(image, stringResource(Res.string.receipt), Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
        }
        repeat(draft.coming) {
            Box(Modifier.size(PREVIEW).background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.small), Alignment.Center) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            }
        }
        Box {
            AssistChip(
                onClick = { if (picker.hasCamera) menu = true else add(picker::choosePhoto) },
                label = { Text(stringResource(Res.string.receipt)) },
                leadingIcon = { Icon(Icons.Rounded.AddAPhoto, null, Modifier.size(AssistChipDefaults.IconSize)) },
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                MenuItem(stringResource(Res.string.take_photo), { Icon(Icons.Rounded.PhotoCamera, null) }) {
                    draft.isTaking = true
                    add(picker::takePhoto)
                }
                MenuItem(stringResource(Res.string.choose_photo), { Icon(Icons.Rounded.PhotoLibrary, null) }) { add(picker::choosePhoto) }
            }
        }
        more()
    }

    draft.viewing?.let { id ->
        ReceiptViewer(
            image = receiptImage(repository, draft, id),
            onRemove = {
                draft.viewing = null
                draft.remove(id)
            },
            onClose = { draft.viewing = null },
        )
    }
}

/** With an [edge] the picture is only as large as it needs to be for that. */
@Composable
private fun receiptImage(repository: ExpenserRepository, draft: ReceiptDraft, id: String, edge: Dp? = null): ImageBitmap? {
    val pixels = with(LocalDensity.current) { edge?.roundToPx() }
    return produceState<ImageBitmap?>(null, id) {
        value = withContext(Dispatchers.Default) {
            (draft.newData(id) ?: repository.receiptData(id))?.let { photo ->
                runCatching { if (pixels == null) photo.decodeToImageBitmap() else ReceiptDecoder.preview(photo, pixels) }.getOrNull()
            }
        }
    }.value
}

private const val MAX_ZOOM = 6f
private const val TAP_ZOOM = 3f
private val PREVIEW = 64.dp

@Composable
private fun ReceiptViewer(image: ImageBitmap?, onRemove: () -> Unit, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = FullScreenDialog) {
        var zoom by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        var box by remember { mutableStateOf(IntSize.Zero) }
        fun moveTo(place: Offset) {
            // Half of what the zoom adds is as far as the picture can move to either side.
            val limitX = box.width * (zoom - 1) / 2
            val limitY = box.height * (zoom - 1) / 2
            offset = Offset(place.x.coerceIn(-limitX, limitX), place.y.coerceIn(-limitY, limitY))
        }
        val transform = rememberTransformableState { zoomChange, pan, _ ->
            zoom = (zoom * zoomChange).coerceIn(1f, MAX_ZOOM)
            moveTo(offset + pan)
        }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (image != null) {
                Image(
                    image,
                    stringResource(Res.string.receipt),
                    Modifier.fillMaxSize().onSizeChanged { box = it }.transformable(transform).pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = { tap ->
                            zoom = if (zoom > 1f) 1f else TAP_ZOOM
                            // What was tapped stays under the finger.
                            moveTo((box.center.toOffset() - tap) * (zoom - 1))
                        })
                    }.graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = offset.x
                        translationY = offset.y
                    },
                    contentScale = ContentScale.Fit,
                )
            }
            Row(Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.55f), contentColor = Color.White)
                IconButton(onClick = onRemove, colors = colors) { Icon(Icons.Rounded.DeleteOutline, stringResource(Res.string.remove_photo)) }
                IconButton(onClick = onClose, colors = colors) { Icon(Icons.Rounded.Close, stringResource(Res.string.close)) }
            }
        }
    }
}
