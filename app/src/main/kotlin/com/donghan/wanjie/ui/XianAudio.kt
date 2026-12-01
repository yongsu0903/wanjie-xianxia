package com.donghan.wanjie.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * 「玄曜星穹」原生 `SoundPool` 声画同步音效层（零外部依赖、零音频资源缺失风险）。
 *
 * 启动时在应用缓存目录合成 8 组轻量 16-bit PCM 五声调式短音效并预加载至 [SoundPool]：
 * - [Cue.JADE_TAP]（点玉清音）
 * - [Cue.SCROLL_TURN]（翻卷轻响）
 * - [Cue.ALCHEMY_FIRE]（丹火轰鸣）
 * - [Cue.SWORD_CHIME]（剑鸣清越）
 * - [Cue.THUNDER]（天劫惊雷）
 * - [Cue.BREAKTHROUGH_BELL]（破境玉磬）
 * - [Cue.SEAL_STAMP]（落印低沉）
 * - [Cue.WARN_GONG]（警示短磬）
 */
class XianAudio(context: Context) {

    enum class Cue {
        JADE_TAP,
        SCROLL_TURN,
        ALCHEMY_FIRE,
        SWORD_CHIME,
        THUNDER,
        BREAKTHROUGH_BELL,
        SEAL_STAMP,
        WARN_GONG,
    }

    @Volatile
    var muted: Boolean = false

    private val pool: SoundPool
    private val soundIds = mutableMapOf<Cue, Int>()

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        pool = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(attrs)
            .build()

        val cacheDir = File(context.cacheDir, "xian_sfx").apply { mkdirs() }
        Thread {
            runCatching {
                for (cue in Cue.entries) {
                    val wav = File(cacheDir, "${cue.name.lowercase()}.wav")
                    if (!wav.exists() || wav.length() < 128L) {
                        writeWav(wav, synthesize(cue))
                    }
                    val id = pool.load(wav.absolutePath, 1)
                    soundIds[cue] = id
                }
            }
        }.start()
    }

    fun play(cue: Cue, volume: Float = 0.65f) {
        if (muted) return
        val id = soundIds[cue] ?: return
        if (id > 0) {
            val v = volume.coerceIn(0f, 1f)
            pool.play(id, v, v, 1, 0, 1f)
        }
    }

    fun release() {
        runCatching { pool.release() }
    }

    private fun synthesize(cue: Cue): ShortArray {
        val sr = 22050
        val durSec = when (cue) {
            Cue.JADE_TAP -> 0.14
            Cue.SCROLL_TURN -> 0.12
            Cue.ALCHEMY_FIRE -> 0.36
            Cue.SWORD_CHIME -> 0.32
            Cue.THUNDER -> 0.45
            Cue.BREAKTHROUGH_BELL -> 0.55
            Cue.SEAL_STAMP -> 0.16
            Cue.WARN_GONG -> 0.28
        }
        val n = (sr * durSec).toInt()
        val out = ShortArray(n)
        var rng = 0x5EED1234L
        fun noise(): Double {
            rng = rng * 6364136223846793005L + 1442695040888963407L
            return ((rng ushr 33).toDouble() / Int.MAX_VALUE) * 2.0 - 1.0
        }
        for (i in 0 until n) {
            val t = i.toDouble() / sr
            val sample = when (cue) {
                Cue.JADE_TAP -> {
                    val env = exp(-t * 28.0)
                    (sin(2 * PI * 880.0 * t) * 0.65 + sin(2 * PI * 1320.0 * t) * 0.35) * env * 0.55
                }
                Cue.SCROLL_TURN -> {
                    val env = exp(-t * 24.0)
                    (noise() * 0.35 + sin(2 * PI * 320.0 * t) * 0.25) * env * 0.45
                }
                Cue.ALCHEMY_FIRE -> {
                    val env = exp(-t * 6.5) * (1.0 - exp(-t * 40.0))
                    (noise() * 0.45 + sin(2 * PI * (110.0 + 40.0 * t) * t) * 0.55) * env * 0.65
                }
                Cue.SWORD_CHIME -> {
                    val env = exp(-t * 8.5)
                    (sin(2 * PI * 1046.5 * t) * 0.5 + sin(2 * PI * 1568.0 * t) * 0.35 + sin(2 * PI * 2093.0 * t) * 0.15) * env * 0.6
                }
                Cue.THUNDER -> {
                    val env = exp(-t * 5.0)
                    (noise() * 0.7 + sin(2 * PI * (68.0 - 18.0 * t) * t) * 0.5) * env * 0.8
                }
                Cue.BREAKTHROUGH_BELL -> {
                    // 五声宫商角徵羽和鸣玉磬
                    val env = exp(-t * 4.2)
                    (sin(2 * PI * 523.25 * t) * 0.45 + sin(2 * PI * 659.25 * t) * 0.30 + sin(2 * PI * 783.99 * t) * 0.25) * env * 0.72
                }
                Cue.SEAL_STAMP -> {
                    val env = exp(-t * 22.0)
                    (sin(2 * PI * 150.0 * t) * 0.8 + noise() * 0.2) * env * 0.65
                }
                Cue.WARN_GONG -> {
                    val env = exp(-t * 9.0)
                    (sin(2 * PI * 311.13 * t) * 0.6 + sin(2 * PI * 440.0 * t) * 0.4) * env * 0.58
                }
            }
            out[i] = (sample.coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort()
        }
        return out
    }

    private fun writeWav(file: File, pcm: ShortArray) {
        val sampleRate = 22050
        val dataSize = pcm.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1) // PCM
            putShort(1) // Mono
            putInt(sampleRate)
            putInt(sampleRate * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()
        val data = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (s in pcm) data.putShort(s)
        FileOutputStream(file).use {
            it.write(header)
            it.write(data.array())
        }
    }
}
