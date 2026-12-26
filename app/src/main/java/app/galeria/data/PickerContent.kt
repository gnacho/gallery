package app.galeria.data

import kotlin.coroutines.cancellation.CancellationException

fun filterByRequestedTypes(items: List<MediaItem>, type: String?, extraTypes: List<String?>?): List<MediaItem> {
    // EXTRA_MIME_TYPES replaces the intent type instead of adding to it: callers send "*/*" as the
    // type and narrow it with the extra, so a union would make the extra useless.
    val requested = normalizedTypes(extraTypes.orEmpty()).ifEmpty { normalizedTypes(listOf(type)) }
    if (requested.isEmpty()) return items
    return items.filter { item ->
        val mimeType = item.mimeType.trim().lowercase()
        requested.any { matchesType(mimeType, it) }
    }
}

private fun normalizedTypes(types: List<String?>): List<String> =
    types.mapNotNull { it?.trim()?.lowercase()?.takeIf(::isMimeType) }

private fun isMimeType(value: String): Boolean {
    val parts = value.split('/')
    return parts.size == 2 && parts.none(String::isEmpty)
}

private fun matchesType(mimeType: String, requested: String): Boolean = when (requested) {
    "*/*" -> true
    "image/*", "video/*" -> mimeType.startsWith(requested.removeSuffix("*"))
    else -> mimeType == requested
}

sealed interface PickerContent {
    data class Loaded(val items: List<MediaItem>) : PickerContent
    data class Denied(val cause: SecurityException) : PickerContent
    data class Failed(val cause: Exception) : PickerContent
}

fun loadPickerContent(type: String?, extraTypes: List<String?>?, load: () -> List<MediaItem>): PickerContent =
    try {
        PickerContent.Loaded(filterByRequestedTypes(load(), type, extraTypes))
    } catch (e: CancellationException) {
        throw e
    } catch (e: SecurityException) {
        PickerContent.Denied(e)
    } catch (e: Exception) {
        PickerContent.Failed(e)
    }
