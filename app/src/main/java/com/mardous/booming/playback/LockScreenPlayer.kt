package com.mardous.booming.playback

import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import com.mardous.booming.MainActivity
import com.mardous.booming.R
import com.mardous.booming.util.Preferences

/**
 * Opens the player over the lock screen each time the screen is turned on while music plays.
 *
 * An app in the background may not open a screen itself. Android does it for a notification with a
 * full screen intent, like that of an alarm, which is taken back as soon as the player is there.
 */
class LockScreenPlayer(private val context: Context, private val isPlaying: () -> Boolean) {

    private val notifications = context.getSystemService<NotificationManager>()!!
    private val keyguard = context.getSystemService<KeyguardManager>()!!
    private var lastPlayedAt = Long.MIN_VALUE

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = show()
    }

    fun start() {
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(Intent.ACTION_SCREEN_ON), ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    fun stop() {
        context.unregisterReceiver(receiver)
        notifications.cancel(NOTIFICATION_ID)
    }

    /** Music that was paused a moment ago is likely to go on. */
    fun onIsPlayingChanged() {
        lastPlayedAt = SystemClock.elapsedRealtime()
    }

    private fun show() {
        val isInUse = isPlaying() ||
            (lastPlayedAt != Long.MIN_VALUE && SystemClock.elapsedRealtime() - lastPlayedAt < PAUSE_MS)
        if (!Preferences.showOnLockScreen || !isInUse || !keyguard.isKeyguardLocked) return
        notifications.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID, context.getString(R.string.show_on_lock_screen_title), NotificationManager.IMPORTANCE_HIGH
            ).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
        )
        val player = PendingIntent.getActivity(
            context, 1,
            Intent(context, MainActivity::class.java)
                .setAction(MainActivity.ACTION_SHOW_ON_LOCK_SCREEN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        notifications.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_music_playback)
                .setContentTitle(context.getString(R.string.show_on_lock_screen_title))
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setContentIntent(player)
                .setFullScreenIntent(player, true)
                .setTimeoutAfter(3_000)
                .build()
        )
    }

    companion object {
        private const val CHANNEL_ID = "lock_screen_player"
        private const val NOTIFICATION_ID = 0x10C
        private const val PAUSE_MS = 10 * 60_000L

        fun hide(context: Context) = context.getSystemService<NotificationManager>()?.cancel(NOTIFICATION_ID)

        /** Since Android 14 the permission can be taken back. */
        fun isAllowed(context: Context): Boolean {
            val notifications = context.getSystemService<NotificationManager>()!!
            return notifications.areNotificationsEnabled() &&
                (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || notifications.canUseFullScreenIntent())
        }
    }
}
