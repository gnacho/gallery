package app.galeria.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.galeria.R
import app.galeria.data.BatchEditor
import app.galeria.data.BatchProgress
import app.galeria.data.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What can be made, with the items that it takes. */
internal enum class Creation(
    @param:StringRes val labelRes: Int,
    val icon: ImageVector,
    /** The circle, light in any theme, and the icon on it. */
    val color: Color,
    val tint: Color,
    val mimeType: String,
    val count: IntRange,
) {
    EDIT(R.string.edit_image, GalleryIcons.CreateEdit, Color(0xFFC0DCFC), Color(0xFF1F62D0), "image/*", 1..1),
    BATCH(R.string.batch_edit, GalleryIcons.CreateBatch, Color(0xFFD5C9F6), Color(0xFF5B34D6), "image/*", 2..BatchEditor.MAX_PHOTOS),
    COLLAGE(R.string.collage, GalleryIcons.CreateCollage, Color(0xFFF7D0CC), Color(0xFFC8362B), "image/*", 2..9),
    INSTANT(R.string.instant_templates, GalleryIcons.CreateInstant, Color(0xFFBFE9E4), Color(0xFF0A756A), "image/*", 1..9),
    VIDEO(R.string.image_to_video, GalleryIcons.CreateVideo, Color(0xFFCBEBCB), Color(0xFF2C7D33), "image/*", 1..30),
    SLIDESHOW(R.string.instant_slideshow, GalleryIcons.CreateSlideshow, Color(0xFFF8D0E2), Color(0xFFB8296B), "*/*", 1..Int.MAX_VALUE),
    TRIM(R.string.trim_video, GalleryIcons.CreateTrim, Color(0xFFFAE0B0), Color(0xFF9A5B00), "video/*", 1..1);

    fun of(items: List<MediaItem>): List<MediaItem> =
        items.filter { mimeType == "*/*" || it.mimeType.startsWith(mimeType.dropLast(1)) }

    fun takes(items: List<MediaItem>): Boolean = of(items).size in count
}

/** What is being saved, which goes on and is still reported when the activity is recreated. */
internal class CreationWork : ViewModel() {
    class Outcome(val creation: Creation, val failure: Throwable?)

    var running by mutableStateOf<Creation?>(null)
        private set

    /** What ended and has not been reported yet. */
    var outcome by mutableStateOf<Outcome?>(null)
        private set

    /** Until its summary is closed. */
    var batch by mutableStateOf<BatchProgress?>(null)
        private set

    @Volatile
    private var batchCancelled = false

    fun run(creation: Creation, work: suspend () -> Unit) {
        if (running != null) return
        running = creation
        viewModelScope.launch {
            val failure = runCatching { work() }.exceptionOrNull()
            running = null
            outcome = Outcome(creation, failure)
        }
    }

    fun reported() {
        outcome = null
    }

    fun startBatch(items: List<MediaItem>, save: (MediaItem) -> Unit) {
        if (batch != null) return
        batchCancelled = false
        batch = BatchProgress(items.size)
        viewModelScope.launch(Dispatchers.IO) {
            BatchEditor.run(items, isCancelled = { batchCancelled || !isActive }, onProgress = { batch = it }, save = save)
        }
    }

    fun cancelBatch() {
        batchCancelled = true
    }

    fun closeBatch() {
        batch = null
    }
}
