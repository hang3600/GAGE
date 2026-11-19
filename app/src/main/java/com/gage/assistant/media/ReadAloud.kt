package com.gage.assistant.media

import com.gage.core.model.TtsCapabilities
import com.gage.core.model.TtsModel
import com.gage.core.model.TtsRequest
import com.gage.core.model.TtsResponse
import com.gage.assistant.settings.VoiceChoice
import com.gage.assistant.settings.VoiceSettings

/** Check the current master switch before resolving a provider or synthesizing speech. */
internal suspend fun readAloud(
    text: String,
    settings: VoiceSettings,
    model: (VoiceChoice, TtsCapabilities) -> TtsModel?,
    play: suspend (TtsResponse) -> Unit,
) {
    val state = settings.state.value
    if (!state.enabled) return
    val choice = state.choice ?: return
    val caps = settings.capabilities() ?: return
    val tts = model(choice, caps) ?: return
    val response = tts.synthesize(
        TtsRequest(text.take(state.maxCharsPerSpeak), choice.voice.ifBlank { null }, choice.speed, "wav"),
    )
    play(response)
}
