package app.galeria.data

import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale

object MediaSearch {
    /** What can be found in each item, worked out once: a query is then only looked up. */
    class Index internal constructor(private val entries: List<Pair<MediaItem, String>>) {
        /**
         * The items with every word of [query], in any place and order. [towns] is apart because it grows while the
         * photos are read, and it comes from [MediaSearch.towns].
         */
        fun find(query: String, towns: Map<String, String> = emptyMap()): List<MediaItem> {
            val terms = normalize(query).split(spaces).filter { it.isNotBlank() }
            return entries.filter { (item, text) ->
                val town = towns[item.uri].orEmpty()
                terms.all { it in text || it in town }
            }.map { it.first }
        }
    }

    /** What can be written to find the town of each photo, by uri: its name in the language of the app, and its own. */
    fun towns(places: List<LocationCluster>): Map<String, String> = buildMap {
        places.forEach { cluster ->
            val names = cluster.place?.let { normalize("${it.name}\n${it.localName}") } ?: return@forEach
            cluster.items.forEach { put(it.uri, names) }
        }
    }

    /** [people] has the uris of each name. Dates are found as they are written in [locale]. */
    fun index(
        items: List<MediaItem>,
        zoneId: ZoneId = ZoneId.systemDefault(),
        notes: Map<String, String> = emptyMap(),
        people: Map<String, Set<String>> = emptyMap(),
        locale: Locale = Locale.getDefault(),
    ): Index {
        val names = mutableMapOf<String, MutableList<String>>()
        people.forEach { (name, uris) -> uris.forEach { names.getOrPut(it) { mutableListOf() } += name } }
        val formats = dateFormats(locale)
        // Most of the items share their day with others.
        val dates = mutableMapOf<LocalDate, String>()
        return Index(
            items.map { item ->
                val date = item.dateTakenMillis?.let { Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate() }
                val fields = listOfNotNull(
                    item.displayName,
                    item.bucketName,
                    item.mimeType,
                    notes[item.uri],
                    date?.let { day -> dates.getOrPut(day) { formats.joinToString("\n") { it.format(day) } } },
                ) + names[item.uri].orEmpty()
                item to normalize(fields.joinToString("\n"))
            },
        )
    }

    fun filter(
        items: List<MediaItem>,
        query: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
        notes: Map<String, String> = emptyMap(),
    ): List<MediaItem> = if (query.isBlank()) items else index(items, zoneId, notes).find(query)

    /** In words, in numbers with and without the zeros, and as in the names of many files. */
    private fun dateFormats(locale: Locale): List<DateTimeFormatter> {
        val numbers = DateTimeFormatterBuilder
            .getLocalizedDateTimePattern(FormatStyle.SHORT, null, IsoChronology.INSTANCE, locale)
            .replace(Regex("y+"), "yyyy")
        return listOf(
            DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale),
            DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale),
            DateTimeFormatter.ofPattern(numbers, locale),
            DateTimeFormatter.ofPattern(numbers.replace(Regex("d+"), "dd").replace(Regex("M+"), "MM"), locale),
            DateTimeFormatter.ISO_LOCAL_DATE,
        )
    }

    private val spaces = Regex("\\s+")
    private val marks = Regex("\\p{Mn}+")

    private fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFD).replace(marks, "").lowercase(Locale.ROOT).trim()
}
