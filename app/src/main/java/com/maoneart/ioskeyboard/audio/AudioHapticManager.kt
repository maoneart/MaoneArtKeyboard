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

    init {
        initSoundPool()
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

    fun playClickSound(view: View? = null, effectType: Int = AudioManager.FX_KEYPRESS_STANDARD) {
        if (!prefs.isSoundEnabled) return
        playSoundWithProfile(prefs.soundProfile, view, effectType)
    }

    fun previewSoundProfile(profile: String, view: View? = null) {
        playSoundWithProfile(profile, view, AudioManager.FX_KEYPRESS_STANDARD, ignoreMuteToggle = true)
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
            // Respect ringer mode: if silent or vibrate, do not play click sound
            val ringerMode = am.ringerMode
            if (ringerMode == AudioManager.RINGER_MODE_SILENT || ringerMode == AudioManager.RINGER_MODE_VIBRATE) {
                return
            }

            // Sync 100% dynamically with Android System Volume (STREAM_SYSTEM)
            val sysVol = am.getStreamVolume(AudioManager.STREAM_SYSTEM)
            val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_SYSTEM)
            if (sysVol <= 0) return // muted in system

            val systemRatio = if (maxVol > 0) (sysVol.toFloat() / maxVol.toFloat()) else 1.0f
            val finalVolume = (systemRatio * prefs.soundVolume.coerceIn(0.1f, 1.0f)).coerceIn(0.01f, 1.0f)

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
                sp.play(soundId, finalVolume, finalVolume, 1, 0, 1.0f)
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
     * Direct Tactile Haptic Engine:
     * Combines WindowManager view haptic and physical hardware vibrator (calibrated durationMs)
     * so that every single character keystroke produces a definite, crisp physical vibration
     * overcoming ERM and LRA motor inertia across all Android ROMs without blocking the UI thread.
     */
    fun triggerHapticFeedback(view: View? = null) {
        if (!prefs.isHapticEnabled) return

        val durationMs = prefs.hapticStrength.toLong().coerceIn(20L, 120L)
        if (durationMs <= 0L) return

        // 1. Hardware View Haptic (WindowManager instant tap, 0ms kernel latency on UI thread)
        try {
            val targetView = view ?: activeRootView
            targetView?.isHapticFeedbackEnabled = true
            targetView?.performHapticFeedback(
                HapticFeedbackConstants.KEYBOARD_TAP,
                HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
            )
        } catch (_: Throwable) {}

        // 2. Direct Physical Hardware Vibration: Async background offload to prevent IPC frame drops
        try {
            if (!asyncExecutor.isShutdown && !asyncExecutor.isTerminated) {
                asyncExecutor.execute {
                    try {
                        val vib = vibrator ?: return@execute
                        if (!vib.hasVibrator()) return@execute

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            val audioAttributes = AudioAttributes.Builder()
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                                .build()

                            val amplitude = ((durationMs.toFloat() / 100f) * 255).toInt().coerceIn(120, 255)
                            val effect = VibrationEffect.createOneShot(durationMs, amplitude)

                            try {
                                vib.vibrate(effect, audioAttributes)
                            } catch (_: Throwable) {
                                vib.vibrate(effect)
                            }
                        } else {
                            @Suppress("DEPRECATION")
                            vib.vibrate(durationMs)
                        }
                    } catch (_: Throwable) {}
                }
            }
        } catch (_: Throwable) {}
    }
}
