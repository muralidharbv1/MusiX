package com.music.musix.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import com.music.musix.R
import java.util.ArrayList

/**
 * Companion Origin Island (SuperX) notification emitter for vivo / iQOO devices
 * running OriginOS.
 *
 * Uses a dedicated low-importance silent notification rather than overloading
 * the primary Media3 MediaStyle card so playback controls, seekbar, and lock
 * screen media rendering remain intact. Completely no-ops on non-vivo/iQOO
 * hardware and never throws into playback code.
 */
object VivoOriginIsland {

    private const val CHANNEL_ID = "brano_origin_island"
    private const val CHANNEL_NAME = "Origin Island"
    private const val NOTIFICATION_ID = 3001
    private const val GROUP_KEY = "brano_origin_island_group"

    private const val OP_SHOW = 0
    private const val OP_END = 2
    private const val SCENE = "TRAIN"

    private const val LEFT_TEMPLATE_STANDARD = 1
    private const val RIGHT_TEMPLATE_RHYTHM = 1
    private const val WAVE_COLOR_WHITE = 0xFFFFFFFF.toInt()

    private val isSupportedDevice: Boolean by lazy {
        val brand = Build.BRAND.orEmpty()
        val manufacturer = Build.MANUFACTURER.orEmpty()
        brand.contains("vivo", ignoreCase = true) ||
            brand.contains("iqoo", ignoreCase = true) ||
            manufacturer.contains("vivo", ignoreCase = true) ||
            manufacturer.contains("iqoo", ignoreCase = true)
    }

    @Volatile
    private var channelCreated = false

    @Volatile
    private var sceneRegistered = false

    @Volatile
    private var lastPostedKey: String? = null

    @OptIn(UnstableApi::class)
    fun sync(
        context: Context,
        mediaSession: MediaSession,
        @DrawableRes smallIconResId: Int,
        isActivePlayback: Boolean,
        fallbackTitle: CharSequence? = null,
        fallbackContent: CharSequence? = null,
    ) {
        if (!isSupportedDevice) return

        val appContext = context.applicationContext ?: context
        if (!isActivePlayback) {
            if (lastPostedKey != null) unmount(appContext, smallIconResId)
            return
        }

        val metadata = mediaSession.player.mediaMetadata
        val title = metadata.title?.toString()?.takeIf { it.isNotBlank() }
            ?: fallbackTitle?.toString()?.takeIf { it.isNotBlank() }
            ?: return
        val content = metadata.artist?.toString()?.takeIf { it.isNotBlank() }
            ?: fallbackContent?.toString()?.takeIf { it.isNotBlank() }
            ?: appContext.getString(R.string.app_name)

        val key = "$title\n$content"
        if (key == lastPostedKey) return

        post(
            context = appContext,
            title = title,
            content = content,
            smallIconResId = smallIconResId,
            contentIntent = mediaSession.sessionActivity,
        )
        lastPostedKey = key
    }

    fun unmount(
        context: Context,
        @DrawableRes smallIconResId: Int = R.drawable.ic_notification_logo,
    ) {
        if (!isSupportedDevice) return
        val hadActive = lastPostedKey != null
        lastPostedKey = null
        if (!hadActive) return

        val appContext = context.applicationContext ?: context
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            ensureChannel(manager)
            val endExtras = Bundle().apply {
                putInt("notification.superx.operation", OP_END)
            }
            val endNotification = NotificationCompat.Builder(appContext, CHANNEL_ID)
                .setSmallIcon(smallIconResId)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setGroup(GROUP_KEY)
                .addExtras(endExtras)
                .build()
            manager.notify(NOTIFICATION_ID, endNotification)
        }
        runCatching { manager.cancel(NOTIFICATION_ID) }
    }

    private fun post(
        context: Context,
        title: String,
        content: String,
        @DrawableRes smallIconResId: Int,
        contentIntent: PendingIntent?,
    ) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            ensureChannel(manager)
            registerSceneOnce(context, manager)

            // Share a single lightweight resource Icon across all SuperX bundles
            // so the framework resolves it consistently without duplicating Bitmaps.
            val sharedIcon = Icon.createWithResource(context, smallIconResId)
            val extras = buildShowExtras(title = title, content = content, icon = sharedIcon)

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(smallIconResId)
                .setContentTitle(title)
                .setContentText(content)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setGroup(GROUP_KEY)
                .apply {
                    if (contentIntent != null) setContentIntent(contentIntent)
                }

            builder.extras.putAll(extras)
            manager.notify(NOTIFICATION_ID, builder.build())
        }
    }

    private fun buildShowExtras(
        title: String,
        content: String,
        icon: Icon,
    ): Bundle = Bundle().apply {
        putInt("notification.superx.operation", OP_SHOW)
        putBoolean("notification.superx.showNotify", true)
        putInt("notification.superx.template", 1)
        putString("notification.superx.scene", SCENE)
        putInt("notification.superx.changedRecord", 0)

        putBundle(
            "notification.superx.baseInfos",
            Bundle().apply {
                putCharSequence("notification.superx.baseInfos.title", title)
                putCharSequence("notification.superx.baseInfos.content", content)
                putParcelable("notification.superx.baseInfos.icon", icon)
            },
        )

        putBundle(
            "notification.superx.capsule",
            Bundle().apply {
                putInt("notification.superx.capsule.state", 1)
                putCharSequence("notification.superx.capsule.content", title)
                putParcelable("notification.superx.capsule.icon", icon)
            },
        )

        putBundle(
            "notification.superx.infos",
            Bundle().apply {
                putString("notification.superx.infos.describe", title)
                putString("notification.superx.infos.coreInfo", content)
                putParcelable("notification.superx.infos.image", icon)
            },
        )

        putBundle(
            "notification.superx.shortInfos",
            Bundle().apply {
                putString("notification.superx.shortInfos.describeShort", title)
                putString("notification.superx.shortInfos.coreInfoShort", content)
                putParcelable("notification.superx.shortInfos.image", icon)
            },
        )

        putBundle(
            "notification.superx.island",
            Bundle().apply {
                putInt("island.superx.leftTemplate", LEFT_TEMPLATE_STANDARD)
                putInt("island.superx.rightTemplate", RIGHT_TEMPLATE_RHYTHM)
                putBundle(
                    "island.superx.leftInfo",
                    Bundle().apply {
                        putString("island.superx.leftInfo.content", title)
                        putParcelable("island.superx.leftInfo.icon", icon)
                    },
                )
                putBundle(
                    "island.superx.rightInfo",
                    Bundle().apply {
                        putInt("island.superx.rightInfo.waveState", 1)
                        putIntegerArrayList(
                            "island.superx.rightInfo.waveColor",
                            ArrayList<Int>(1).apply { add(WAVE_COLOR_WHITE) },
                        )
                    },
                )
            },
        )
    }

    private fun ensureChannel(manager: NotificationManager) {
        if (channelCreated) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
        channelCreated = true
    }

    private fun registerSceneOnce(context: Context, manager: NotificationManager) {
        if (sceneRegistered) return
        sceneRegistered = true
        runCatching {
            val method = NotificationManager::class.java.getMethod(
                "setSuperXInfosSceneList",
                MutableList::class.java,
                MutableList::class.java,
                MutableList::class.java,
                MutableList::class.java,
            )
            method.invoke(
                manager,
                arrayListOf(SCENE),
                arrayListOf("true"),
                arrayListOf(context.packageName),
                arrayListOf("true"),
            )
        }
    }
}
