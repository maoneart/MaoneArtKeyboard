package com.maoneart.ioskeyboard.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import com.maoneart.ioskeyboard.R
import com.maoneart.ioskeyboard.preferences.KeyboardPreferences

class AudioHapticManager(private val context: Context, private val prefs: KeyboardPreferences) {

    var activeRootView: View? = null
    private val asyncExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()

    private val audioManager = try {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    } catch (_: Throwable) {
        null
    }

    // Zero-IPC Audio State Cache (avoids 3 synchronous AudioManager Binder IPCs on every keystroke)
    @Volatile private var cachedRingerMode: Int = AudioManager.RINGER_MODE_NORMAL
    @Volatile private var cachedSystemRatio: Float = 0.8f
    @Volatile private var cachedSystemMuted: Boolean = false
    @Volatile private var lastAudioSyncMs: Long = 0L
    private var pitchCycleIndex: Int = 0
    @Volatile private var lastHardwareVibMs: Long = 0L

    private var soundPool: SoundPool? = null
    private var soundStandardId: Int = 0
    private var soundSpacebarId: Int = 0
    private var soundDeleteId: Int = 0
    private var soundReturnId: Int = 0

    private var soundSamsungStdId: Int = 0
    private var soundSamsungSpaceId: Int = 0
    private var soundSamsungDelId: Int = 0

    private var soundMechStdId: Int = 0
    private var soundMechSpaceId: Int = 0
    private var soundMechDelId: Int = 0

    private var soundSoftStdId: Int = 0
    private var soundSoftSpaceId: Int = 0
    private var soundSoftDelId: Int = 0

    private val vibrator: Vibrator? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator ?: (context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    } catch (_: Throwable) {
        null
    }

