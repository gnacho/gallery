package app.galeria.data

object RenamePlan {
    fun fileName(originalName: String, requestedName: String): String {
        val requested = requestedName.trim()
        require(requested.isNotEmpty()) { "The name cannot be blank" }
        require(!requested.contains('/') && !requested.contains('\\')) { "The name cannot contain a path" }
        val originalDot = originalName.lastIndexOf('.')
        val extension = if (originalDot > 0) originalName.substring(originalDot) else ""
        val requestedDot = requested.lastIndexOf('.')
        // Only what is an extension is replaced: "Trip 12.05.2026" has dots and none.
        val hasExtension = requestedDot > 0 && requested.substring(requestedDot).lowercase().let {
            it == extension.lowercase() || it.drop(1) in MEDIA_EXTENSIONS
        }
        val base = if (extension.isNotEmpty() && hasExtension) requested.substring(0, requestedDot) else requested
        require(base.isNotBlank()) { "The name cannot be blank" }
        return base + extension
    }

    private val MEDIA_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "avif", "bmp", "dng", "mp4", "mov", "mkv", "webm", "3gp",
    )
}
