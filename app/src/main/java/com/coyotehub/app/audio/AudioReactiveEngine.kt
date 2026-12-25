package com.coyotehub.app.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class AudioFrame(
    val active: Boolean = false,
    val level: Float = 0f,      // 0..1 RMS envelope
    val brightness: Float = 0f, // 0..1 zero-crossing rate proxy for pitch/frequency
    val suggestedFreqMs: Int = 50,
    val suggestedPulseWidth: Int = 0
)

/**
 * 音频律动引擎：使用麦克风 PCM 能量和过零率驱动实时波形频率与脉宽
 */
class AudioReactiveEngine(private val scope: CoroutineScope) {
    private val _frame = MutableStateFlow(AudioFrame())
    val frame: StateFlow<AudioFrame> = _frame.asStateFlow()

    private var job: Job? = null
    private var simulatedMode = false

    @SuppressLint("MissingPermission")
    fun start(sensitivity: Float = 1.0f, allowFallbackSimulation: Boolean = true): Boolean {
        stop()
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val recorder = runCatching {
            if (minBuf > 0) {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            } else null
        }.getOrNull()

        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder?.release()
            if (!allowFallbackSimulation) return false
            // 无麦克风权限时退化为模拟节奏，方便演示
            simulatedMode = true
            job = scope.launch(Dispatchers.Default) {
                var t = 0
                while (isActive) {
                    val beat = ((kotlin.math.sin(t * 0.45) + 1) / 2 * 0.65 +
                        (if (t % 8 == 0) 0.35 else 0.0)).toFloat().coerceIn(0f, 1f)
                    val bright = ((kotlin.math.cos(t * 0.17) + 1) / 2).toFloat()
                    _frame.value = AudioFrame(
                        active = true,
                        level = beat,
                        brightness = bright,
                        suggestedFreqMs = (120 - bright * 105).roundToInt().coerceIn(10, 200),
                        suggestedPulseWidth = (beat * 100 * sensitivity).roundToInt().coerceIn(0, 100)
                    )
                    t++
                    delay(50L)
                }
            }
            return true
        }

        simulatedMode = false
        job = scope.launch(Dispatchers.IO) {
            val buf = ShortArray(800) // ~50ms @ 16kHz
            var smooth = 0f
            try {
                recorder.startRecording()
                while (isActive) {
                    val n = recorder.read(buf, 0, buf.size)
                    if (n > 0) {
                        var sumSq = 0.0
                        var zeroCross = 0
                        for (i in 0 until n) {
                            val v = buf[i] / 32768.0
                            sumSq += v * v
                            if (i > 0 && ((buf[i - 1] >= 0 && buf[i] < 0) || (buf[i - 1] < 0 && buf[i] >= 0))) {
                                zeroCross++
                            }
                        }
                        val rms = sqrt(sumSq / n).toFloat()
                        val rawLevel = (rms * 5.0f * sensitivity).coerceIn(0f, 1f)
                        smooth = smooth * 0.55f + rawLevel * 0.45f
                        val bright = (zeroCross.toFloat() / (n * 0.35f)).coerceIn(0f, 1f)
                        val freqMs = (140 - bright * 125).roundToInt().coerceIn(10, 200)
                        val pulseW = if (abs(smooth) < 0.04f) 0 else (smooth * 100f).roundToInt().coerceIn(0, 100)
                        _frame.value = AudioFrame(
                            active = true,
                            level = smooth,
                            brightness = bright,
                            suggestedFreqMs = freqMs,
                            suggestedPulseWidth = pulseW
                        )
                    }
                }
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                _frame.value = AudioFrame()
            }
        }
        return true
    }

    fun isSimulated(): Boolean = simulatedMode

    fun stop() {
        job?.cancel()
        job = null
        simulatedMode = false
        _frame.value = AudioFrame()
    }
}
