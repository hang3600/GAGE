package com.gage.assistant.voice.model.adapters

import android.content.Context
import com.gage.core.model.TtsCapabilities
import com.gage.core.model.TtsModel
import com.gage.assistant.i18n.AppLanguage
import com.gage.assistant.voice.AndroidSystemTtsEngine
import com.gage.assistant.voice.SystemTtsEngine
import com.gage.assistant.voice.SystemTtsModel
import com.gage.assistant.voice.model.ResolvedVoiceModel
import com.gage.assistant.voice.model.TtsProtocol
import com.gage.assistant.voice.model.VoiceCapability
import com.gage.assistant.voice.model.VoiceModelError
import java.io.File

/** 内置 Android 系统 TTS:一次合成一个完整 WAV,非流式,能力声明不交给云端或第二套播放路径。 */
class AndroidSystemTtsAdapter(
    private val engineFactory: (Context) -> SystemTtsEngine = { AndroidSystemTtsEngine(it) },
) : TtsAdapter {
    override val protocol = TtsProtocol.AndroidSystem

    override fun create(context: Context, model: ResolvedVoiceModel, capabilities: TtsCapabilities): TtsModel {
        val binding = model.model.tts ?: throw VoiceModelError.Unsupported(VoiceCapability.TTS)
        if (binding.protocol != protocol) throw VoiceModelError.Unsupported(VoiceCapability.TTS, binding.protocol.name)
        val app = context.applicationContext
        return SystemTtsModel(
            context = app,
            engineFactory = engineFactory,
            resolvedLanguage = { AppLanguage.resolved(app) },
            outputDir = { File(app.cacheDir, "voice") },
            maxChars = capabilities.maxChars,
        )
    }
}
