package app.galeria.data

import java.util.Locale

object RenamePlan {
    /** What a typed ending has to be to count as an extension, and so give way to the original one. */
    private val MediaExtensions = setOf(
        "avif", "bmp", "dng", "gif", "heic", "heif", "jpeg", "jpg", "png", "tif", "tiff", "webp",
        "3gp", "avi", "m4v", "mkv", "mov", "mp4", "webm",
    )

    /** What MediaStore would replace on its own, as other systems do not take it in a name. */
    private const val InvalidCharacters = "\"*/:<>?\\|"
    private const val MaxNameBytes = 255

    /** The name without the extension, which is not up for a change. */
    fun baseName(name: String): String = name.removeSuffix(extension(name))

    /** A leading dot would hide the file from every gallery. */
    fun isValid(originalName: String, requestedName: String): Boolean {
        val name = runCatching { fileName(originalName, requestedName) }.getOrNull() ?: return false
        return !name.startsWith('.') && name.none { it in InvalidCharacters || it.isISOControl() } &&
            name.toByteArray().size <= MaxNameBytes
    }

    fun fileName(originalName: String, requestedName: String): String {
        val requested = requestedName.trim()
        require(requested.isNotEmpty()) { "The name cannot be blank" }
        require(!requested.contains('/') && !requested.contains('\\')) { "The name cannot contain a path" }
        // Even one that ends like an extension, as "scan.png" in "scan.png.jpg".
        if (requested == baseName(originalName)) return originalName
        val extension = extension(originalName)
        val requestedDot = requested.lastIndexOf('.')
        val typed = requested.substring(requestedDot + 1).lowercase(Locale.ROOT)
        val replaceable = typed in MediaExtensions || ".$typed".equals(extension, ignoreCase = true)
        val base = if (extension.isNotEmpty() && requestedDot > 0 && replaceable) requested.substring(0, requestedDot) else requested
        require(base.isNotBlank()) { "The name cannot be blank" }
        return base + extension
    }

    private fun extension(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(dot) else ""
    }
}