    // Detect Linear Resonant Actuator (LRA) Taptic primitive support once at startup
    private val supportsPrimitiveClick: Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && vibrator != null) {
            vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)
        } else false
    } catch (_: Throwable) {
        false
    }

    private val supportsPrimitiveLowTick: Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && vibrator != null) {
            vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)
        } else false
    } catch (_: Throwable) {
        false
    }

    private val hapticAudioAttributes: AudioAttributes? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .build()
    } else null

    init {
        initSoundPool()
        refreshAudioState()
    }

    fun refreshAudioState() {
        val am = audioManager ?: return
        lastAudioSyncMs = System.currentTimeMillis()
        try {
            if (!asyncExecutor.isShutdown && !asyncExecutor.isTerminated) {
                asyncExecutor.execute {
                    try {
                        cachedRingerMode = am.ringerMode
                        val sysVol = am.getStreamVolume(AudioManager.STREAM_SYSTEM)
                        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_SYSTEM)
                        cachedSystemMuted = (sysVol <= 0)
                        cachedSystemRatio = if (maxVol > 0) (sysVol.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f) else 1.0f
                    } catch (_: Throwable) {}
                }
            }
        } catch (_: Throwable) {}
    }

    private fun initSoundPool() {
        try {
            val attrs = AudioAttributes.Builder()
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setLegacyStreamType(AudioManager.STREAM_SYSTEM)
                .build()

            soundPool = SoundPool.Builder()
                .setMaxStreams(8)
                .setAudioAttributes(attrs)
                .build()

            soundPool?.let { sp ->
                soundStandardId = sp.load(context, R.raw.keypress_standard, 1)
                soundSpacebarId = sp.load(context, R.raw.keypress_spacebar, 1)
                soundDeleteId = sp.load(context, R.raw.keypress_delete, 1)
                soundReturnId = sp.load(context, R.raw.keypress_return, 1)

                soundSamsungStdId = sp.load(context, R.raw.keypress_samsung_std, 1)
                soundSamsungSpaceId = sp.load(context, R.raw.keypress_samsung_space, 1)
                soundSamsungDelId = sp.load(context, R.raw.keypress_samsung_del, 1)

                soundMechStdId = sp.load(context, R.raw.keypress_mech_std, 1)
                soundMechSpaceId = sp.load(context, R.raw.keypress_mech_space, 1)
                soundMechDelId = sp.load(context, R.raw.keypress_mech_del, 1)

                soundSoftStdId = sp.load(context, R.raw.keypress_soft_std, 1)
                soundSoftSpaceId = sp.load(context, R.raw.keypress_soft_space, 1)
                soundSoftDelId = sp.load(context, R.raw.keypress_soft_del, 1)
            }
        } catch (_: Throwable) {}
    }

    fun destroy() {
        try {
            soundPool?.release()
            soundPool = null
            asyncExecutor.shutdownNow()
        } catch (_: Throwable) {}
    }

    fun playClickSound(view: View? = null, effectType: Int = AudioManager.FX_KEYPRESS_STANDARD) {
        if (!prefs.isSoundEnabled) return
        playSoundWithProfile(prefs.soundProfile, view, effectType)
    }

    fun previewSoundProfile(profile: String, view: View? = null) {
        refreshAudioState()
        playSoundWithProfile(profile, view, AudioManager.FX_KEYPRESS_STANDARD, ignoreMuteToggle = true)
    }

    fun previewHapticFeedback(view: View? = null) {
        triggerHapticFeedback(view = view, skipViewHaptic = false, ignoreToggle = true)
    }

    private fun playSoundWithProfile(
        profile: String,
        view: View? = null,
        effectType: Int = AudioManager.FX_KEYPRESS_STANDARD,
        ignoreMuteToggle: Boolean = false
    ) {
        if (!ignoreMuteToggle && !prefs.isSoundEnabled) return

        val am = audioManager ?: return
        try {
            val now = System.currentTimeMillis()
            if (now - lastAudioSyncMs > 1200L) {
                refreshAudioState()
            }

            // Respect ringer mode using zero-IPC cached state
            val ringerMode = cachedRingerMode
            if (ringerMode == AudioManager.RINGER_MODE_SILENT || ringerMode == AudioManager.RINGER_MODE_VIBRATE) {
                return
            }
            if (cachedSystemMuted) return

            val finalVolume = (cachedSystemRatio * prefs.soundVolume.coerceIn(0.1f, 1.0f)).coerceIn(0.01f, 1.0f)

            if (profile == "system") {
                if (!asyncExecutor.isShutdown && !asyncExecutor.isTerminated) {
                    asyncExecutor.execute {
                        try {
                            am.playSoundEffect(effectType, finalVolume)
                        } catch (_: Throwable) {
                            try {
                                val target = view ?: activeRootView
                                target?.playSoundEffect(android.view.SoundEffectConstants.CLICK)
                            } catch (_: Throwable) {}
                        }
                    }
                }
                return
            }

            val sp = soundPool
            val soundId = when (profile) {
                "samsung" -> when (effectType) {
                    AudioManager.FX_KEYPRESS_SPACEBAR -> soundSamsungSpaceId
                    AudioManager.FX_KEYPRESS_DELETE, AudioManager.FX_KEYPRESS_RETURN -> soundSamsungDelId
                    else -> soundSamsungStdId
                }
                "mechanical" -> when (effectType) {
                    AudioManager.FX_KEYPRESS_SPACEBAR -> soundMechSpaceId
                    AudioManager.FX_KEYPRESS_DELETE, AudioManager.FX_KEYPRESS_RETURN -> soundMechDelId
                    else -> soundMechStdId
                }
                "soft" -> when (effectType) {
                    AudioManager.FX_KEYPRESS_SPACEBAR -> soundSoftSpaceId
                    AudioManager.FX_KEYPRESS_DELETE, AudioManager.FX_KEYPRESS_RETURN -> soundSoftDelId
                    else -> soundSoftStdId
                }
                else -> when (effectType) {
                    AudioManager.FX_KEYPRESS_SPACEBAR -> soundSpacebarId
                    AudioManager.FX_KEYPRESS_DELETE -> soundDeleteId
                    AudioManager.FX_KEYPRESS_RETURN -> soundReturnId
                    else -> soundStandardId
                }
            }

            if (sp != null && soundId > 0) {
                // Subtle organic micro-pitch variation on letter keys for a warm, non-robotic typing feel
                val rate = if (effectType == AudioManager.FX_KEYPRESS_STANDARD) {
                    val idx = pitchCycleIndex
                    pitchCycleIndex = (pitchCycleIndex + 1) % 5
                    0.985f + idx * 0.0075f
                } else {
                    1.0f
                }
                sp.play(soundId, finalVolume, finalVolume, 1, 0, rate)
            } else if (!asyncExecutor.isShutdown && !asyncExecutor.isTerminated) {
                asyncExecutor.execute {
                    try {
                        am.playSoundEffect(effectType, finalVolume)
                    } catch (_: Throwable) {}
                }
            }
        } catch (_: Throwable) {}
    }

    /**
     * Refined Dual-Layer Taptic Haptic Engine:
     * - Eliminates double view-haptic collisions via skipViewHaptic when key touch listener already fired KEYBOARD_TAP.
     * - Uses Android 11+ LRA Primitive Composition (PRIMITIVE_LOW_TICK / PRIMITIVE_CLICK) when supported
     *   for a crisp, cushioned iOS Taptic feel with zero harsh motor buzzing.
     * - Falls back to calibrated hardware one-shot pulse for legacy ERM motors without blocking the UI thread.
     */
    fun triggerHapticFeedback(
        view: View? = null,
        skipViewHaptic: Boolean = false,
        ignoreToggle: Boolean = false
    ) {
        if (!ignoreToggle && !prefs.isHapticEnabled) return

        val strength = prefs.hapticStrength.coerceIn(5, 120)
        if (strength <= 0) return

        // 1. Hardware View Haptic (only if caller hasn't already triggered KEYBOARD_TAP on the key view)
        if (!skipViewHaptic) {
            try {
                val targetView = view ?: activeRootView
                targetView?.isHapticFeedbackEnabled = true
                targetView?.performHapticFeedback(
                    HapticFeedbackConstants.KEYBOARD_TAP,
                    HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                )
            } catch (_: Throwable) {}
        }

        // Micro anti-collision guard (14ms) so rapid two-thumb overlap never causes harsh overlapping motor buzz
        val now = System.currentTimeMillis()
        if (!ignoreToggle && now - lastHardwareVibMs < 14L) return
        lastHardwareVibMs = now

        // 2. Direct Physical Hardware Vibration: Async background offload (0ms UI impact)
        try {
            if (!asyncExecutor.isShutdown && !asyncExecutor.isTerminated) {
                asyncExecutor.execute {
                    try {
                        val vib = vibrator ?: return@execute
                        if (!vib.hasVibrator()) return@execute

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && (supportsPrimitiveClick || supportsPrimitiveLowTick)) {
                            // LRA Taptic Engine: crisp, rounded cushion feel scaled smoothly by user slider
                            val scale = (0.30f + (strength / 100f) * 0.65f).coerceIn(0.30f, 0.95f)
                            val primitive = if (strength <= 35 && supportsPrimitiveLowTick) {
                                VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                            } else if (supportsPrimitiveClick) {
                                VibrationEffect.Composition.PRIMITIVE_CLICK
                            } else {
                                VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                            }
                            val effect = VibrationEffect.startComposition()
                                .addPrimitive(primitive, scale)
                                .compose()
                            val attrs = hapticAudioAttributes
                            if (attrs != null) {
                                try {
                                    vib.vibrate(effect, attrs)
                                } catch (_: Throwable) {
                                    vib.vibrate(effect)
                                }
                            } else {
                                vib.vibrate(effect)
                            }
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            // Calibrated ERM motor pulse (>= 30ms overcomes ERM rotor inertia)
                            val durationMs = strength.toLong().coerceIn(30L, 120L)
                            val amplitude = ((strength.toFloat() / 100f) * 255).toInt().coerceIn(120, 240)
                            val effect = VibrationEffect.createOneShot(durationMs, amplitude)
                            val attrs = hapticAudioAttributes
                            if (attrs != null) {
                                try {
                                    vib.vibrate(effect, attrs)
                                } catch (_: Throwable) {
                                    vib.vibrate(effect)
                                }
                            } else {
                                vib.vibrate(effect)
                            }
                        } else {
                            @Suppress("DEPRECATION")
                            vib.vibrate(strength.toLong().coerceIn(30L, 120L))
                        }
                    } catch (_: Throwable) {}
                }
            }
        } catch (_: Throwable) {}
    }
}
