package app.galeria.data

import android.content.Context
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** A town. Two of them can have the same [name]. [localName] is the one it has without translating. */
data class Place(val id: Int, val name: String, val localName: String = name)

/**
 * The town where a photo was taken, without a connection. The list is made by tools/build-places.py, which also
 * explains its format.
 */
class PlaceNames internal constructor(
    cities: ByteArray,
    private val names: ByteArray,
    private val translated: Map<Int, String>,
) {
    private val count: Int
    private val latitudes: IntArray
    private val longitudes: IntArray
    private val reaches: ByteArray
    private val nameStarts: IntArray

    init {
        val buffer = ByteBuffer.wrap(cities)
        count = buffer.int
        latitudes = IntArray(count) { buffer.int }
        longitudes = IntArray(count) { buffer.int }
        reaches = ByteArray(count).also { buffer.get(it) }
        nameStarts = IntArray(count + 1)
        var line = 0
        names.forEachIndexed { index, byte -> if (byte == NEW_LINE && line < count) nameStarts[++line] = index + 1 }
    }

    /**
     * The closest town, measured from its edge: a suburb of a city is often closer to the center of a village.
     * None in the middle of the sea or the desert.
     */
    fun nearest(latitude: Double, longitude: Double): Place? {
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
        val center = (latitude * SCALE).roundToInt()
        val band = (FARTHEST_KM / KM_PER_DEGREE * SCALE).roundToInt() + 1
        var index = latitudes.binarySearch(center - band).let { if (it < 0) -it - 1 else it }
        // The search may land in the middle of several with the same latitude.
        while (index > 0 && latitudes[index - 1] >= center - band) index--
        // Comparing longitudes first leaves out most of the world without measuring anything. A degree is shorter near
        // the poles, and the other side of the 180 is close.
        val widest = 1.1 * FARTHEST_KM / KM_PER_DEGREE / cos(Math.toRadians((abs(latitude) + 1).coerceAtMost(89.9)))
        var best = -1
        var bestDistance = BEYOND_KM
        while (index < count && latitudes[index] <= center + band) {
            val apart = abs(longitude - longitudes[index] / SCALE)
            if (apart > widest && 360 - apart > widest) {
                index++
                continue
            }
            val distance = kilometers(latitude, longitude, latitudes[index] / SCALE, longitudes[index] / SCALE) -
                (reaches[index].toInt() and 0xFF) / 10.0
            if (distance < bestDistance) {
                best = index
                bestDistance = distance
            }
            index++
        }
        if (best < 0) return null
        val local = name(best)
        return Place(best, translated[best] ?: local, local)
    }

    private fun name(index: Int) =
        String(names, nameStarts[index], nameStarts[index + 1] - nameStarts[index] - 1, Charsets.UTF_8)

    companion object {
        private const val SCALE = 1000.0
        private const val NEW_LINE = '\n'.code.toByte()
        private const val KM_PER_DEGREE = 111.0
        private const val EARTH_KM = 6371.0
        /** From the edge of the town. */
        private const val BEYOND_KM = 20.0
        /** From its center: the largest reach in the list is 12 km. */
        private const val FARTHEST_KM = BEYOND_KM + 12.0
        private const val FOLDER = "places"

        private var loaded: Pair<String, PlaceNames>? = null

        /** In the language of the app. The first call reads the list, so never from the main thread. */
        @Synchronized
        fun get(context: Context): PlaceNames {
            val language = context.resources.configuration.locales[0].language
            loaded?.let { (known, names) -> if (known == language) return names }
            val assets = context.assets
            val file = "$language.txt"
            val translated = if (file in assets.list(FOLDER).orEmpty()) {
                assets.open("$FOLDER/$file").bufferedReader().useLines { lines ->
                    lines.associate { it.substringBefore('\t').toInt() to it.substringAfter('\t') }
                }
            } else {
                emptyMap()
            }
            return PlaceNames(
                assets.open("$FOLDER/cities.bin").use { it.readBytes() },
                assets.open("$FOLDER/names.txt").use { it.readBytes() },
                translated,
            ).also { loaded = language to it }
        }

        private fun kilometers(latitude: Double, longitude: Double, otherLatitude: Double, otherLongitude: Double): Double {
            val vertical = Math.toRadians(abs(latitude - otherLatitude) / 2)
            val horizontal = Math.toRadians(abs(longitude - otherLongitude) / 2)
            val chord = sin(vertical).pow(2) +
                cos(Math.toRadians(latitude)) * cos(Math.toRadians(otherLatitude)) * sin(horizontal).pow(2)
            return 2 * EARTH_KM * asin(sqrt(chord.coerceAtMost(1.0)))
        }
    }
}
