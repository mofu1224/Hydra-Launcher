package dev.hydralauncher

import android.content.Context
import android.os.UserHandle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat

/** Runs only after the user grants notification access. Keeps which apps have notifications, never what they say. */
class NotificationDots : NotificationListenerService() {
    override fun onListenerConnected() = update()

    override fun onNotificationPosted(notification: StatusBarNotification) = update()

    override fun onNotificationRemoved(notification: StatusBarNotification) = update()

    override fun onNotificationRankingUpdate(rankingMap: RankingMap) = update()

    override fun onListenerDisconnected() {
        apps = emptySet()
    }

    private fun update() {
        val ranking = Ranking()
        val current = try {
            activeNotifications.orEmpty()
        } catch (_: SecurityException) {
            emptyArray() // Access was withdrawn while this was running.
        }
        apps = current
            .filter {
                // Channels can opt out of dots; without that information, show one.
                val ranked = currentRanking?.getRanking(it.key, ranking) == true
                it.isClearable && (!ranked || ranking.canShowBadge())
            }
            .mapTo(HashSet()) { it.packageName to it.user }
    }

    companion object {
        var apps by mutableStateOf<Set<Pair<String, UserHandle>>>(emptySet())
            internal set

        fun isAllowed(context: Context) =
            context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    }
}