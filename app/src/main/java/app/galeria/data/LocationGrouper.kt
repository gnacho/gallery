package app.galeria.data

import kotlin.math.roundToInt

data class MediaLocation(
    val item: MediaItem,
    val latitude: Double,
    val longitude: Double,
    val place: Place? = null,
)

data class LocationCluster(
    val latitude: Double,
    val longitude: Double,
    val items: List<MediaItem>,
    /** Only when they were grouped by it. */
    val place: Place? = null,
)

object LocationGrouper {
    /** Together are those of the same town, and those out of any town that fall in the same cell. */
    fun groupByPlace(locations: List<MediaLocation>, cellsPerDegree: Int): List<LocationCluster> {
        val (known, unknown) = locations.partition { it.place != null }
        val places = known.groupBy { it.place }.map { (place, found) ->
            LocationCluster(
                latitude = found.map { it.latitude }.average(),
                longitude = found.map { it.longitude }.average(),
                items = found.map { it.item },
                place = place,
            )
        }
        return (places + group(unknown, cellsPerDegree)).sortedByDescending { it.items.size }
    }

    /** Together are those that fall in the same cell, of one degree divided by [cellsPerDegree]. */
    fun group(locations: List<MediaLocation>, cellsPerDegree: Int = 1_000): List<LocationCluster> {
        return locations
            .groupBy { location ->
                val latitude = (location.latitude * cellsPerDegree).roundToInt()
                val longitude = (location.longitude * cellsPerDegree).roundToInt()
                latitude to longitude
            }
            .values
            .map { cluster ->
                LocationCluster(
                    latitude = cluster.map { it.latitude }.average(),
                    longitude = cluster.map { it.longitude }.average(),
                    items = cluster.map { it.item },
                )
            }
            .sortedByDescending { it.items.size }
    }
}
