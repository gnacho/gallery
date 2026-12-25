package app.galeria.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore

/**
 * Since Android 10, MediaStore strips the GPS tags from every stream it hands out
 * unless the app holds ACCESS_MEDIA_LOCATION and asks for the original file.
 * Asking for the original without the permission throws, so only do it when granted.
 */
object OriginalMedia {
    fun canReadLocation(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun uri(uri: Uri, withLocation: Boolean): Uri =
        if (withLocation) MediaStore.setRequireOriginal(uri) else uri
}
