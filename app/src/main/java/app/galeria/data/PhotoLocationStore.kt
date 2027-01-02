package app.galeria.data

import android.content.Context
import android.util.Log
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** A file as it was read: one that is overwritten is read again. */
data class PhotoFile(val uri: String, val sizeBytes: Long)

data class Coordinates(val latitude: Double, val longitude: Double)

/**
 * Where each photo was taken, or null for one that does not say. Knowing it takes opening the file, which is slow for
 * a whole library, so it is kept inside the app and never in a backup.
 */
internal class PhotoLocationStore(private val file: File) {
    constructor(context: Context) : this(File(context.noBackupFilesDir, "photo-locations"))

    /** Empty if it was made with another permission: without it, no photo says where it was taken. */
    fun load(withLocation: Boolean): Map<PhotoFile, Coordinates?> {
        if (!file.exists()) return emptyMap()
        return try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                if (input.readInt() != VERSION || input.readBoolean() != withLocation) return emptyMap()
                val count = input.readInt()
                buildMap {
                    repeat(count) {
                        val photo = PhotoFile(input.readUTF(), input.readLong())
                        put(photo, if (input.readBoolean()) Coordinates(input.readDouble(), input.readDouble()) else null)
                    }
                }
            }
        } catch (error: Exception) {
            Log.w("PhotoLocationStore", "Reading the photos again", error)
            emptyMap()
        }
    }

    fun save(locations: Map<PhotoFile, Coordinates?>, withLocation: Boolean) {
        val next = File(file.path + ".new")
        try {
            DataOutputStream(next.outputStream().buffered()).use { output ->
                output.writeInt(VERSION)
                output.writeBoolean(withLocation)
                output.writeInt(locations.size)
                locations.forEach { (photo, coordinates) ->
                    output.writeUTF(photo.uri)
                    output.writeLong(photo.sizeBytes)
                    output.writeBoolean(coordinates != null)
                    coordinates?.let {
                        output.writeDouble(it.latitude)
                        output.writeDouble(it.longitude)
                    }
                }
            }
            check(next.renameTo(file)) { "The list cannot be replaced" }
        } catch (error: Exception) {
            Log.w("PhotoLocationStore", "The photos will be read again", error)
            next.delete()
        }
    }

    private companion object {
        const val VERSION = 1
    }
}
