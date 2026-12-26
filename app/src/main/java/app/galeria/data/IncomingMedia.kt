package app.galeria.data

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri

/**
 * What another app handed over through VIEW, EDIT or SEND.
 *
 * Only `content://` URIs are kept. Anything else is resolved with this app's
 * own file access instead of the sender's, so a `file://` path into the app's
 * private directory would be read, and for a share copied into shared storage.
 * An intent whose URIs were all refused still yields an instance with an empty
 * list, so the caller can tell "nothing was asked" from "nothing was usable".
 */
class IncomingMedia(
    val kind: Kind,
    val uris: List<Uri>,
    val mimeTypeHint: String?,
) {
    enum class Kind { View, Edit, Import }

    companion object {
        fun from(intent: Intent): IncomingMedia? {
            val (kind, candidates) = when (intent.action) {
                Intent.ACTION_VIEW -> Kind.View to listOfNotNull(intent.data)
                Intent.ACTION_EDIT -> Kind.Edit to listOfNotNull(intent.data)
                Intent.ACTION_SEND -> Kind.Import to
                    listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
                Intent.ACTION_SEND_MULTIPLE -> Kind.Import to
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty().filterNotNull()
                else -> return null
            }
            return IncomingMedia(
                kind = kind,
                uris = candidates.filter { it.scheme == ContentResolver.SCHEME_CONTENT },
                mimeTypeHint = intent.type,
            )
        }
    }
}
