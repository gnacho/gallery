package app.galeria.data

import java.util.Locale

object RenamePlan {
    /** What a typed ending has to be to count as an extension, and so give way to the original one. */
    private val MediaExtensions = setOf(
        "avif", "bmp", "dng", "gif", "heic", "heif", "jpeg", "jpg", "png", "tif", "tiff", "webp",
        "3gp", "avi", "m4v", "mkv", "mov", "mp4", "webm",
    )

    fun fileName(originalName: String, requestedName: String): String {
        val requested = requestedName.trim()
        require(requested.isNotEmpty()) { "The name cannot be blank" }
        require(!requested.contains('/') && !requested.contains('\\')) { "The name cannot contain a path" }
        val originalDot = originalName.lastIndexOf('.')
        val extension = if (originalDot > 0) originalName.substring(originalDot) else ""
        val requestedDot = requested.lastIndexOf('.')
        val typed = requested.substring(requestedDot + 1).lowercase(Locale.ROOT)
        val replaceable = typed in MediaExtensions || ".$typed".equals(extension, ignoreCase = true)
        val base = if (extension.isNotEmpty() && requestedDot > 0 && replaceable) requested.substring(0, requestedDot) else requested
        require(base.isNotBlank()) { "The name cannot be blank" }
        return base + extension
    }
}
