package com.afternet.util

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.afternet.R
import com.afternet.protocol.EmergencyBody
import com.afternet.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.sin

/**
 * Throttled, strictly bounded partial wake lock helper so screen-off BLE discovery, GATT frame
 * exchange, and incoming emergency alerts complete cleanly even while the phone is locked.
 */
object BriefWakeLock {
    private const val MIN_REACQUIRE_INTERVAL_MS = 3_000L
    private val lastAcquireMs = AtomicLong(0L)

    @SuppressLint("WakelockTimeout")
    fun pulse(context: Context, tag: String = "afternet:ble_transfer", timeoutMs: Long = 8_000L) {
        val now = System.currentTimeMillis()
        val prev = lastAcquireMs.get()
        if (now - prev < MIN_REACQUIRE_INTERVAL_MS) return
        if (!lastAcquireMs.compareAndSet(prev, now)) return

        runCatching {
            val pm = context.applicationContext.getSystemService(PowerManager::class.java) ?: return
            val boundedMs = timeoutMs.coerceIn(1_000L, 15_000L)
            val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag)
            wakeLock.setReferenceCounted(false)
            wakeLock.acquire(boundedMs)
        }
    }
}

enum class IncomingAlertKind {
    CRITICAL_SOS,
    SAFE_CHECKIN,
}

/**
 * Pure classification and honest alert-copy policy for incoming SOS messages.
 * P5 / SAFE_CHECKIN entries stay calm and never fire the 3 kHz acoustic alert.
 */
object IncomingAlertPolicy {
    fun classify(category: String, priority: Int): IncomingAlertKind =
        if (category.equals("SAFE_CHECKIN", ignoreCase = true) || priority >= 5) {
            IncomingAlertKind.SAFE_CHECKIN
        } else {
            IncomingAlertKind.CRITICAL_SOS
        }

    fun shouldPlayAcousticAlert(kind: IncomingAlertKind, soundEnabled: Boolean): Boolean =
        kind == IncomingAlertKind.CRITICAL_SOS && soundEnabled

    fun notificationTitle(category: String, priority: Int): String =
        if (classify(category, priority) == IncomingAlertKind.SAFE_CHECKIN) {
            "Safe Check-In Received"
        } else {
            "P$priority ${category.replace('_', ' ')} SOS Received"
        }

    fun notificationBody(content: String, kind: IncomingAlertKind): String {
        val preview = content.trim().take(120)
        return when (kind) {
            IncomingAlertKind.CRITICAL_SOS ->
                "$preview\nSaved offline for peer relay · Tap to inspect"
            IncomingAlertKind.SAFE_CHECKIN ->
                "$preview\nSaved locally · Not a critical emergency"
        }
    }
}

/**
 * Dispatches heads-up lock-screen notifications (backed by the bundled 3 kHz triple-pulse WAV
 * channel sound on ALARM stream), haptics, in-app alert banners, and an AudioTrack fallback when
 * notifications are suppressed, every time a new critical SOS arrives from a nearby peer.
 */
