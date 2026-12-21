package com.example.game

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import com.example.math.Vec3
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.*

class AudioEngine(private val context: Context) {
    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(20)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val loadedIds = ConcurrentHashMap<String, Int>()
    private var ambientPlayer: MediaPlayer? = null
    private var jetPlayer: MediaPlayer? = null
    private var planePlayer: MediaPlayer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile var masterVolume: Float = 0.8f
    @Volatile var soundEnabled: Boolean = true
    @Volatile private var listenerX = 0f
    @Volatile private var listenerY = 0f
    @Volatile private var listenerZ = 0f
    @Volatile private var listenerYaw = 0f
    @Volatile private var playerStepStreamId: Int = 0

    @Volatile private var preloaded = false
    @Volatile private var released = false
    private val preloadLock = Any()

    fun preloadEssential() {
        if (preloaded || released) return
        synchronized(preloadLock) {
            if (preloaded || released) return
            val core = listOf(
                "ar_shot", "ar_burst", "pistol_shot", "pistol_silenced", "shotgun_shot",
                "sniper_shot", "cannon", "laser_shot", "plasma_shot", "ray_gun", "flare_shot",
                "ar_reload", "pistol_reload", "shotgun_rack", "hit_concrete", "hit_metal",
                "hit_wood", "ricochet", "flyby", "explosion", "explosion_big", "grenade_pin",
                "grenade_bounce", "step_dirt", "step_concrete", "step_gravel", "step_metal",
                "step_snow", "step_sand", "step_grass", "step_stone", "step_water", "jump", "land",
                "knife", "hitmarker", "low_ammo", "click", "countdown_beep", "victory", "game_over",
                "chest_open", "item_equip", "health", "ammo", "power_up", "hurt", "chute", "whoosh", "flame",
                "body_fall", "voice_headshot", "voice_double_kill", "voice_triple_kill",
                "voice_quadra_kill", "voice_penta_kill", "voice_ten_kills"
            )
            core.forEach { if (!released) loadSound(it) }
            preloaded = true
        }
    }

    fun scheduleTtsInit(delayMs: Long = 1500L) {
        mainHandler.postDelayed({
            if (released || tts != null) return@postDelayed
            try {
                tts = TextToSpeech(context) { status ->
                    if (!released && status == TextToSpeech.SUCCESS) {
                        tts?.language = Locale.US
                        ttsReady = true
                    }
                }
            } catch (_: Exception) {
            }
        }, delayMs)
    }

    private fun loadSound(name: String): Int {
        loadedIds[name]?.let { return it }
        return try {
            val afd = context.assets.openFd("audio/sfx/$name.ogg")
            val id = soundPool.load(afd, 1)
            afd.close()
            loadedIds[name] = id
            id
        } catch (_: Exception) {
            0
        }
    }

    fun setListener(x: Float, y: Float, z: Float, yaw: Float) {
        listenerX = x; listenerY = y; listenerZ = z; listenerYaw = yaw
    }

    fun stopPlayerSteps() {
        val sid = playerStepStreamId
        if (sid != 0) {
            soundPool.stop(sid)
            playerStepStreamId = 0
        }
    }

    fun play(
        name: String,
        vol: Float = 1f,
        pos: Vec3? = null,
        refDist: Float = 6f,
        maxDist: Float = 120f,
        jitter: Float = 0f
    ) {
        if (!soundEnabled || masterVolume <= 0.01f) return
        val id = loadedIds[name] ?: loadSound(name)
        if (id == 0) return

        var gain = vol * masterVolume
        var pan = 0f
        if (pos != null) {
            val dx = pos.x - listenerX
            val dy = pos.y - listenerY
            val dz = pos.z - listenerZ
            val dist = sqrt(dx * dx + dy * dy + dz * dz)
            if (dist > maxDist) return
            val atten = (refDist / max(refDist, dist)).coerceAtMost(1f).pow(1.4f)
            gain *= atten
            val rx = cos(listenerYaw)
            val rz = -sin(listenerYaw)
            pan = if (dist > 0.5f) ((dx * rx + dz * rz) / dist).coerceIn(-1f, 1f) else 0f
        }
        if (gain < 0.01f) return

        val left = (gain * (1f - max(0f, pan) * 0.75f)).coerceIn(0f, 1f)
        val right = (gain * (1f - max(0f, -pan) * 0.75f)).coerceIn(0f, 1f)
        val rate = if (jitter > 0f) (1f + ((Math.random().toFloat() - 0.5f) * jitter)).coerceIn(0.6f, 1.6f) else 1f
        val isLocalStep = pos == null && name.startsWith("step_")
        if (isLocalStep) stopPlayerSteps()
        val streamId = soundPool.play(id, left, right, 1, 0, rate)
        if (isLocalStep && streamId != 0) {
            playerStepStreamId = streamId
        }
    }

