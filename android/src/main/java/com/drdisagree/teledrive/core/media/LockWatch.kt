package com.drdisagree.teledrive.core.media

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat

/**
 * Calls [onChange] each time the screen is turned off or unlocked. On the lock screen Android only
 * hides a media card that is swiped away: it does not tell the app, and does not show that card
 * again. These are the moments to post it anew.
 */
class LockWatch(private val context: Context, private val onChange: () -> Unit) {

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onChange()
    }

    fun start() {
        val events = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_USER_PRESENT) }
        ContextCompat.registerReceiver(context, receiver, events, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun stop() {
        runCatching { context.unregisterReceiver(receiver) }
    }
}
