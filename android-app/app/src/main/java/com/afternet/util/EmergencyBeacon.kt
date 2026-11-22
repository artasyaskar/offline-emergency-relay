package com.afternet.util

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/**
 * Pure offline survival signaling tools (user-activated only):
 * - Physical Morse SOS flashlight beacon (`··· --- ···`) using Camera2 torch API (no CAMERA permission needed on API 26+).
 * - Pulsed 3 kHz acoustic rescue whistle using AudioTrack (`USAGE_ALARM`).
 */
class EmergencyBeacon(context: Context) {

    private val appContext = context.applicationContext
    private var torchJob: Job? = null
    private var whistleJob: Job? = null

    fun findFlashCameraId(): String? = runCatching {
        val cm = appContext.getSystemService(CameraManager::class.java) ?: return null
        cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    }.getOrNull()

    fun hasFlashlight(): Boolean = findFlashCameraId() != null

    fun startSosTorch(scope: CoroutineScope, onActiveChanged: (Boolean) -> Unit): Boolean {
        val cameraId = findFlashCameraId() ?: return false
        val cm = runCatching { appContext.getSystemService(CameraManager::class.java) }.getOrNull() ?: return false
        stopSosTorch(onActiveChanged)
        onActiveChanged(true)
        // Standard Morse SOS unit = 180 ms (dot 1u, dash 3u, intra-gap 1u, char-gap 3u, word-gap 7u)
        val unitMs = 180L
        val pattern = longArrayOf(
            // S: · · ·
            unitMs, unitMs, unitMs, unitMs, unitMs, unitMs * 3,
            // O: — — —
            unitMs * 3, unitMs, unitMs * 3, unitMs, unitMs * 3, unitMs * 3,
            // S: · · ·
            unitMs, unitMs, unitMs, unitMs, unitMs, unitMs * 7,
        )
        torchJob = scope.launch(Dispatchers.Default) {
            try {
                while (isActive) {
                    var i = 0
                    while (i < pattern.size && isActive) {
                        val on = (i % 2) == 0
                        runCatching { cm.setTorchMode(cameraId, on) }
                        delay(pattern[i])
                        i++
                    }
                }
            } catch (_: CancellationException) {
                // normal cancellation
            } finally {
                runCatching { cm.setTorchMode(cameraId, false) }
                onActiveChanged(false)
            }
        }
        return true
    }

    fun stopSosTorch(onActiveChanged: (Boolean) -> Unit) {
        torchJob?.cancel()
        torchJob = null
        val cameraId = findFlashCameraId()
        if (cameraId != null) {
            runCatching { appContext.getSystemService(CameraManager::class.java)?.setTorchMode(cameraId, false) }
        }
        onActiveChanged(false)
    }

    fun startWhistle(scope: CoroutineScope, onActiveChanged: (Boolean) -> Unit) {
        stopWhistle(onActiveChanged)
        onActiveChanged(true)
        whistleJob = scope.launch(Dispatchers.IO) {
            var track: AudioTrack? = null
            try {
                val sampleRate = 22_050
                val durationMs = 500
                val sampleCount = sampleRate * durationMs / 1000
                val pcm = ShortArray(sampleCount)
                val freqHz = 3000.0
                for (i in pcm.indices) {
                    // 10ms fade-in/out envelope to prevent speaker clicks
                    val env = when {
                        i < 220 -> i / 220.0
                        i > sampleCount - 220 -> (sampleCount - i) / 220.0
                        else -> 1.0
                    }
                    pcm[i] = (sin(2.0 * PI * freqHz * i / sampleRate) * Short.MAX_VALUE * 0.85 * env).toInt().toShort()
                }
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
                while (isActive) {
                    runCatching {
                        track.stop()
                        track.reloadStaticData()
                        track.play()
                    }
                    delay(1_100L)
                }
            } catch (_: CancellationException) {
                // normal cancellation
            } catch (_: Throwable) {
                // hardware audio unavailable in test/restricted environments
            } finally {
                runCatching {
                    track?.stop()
                    track?.release()
                }
                onActiveChanged(false)
            }
        }
    }

    fun stopWhistle(onActiveChanged: (Boolean) -> Unit) {
        whistleJob?.cancel()
        whistleJob = null
        onActiveChanged(false)
    }

    fun stopAll() {
        torchJob?.cancel()
        torchJob = null
        whistleJob?.cancel()
        whistleJob = null
        val cameraId = findFlashCameraId()
        if (cameraId != null) {
            runCatching { appContext.getSystemService(CameraManager::class.java)?.setTorchMode(cameraId, false) }
        }
    }
}