    fun startAmbient(sfxName: String) {
        stopAmbient()
        if (!soundEnabled) return
        ambientPlayer = createLoopPlayer(sfxName, 0.22f * masterVolume)
    }

    fun stopAmbient() {
        ambientPlayer?.runCatching { stop(); release() }
        ambientPlayer = null
    }

    fun setPlaneLoop(active: Boolean) {
        if (active && planePlayer == null && soundEnabled) {
            planePlayer = createLoopPlayer("plane", 0.35f * masterVolume)
        } else if (!active && planePlayer != null) {
            planePlayer?.runCatching { stop(); release() }
            planePlayer = null
        }
    }

    fun setJetLoop(active: Boolean) {
        if (active && jetPlayer == null && soundEnabled) {
            jetPlayer = createLoopPlayer("jet", 0.45f * masterVolume)
        } else if (!active && jetPlayer != null) {
            jetPlayer?.runCatching { stop(); release() }
            jetPlayer = null
        }
    }

    fun refreshVolumes() {
        val v = if (soundEnabled) masterVolume else 0f
        ambientPlayer?.runCatching { setVolume(0.22f * v, 0.22f * v) }
        jetPlayer?.runCatching { setVolume(0.45f * v, 0.45f * v) }
        planePlayer?.runCatching { setVolume(0.35f * v, 0.35f * v) }
    }

    fun playHeadshotVoice() {
        if (!soundEnabled) return
        val id = loadedIds["voice_headshot"] ?: loadSound("voice_headshot")
        if (id != 0) {
            val vGain = (masterVolume * 1.25f).coerceIn(0.65f, 1.0f)
            soundPool.play(id, vGain, vGain, 2, 0, 1f)
        } else if (ttsReady) {
            try {
                tts?.setPitch(0.82f)
                tts?.setSpeechRate(0.95f)
                tts?.speak("Headshot", TextToSpeech.QUEUE_FLUSH, null, "hs")
            } catch (_: Exception) {
            }
        }
    }

    fun playMultiKillVoice(kills: Int, delayMs: Long = 0L) {
        if (!soundEnabled) return
        val (sfx, text) = when (kills) {
            2 -> "voice_double_kill" to "Double kill"
            3 -> "voice_triple_kill" to "Triple kill"
            4 -> "voice_quadra_kill" to "Quadra kill"
            5 -> "voice_penta_kill" to "Penta kill"
            10 -> "voice_ten_kills" to "Ten kills"
            else -> return
        }
        val fire = Runnable {
            if (!soundEnabled) return@Runnable
            val id = loadedIds[sfx] ?: loadSound(sfx)
            if (id != 0) {
                val vGain = (masterVolume * 1.25f).coerceIn(0.65f, 1.0f)
                soundPool.play(id, vGain, vGain, 2, 0, 1f)
            } else if (ttsReady) {
                try {
                    tts?.setPitch(0.86f)
                    tts?.setSpeechRate(0.95f)
                    tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "mk_$kills")
                } catch (_: Exception) {
                }
            }
        }
        if (delayMs > 0L) {
            mainHandler.postDelayed(fire, delayMs)
        } else {
            fire.run()
        }
    }

    private fun createLoopPlayer(name: String, vol: Float): MediaPlayer? {
        return try {
            val afd = context.assets.openFd("audio/sfx/$name.ogg")
            MediaPlayer().apply {
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                isLooping = true
                setVolume(vol, vol)
                prepare()
                start()
            }
        } catch (_: Exception) {
            null
        }
    }

    fun release() {
        released = true
        mainHandler.removeCallbacksAndMessages(null)
        stopAmbient()
        setPlaneLoop(false)
        setJetLoop(false)
        soundPool.release()
        tts?.shutdown()
    }
}
