package com.example.ui.components

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

class VoiceBriefController(context: Context) : TextToSpeech.OnInitListener {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pendingText: String? = null
    var isSpeaking by mutableStateOf(false)
        private set

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val esAr = Locale("es", "AR")
            val result = tts?.setLanguage(esAr)
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.setLanguage(Locale("es", "ES"))
            }
            tts?.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        isSpeaking = true
                    }

                    override fun onDone(utteranceId: String?) {
                        isSpeaking = false
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        isSpeaking = false
                    }
                },
            )
            ready = true
            val queued = pendingText
            pendingText = null
            if (!queued.isNullOrBlank()) {
                tts?.speak(queued, TextToSpeech.QUEUE_FLUSH, null, "pulso_brief")
            }
        }
    }

    fun speakOrStop(text: String) {
        if (isSpeaking) {
            tts?.stop()
            isSpeaking = false
            pendingText = null
            return
        }
        if (text.isBlank()) return
        val engine = tts
        if (engine == null) {
            pendingText = text
            tts = TextToSpeech(appContext, this)
            return
        }
        if (ready) {
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "pulso_brief")
        } else {
            pendingText = text
        }
    }

    fun release() {
        pendingText = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        ready = false
        isSpeaking = false
    }
}

@Composable
fun rememberVoiceBriefController(): VoiceBriefController {
    val context = LocalContext.current
    val controller = remember(context) { VoiceBriefController(context) }
    DisposableEffect(controller) {
        onDispose { controller.release() }
    }
    return controller
}
