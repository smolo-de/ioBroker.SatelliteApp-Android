package com.example.ava.autostart

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.ava.MainActivity
import com.example.ava.R
import com.example.ava.language.localized
import com.example.ava.settings.VoiceSatelliteSettingsStore
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/** What the boot receiver does (docs/ARCHITECTURE.md §7.2 "Start"). */
enum class BootAction {
    /** Open MainActivity; it starts the satellite service in the foreground. */
    OPEN_ACTIVITY,

    /** Post a notification that opens the app with one tap. */
    NOTIFY,

    /** Nothing: autostart is off, or Android starts the app itself (it is the home app). */
    NOTHING,
}

/**
 * The decision of the boot receiver. A foreground service with the microphone may not be started from the
 * background on current Android, so the receiver never starts the service; it brings up the activity, which may.
 * Android lets an app start an activity from the background below API 29, or when it holds "display over other
 * apps"; otherwise only a notification is possible. The home app is started by Android after every boot and after
 * an update of itself, so it needs nothing (a second start could stack a second instance).
 *
 * @param autoStart the setting "start with the device"
 * @param sdk `Build.VERSION.SDK_INT`
 * @param canDrawOverlays `Settings.canDrawOverlays`
 * @param isHomeApp the app is the current home app ("offer as home screen" and chosen)
 */
fun bootAction(autoStart: Boolean, sdk: Int, canDrawOverlays: Boolean, isHomeApp: Boolean): BootAction = when {
    !autoStart -> BootAction.NOTHING
    isHomeApp -> BootAction.NOTHING
    sdk < Build.VERSION_CODES.Q || canDrawOverlays -> BootAction.OPEN_ACTIVITY
    else -> BootAction.NOTIFY
}

/** Whether the settings should show the hint to allow "display over other apps" (autostart on, API 29+). */
fun needsOverlayPermission(autoStart: Boolean, sdk: Int, canDrawOverlays: Boolean): Boolean =
    autoStart && sdk >= Build.VERSION_CODES.Q && !canDrawOverlays

/** The app may draw over other apps (which also allows it to start an activity from the background). */
fun Context.canDrawOverlays(): Boolean = Settings.canDrawOverlays(this)

/** The system screen where the user allows "display over other apps" for this app. */
fun Context.overlayPermissionIntent(): Intent =
    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))

/** The app is the current home app. */
fun Context.isHomeApp(): Boolean {
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    val resolved = packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
    return resolved?.activityInfo?.packageName == packageName
}

/**
 * "Offer as home screen": the launcher alias of MainActivity (`HomeAlias` in the manifest, `HOME` + `DEFAULT`,
 * disabled by default). Enabled, Android asks which home app to use the next time the home button is pressed.
 */
object HomeScreenAlias {
    private const val CLASS_NAME = "com.example.ava.HomeAlias"

    private fun Context.component() = ComponentName(packageName, CLASS_NAME)

    fun isEnabled(context: Context): Boolean =
        context.packageManager.getComponentEnabledSetting(context.component()) ==
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    fun setEnabled(context: Context, enabled: Boolean) {
        context.packageManager.setComponentEnabledSetting(
            context.component(),
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP,
        )
    }
}

private const val AUTOSTART_CHANNEL_ID = "Autostart"
private const val AUTOSTART_NOTIFICATION_ID = 3

/**
 * After a boot or an update of the app: opens the app or posts a notification, as [bootAction] decides. The app
 * starts the satellite itself when it opens with autostart on (`ServiceViewModel.autoStartServiceIfRequired`).
 */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {
    @Inject
    lateinit var satelliteSettings: VoiceSatelliteSettingsStore

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                val action = bootAction(
                    autoStart = satelliteSettings.autoStart.get(),
                    sdk = Build.VERSION.SDK_INT,
                    canDrawOverlays = context.canDrawOverlays(),
                    isHomeApp = context.isHomeApp(),
                )
                Timber.i("Boot (%s): %s", intent.action, action)
                when (action) {
                    BootAction.OPEN_ACTIVITY -> context.startActivity(launchIntent(context))
                    BootAction.NOTIFY -> notifyStart(context)
                    BootAction.NOTHING -> {}
                }
            } catch (e: Exception) {
                Timber.e(e, "Autostart failed")
            } finally {
                pending.finish()
            }
        }
    }

    private fun launchIntent(context: Context) = Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun notifyStart(context: Context) {
        val texts = context.localized()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                AUTOSTART_CHANNEL_ID,
                texts.getString(R.string.notification_channel_autostart),
                NotificationManager.IMPORTANCE_HIGH,
            )
        )
        val tap = PendingIntent.getActivity(
            context, 0, launchIntent(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, AUTOSTART_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(texts.getString(R.string.notification_autostart_title))
            .setContentText(texts.getString(R.string.notification_autostart_text))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        if (NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            manager.notify(AUTOSTART_NOTIFICATION_ID, notification)
        } else {
            Timber.w("Autostart: notifications are off, cannot offer the start")
        }
    }
}
