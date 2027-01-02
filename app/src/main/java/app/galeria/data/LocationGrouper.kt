package app.galeria.data

import kotlin.math.roundToInt

data class MediaLocation(
    val item: MediaItem,
    val latitude: Double,
    val longitude: Double,
)

data class LocationCluster(
    val latitude: Double,
    val longitude: Double,
    val items: List<MediaItem>,
)

object LocationGrouper {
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
