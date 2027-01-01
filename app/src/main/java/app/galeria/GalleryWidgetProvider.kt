package app.galeria

import app.galeria.data.LibraryOrganizerStore
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Size
import android.widget.RemoteViews
import app.galeria.data.MediaStoreRepository
import app.galeria.data.WidgetMediaSelection

class GalleryWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pendingResult = goAsync()
        val applicationContext = context.applicationContext
        Thread {
            try {
                val views = RemoteViews(applicationContext.packageName, R.layout.widget_gallery)
                try {
                    val item = WidgetMediaSelection.latestImage(
                        LibraryOrganizerStore(applicationContext).load().shown(MediaStoreRepository(applicationContext).load()),
                    )
                    if (item == null) {
                        views.setTextViewText(R.id.widget_title, applicationContext.getString(R.string.widget_no_photos))
                    } else {
                        val thumbnail = applicationContext.contentResolver.loadThumbnail(Uri.parse(item.uri), Size(1024, 1024), null)
                        views.setImageViewBitmap(R.id.widget_image, thumbnail)
                        views.setTextViewText(R.id.widget_title, item.displayName)
                    }
                } catch (_: Exception) {
                    views.setTextViewText(R.id.widget_title, applicationContext.getString(R.string.widget_grant_access))
                }
                val openIntent = Intent(applicationContext, MainActivity::class.java)
                val pendingIntent = PendingIntent.getActivity(
                    applicationContext,
                    0,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                views.setOnClickPendingIntent(R.id.widget_container, pendingIntent)
                appWidgetIds.forEach { appWidgetManager.updateAppWidget(it, views) }
            } finally {
                pendingResult.finish()
            }
        }.start()
    }

    companion object {
        fun requestRefresh(context: Context) {
            val applicationContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(applicationContext)
            val component = ComponentName(applicationContext, GalleryWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isNotEmpty()) {
                applicationContext.sendBroadcast(
                    Intent(applicationContext, GalleryWidgetProvider::class.java)
                        .setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids),
                )
            }
        }
    }
}
