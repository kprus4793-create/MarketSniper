package pl.marketsniper

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

class Notifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private var nextId = 100

    init {
        manager.createNotificationChannel(NotificationChannel(SERVICE,
            context.getString(R.string.channel_service), NotificationManager.IMPORTANCE_LOW))
        manager.createNotificationChannel(NotificationChannel(OFFERS,
            context.getString(R.string.channel_offers), NotificationManager.IMPORTANCE_HIGH))
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    fun serviceNotification(): Notification = Notification.Builder(context, SERVICE)
        .setSmallIcon(R.drawable.ic_target)
        .setContentTitle(context.getString(R.string.app_name))
        .setContentText(context.getString(R.string.service_running))
        .setContentIntent(openApp())
        .setOngoing(true)
        .build()

    fun offer(offer: Offer, discount: Int) {
        manager.notify(nextId++, Notification.Builder(context, OFFERS)
            .setSmallIcon(R.drawable.ic_target)
            .setContentTitle(context.getString(R.string.offer_title, offer.name))
            .setContentText(context.getString(R.string.offer_text, offer.price, discount))
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build())
    }

    companion object {
        private const val SERVICE = "service"
        private const val OFFERS = "offers"
    }
}