class IncomingSosAlertNotifier(
    context: Context,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext
    private val alertPlaying = AtomicBoolean(false)
    private val lastAudioAlertMs = AtomicLong(0L)
    private val notificationCounter = AtomicInteger(0)

    private val _inAppAlerts = MutableSharedFlow<EmergencyBody>(extraBufferCapacity = 16)
    val inAppAlerts: SharedFlow<EmergencyBody> = _inAppAlerts.asSharedFlow()

    fun notifyIncoming(body: EmergencyBody, soundEnabled: Boolean) {
        val kind = IncomingAlertPolicy.classify(body.category, body.priority)
        BriefWakeLock.pulse(appContext, "afternet:incoming_sos_alert", 8_000L)
        _inAppAlerts.tryEmit(body)

        ensureChannels()
        val posted = postNotificationIfPermitted(body, kind, soundEnabled)

        if (IncomingAlertPolicy.shouldPlayAcousticAlert(kind, soundEnabled)) {
            vibrateEmergencyPattern()
            if (!posted) {
                playEmergencyTriplePulseFallback()
            }
            Log.i(
                TAG,
                "Emergency 3kHz alert + notification dispatched for ${body.messageId} (P${body.priority} ${body.category}, posted=$posted)",
            )
        } else {
            Log.i(
                TAG,
                "Calm notification dispatched for ${body.messageId} (kind=$kind soundEnabled=$soundEnabled, posted=$posted)",
            )
        }
    }

    private fun ensureChannels() {
        val nm = appContext.getSystemService(NotificationManager::class.java) ?: return
        runCatching { nm.deleteNotificationChannel(LEGACY_CHANNEL_EMERGENCY_V1) }
        runCatching { nm.deleteNotificationChannel(LEGACY_CHANNEL_SAFE_V1) }

        val soundUri = Uri.parse("android.resource://${appContext.packageName}/${R.raw.sos_alert_3khz}")
        val alarmAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val emergencyChannel = NotificationChannel(
            CHANNEL_EMERGENCY_ALERTS,
            "AFTERNET Emergency SOS Alerts",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Heads-up 3 kHz alerts when a nearby peer relays an offline emergency SOS"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 350, 150, 350, 150, 500)
            enableLights(true)
            setSound(soundUri, alarmAttrs)
        }
        val emergencySilentChannel = NotificationChannel(
            CHANNEL_EMERGENCY_SILENT,
            "AFTERNET Emergency SOS Alerts (Muted)",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Heads-up alerts without audio when 3 kHz SOS alert sound is muted in Settings"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 300, 150, 300)
            setSound(null, null)
        }
        val safeChannel = NotificationChannel(
            CHANNEL_SAFE_CHECKIN,
            "AFTERNET Safe Check-Ins",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Low-urgency notifications when a nearby peer relays a Safe Check-In"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(emergencyChannel)
        nm.createNotificationChannel(emergencySilentChannel)
        nm.createNotificationChannel(safeChannel)
    }

    private fun postNotificationIfPermitted(
        body: EmergencyBody,
        kind: IncomingAlertKind,
        soundEnabled: Boolean,
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val nm = appContext.getSystemService(NotificationManager::class.java) ?: return false
        val notifId = NOTIFICATION_ID_BASE + (notificationCounter.incrementAndGet() and 0x7FFF)
        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_REPORT_ID, body.messageId)
        }
        val contentPending = PendingIntent.getActivity(
            appContext,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val channelId = when {
            kind == IncomingAlertKind.SAFE_CHECKIN -> CHANNEL_SAFE_CHECKIN
            soundEnabled -> CHANNEL_EMERGENCY_ALERTS
            else -> CHANNEL_EMERGENCY_SILENT
        }
        val title = IncomingAlertPolicy.notificationTitle(body.category, body.priority)
        val text = IncomingAlertPolicy.notificationBody(body.content, kind)

        val builder = NotificationCompat.Builder(appContext, channelId)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSmallIcon(
                if (kind == IncomingAlertKind.CRITICAL_SOS) {
                    android.R.drawable.stat_sys_warning
                } else {
                    android.R.drawable.ic_menu_info_details
                },
            )
            .setContentIntent(contentPending)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setOnlyAlertOnce(false)
            .setAutoCancel(true)

        if (kind == IncomingAlertKind.CRITICAL_SOS) {
            builder
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
        } else {
            builder
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        }

        return runCatching {
            nm.notify(notifId, builder.build())
            true
        }.getOrDefault(false)
    }

    private fun playEmergencyTriplePulseFallback() {
        val now = System.currentTimeMillis()
        val prev = lastAudioAlertMs.get()
        if (now - prev < AUDIO_OVERLAP_GUARD_MS) return
        if (!alertPlaying.compareAndSet(false, true)) return
        lastAudioAlertMs.set(now)

        scope.launch(Dispatchers.IO) {
            var track: AudioTrack? = null
            try {
                val sampleRate = 22_050
                val pulseSamples = sampleRate * 220 / 1000
                val gapSamples = sampleRate * 140 / 1000
                val totalSamples = pulseSamples * 3 + gapSamples * 2
                val pcm = ShortArray(totalSamples)
                val freqHz = 3000.0
                val fade = 220

                fun writePulseAt(offset: Int) {
                    for (i in 0 until pulseSamples) {
                        val env = when {
                            i < fade -> i.toDouble() / fade
                            i > pulseSamples - fade -> (pulseSamples - i).toDouble() / fade
                            else -> 1.0
                        }
                        pcm[offset + i] =
                            (sin(2.0 * PI * freqHz * i / sampleRate) * Short.MAX_VALUE * 0.85 * env).toInt().toShort()
                    }
                }
                writePulseAt(0)
                writePulseAt(pulseSamples + gapSamples)
                writePulseAt((pulseSamples + gapSamples) * 2)

                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(pcm.size * 2)
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                delay(1_050L)
            } catch (_: Throwable) {
                // Hardware audio unavailable in Robolectric / restricted environments
            } finally {
                runCatching {
                    track?.stop()
                    track?.release()
                }
                alertPlaying.set(false)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateEmergencyPattern() {
        runCatching {
            val pattern = longArrayOf(0L, 280L, 140L, 280L, 140L, 420L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(VibratorManager::class.java)
                vm?.defaultVibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                val v = appContext.getSystemService(Vibrator::class.java)
                v?.vibrate(VibrationEffect.createWaveform(pattern, -1))
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_REPORT_ID = "com.afternet.extra.OPEN_REPORT_ID"
        const val CHANNEL_EMERGENCY_ALERTS = "afternet_sos_alerts_v2"
        const val CHANNEL_EMERGENCY_SILENT = "afternet_sos_alerts_silent_v2"
        const val CHANNEL_SAFE_CHECKIN = "afternet_safe_checkin_v2"
        private const val LEGACY_CHANNEL_EMERGENCY_V1 = "afternet_sos_alerts_v1"
        private const val LEGACY_CHANNEL_SAFE_V1 = "afternet_safe_checkin_v1"
        private const val NOTIFICATION_ID_BASE = 2000
        private const val AUDIO_OVERLAP_GUARD_MS = 400L
        private const val TAG = "AfternetAlert"
    }
}
