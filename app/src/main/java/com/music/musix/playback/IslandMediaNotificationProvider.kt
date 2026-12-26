package com.music.musix.playback

import android.app.Notification
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList

/**
 * Wraps Media3's [DefaultMediaNotificationProvider] so playback notifications
 * advertise the exact metadata and flags expected by native OS media surfaces:
 * Android 16+ Live Updates, Samsung One UI Now Bar, OxygenOS/ColorOS Live
 * Alerts / Fluid Cloud, and HyperOS media capsules.
 */
@OptIn(UnstableApi::class)
class IslandMediaNotificationProvider(
    context: Context,
    channelId: String,
    @StringRes channelNameResId: Int,
    @DrawableRes private val smallIconResId: Int,
) : MediaNotification.Provider {

    private val appContext = context.applicationContext ?: context

    private val delegate = DefaultMediaNotificationProvider.Builder(context)
        .setChannelId(channelId)
        .setChannelName(channelNameResId)
        .build()
        .apply { setSmallIcon(smallIconResId) }

    override fun createNotification(
        mediaSession: MediaSession,
        mediaButtonPreferences: ImmutableList<CommandButton>,
        actionFactory: MediaNotification.ActionFactory,
        onNotificationChangedCallback: MediaNotification.Provider.Callback,
    ): MediaNotification {
        val wrappedCallback = MediaNotification.Provider.Callback { updated ->
            enrich(updated.notification, mediaSession)
            onNotificationChangedCallback.onNotificationChanged(updated)
        }
        return delegate.createNotification(
            mediaSession,
            mediaButtonPreferences,
            actionFactory,
            wrappedCallback,
        ).also { enrich(it.notification, mediaSession) }
    }

    override fun handleCustomCommand(
        session: MediaSession,
        action: String,
        extras: Bundle,
    ): Boolean = delegate.handleCustomCommand(session, action, extras)

    override fun getNotificationChannelInfo(): MediaNotification.Provider.NotificationChannelInfo =
        delegate.notificationChannelInfo

    private fun enrich(notification: Notification, mediaSession: MediaSession) {
        notification.category = Notification.CATEGORY_TRANSPORT
        notification.visibility = Notification.VISIBILITY_PUBLIC

        val player = mediaSession.player
        val isActivePlayback = player.playWhenReady &&
            player.playbackState != Player.STATE_IDLE &&
            player.playbackState != Player.STATE_ENDED

        // DefaultMediaNotificationProvider builds notifications with setOngoing(false)
        // and no explicit transport category; mark ongoing while actively playing so
        // system capsules and Live Updates treat active playback as ongoing.
        if (isActivePlayback) {
            notification.flags = (notification.flags or Notification.FLAG_ONGOING_EVENT) and
                Notification.FLAG_GROUP_SUMMARY.inv()
        }

        val extras = notification.extras ?: Bundle().also { notification.extras = it }
        // Android 16+ Live Updates reject colorized notifications.
        extras.putBoolean(Notification.EXTRA_COLORIZED, false)

        if (Build.VERSION.SDK_INT >= 36) {
            val hasTitle = !extras.getCharSequence(Notification.EXTRA_TITLE).isNullOrBlank()
            if (isActivePlayback && hasTitle) {
                // String literal matches Notification.EXTRA_REQUEST_PROMOTED_ONGOING
                // (API 36.1+) while remaining safe on API 36.0 devices.
                extras.putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
            } else {
                extras.remove(EXTRA_REQUEST_PROMOTED_ONGOING)
            }
        }

        VivoOriginIsland.sync(
            context = appContext,
            mediaSession = mediaSession,
            smallIconResId = smallIconResId,
            isActivePlayback = isActivePlayback,
            fallbackTitle = extras.getCharSequence(Notification.EXTRA_TITLE),
            fallbackContent = extras.getCharSequence(Notification.EXTRA_TEXT),
        )
    }

    private companion object {
        const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
    }
}
