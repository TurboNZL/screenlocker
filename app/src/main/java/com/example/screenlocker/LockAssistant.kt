package com.example.screenlocker

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService

/**
 * Registers Screen Locker as a "digital assistant" so the side key's hold action (Samsung: Wake Bixby)
 * can launch it. Invoking the assistant just starts a lock, from the shortcut entry point.
 */
class LockAssistantService : VoiceInteractionService()

class LockAssistantSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = LockAssistantSession(this)
}

class LockAssistantSession(ctx: Context) : VoiceInteractionSession(ctx) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        ScreenLockerService.instance?.lockFrom(LockEntry.SHORTCUT)
        hide()
    }
}

/** Fallback for launchers that list plain ASSIST activities. Same effect, no UI. */
class LockAssistActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ScreenLockerService.instance?.lockFrom(LockEntry.SHORTCUT)
        finish()
        overridePendingTransition(0, 0)
    }
}
