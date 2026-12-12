package com.example.screenlocker

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService

/**
 * Registers Screen Locker as a "digital assistant" so the side key's hold action (Samsung: Press and hold → Digital assistant)
 * can launch it. Invoking the assistant starts a lock (Side key entry point) or, while locked, unlocks (Hold the side key method).
 */
class LockAssistantService : VoiceInteractionService()

class LockAssistantSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = LockAssistantSession(this)
}

class LockAssistantSession(ctx: Context) : VoiceInteractionSession(ctx) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        ScreenLockerService.instance?.onAssist()
        hide()
    }
}

/** Fallback for launchers that list plain ASSIST activities. Same effect, no UI. */
class LockAssistActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ScreenLockerService.instance?.onAssist()
        finish()
        overridePendingTransition(0, 0)
    }
}

/** Stub: Android only offers a voice interaction service as an assistant if it names a recognition service. */
class LockRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) { listener?.error(SpeechRecognizer.ERROR_CLIENT) }
    override fun onCancel(listener: Callback?) {}
    override fun onStopListening(listener: Callback?) {}
}
