package com.moments.app

import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** A wake-up from the server while Moments is closed. It carries no content; the phone fetches that itself. */
class Push : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        // The visible copy is drawn by the phone; while Moments is open the silent one does the work.
        if (message.notification != null) return
        Notes.channels(applicationContext)
        runBlocking(Dispatchers.Main) {
            Shared.store(applicationContext)
            if (!Cloud.on) return@runBlocking
            withTimeoutOrNull(15_000) {
                when (message.data["t"]) {
                    "update" -> runCatching { Updates.check(applicationContext) }
                    "test" -> Notes.show(applicationContext, "Notifications are working on this phone", "activity")
                    "call" -> runCatching { Calls.check() }
                    "feed" -> runCatching { Cloud.refresh() }
                    "near" -> runCatching { Near.look(applicationContext) }
                    "seen" -> runCatching { Cloud.readReceipts() }
                    else -> {
                        // The sender hears "delivered" first; opening the message comes after.
                        runCatching { Cloud.got() }
                        runCatching { Cloud.pushed = true; Cloud.sync() }
                    }
                }
            }
        }
    }

    override fun onNewToken(token: String) {
        runBlocking(Dispatchers.Main) {
            Shared.store(applicationContext)
            runCatching { Cloud.pushToken(token) }
        }
    }

    companion object {
        /** Tells the server where to reach this phone. */
        fun register() {
            runCatching { FirebaseMessaging.getInstance().token.addOnSuccessListener { Cloud.savePush(it) } }
        }
    }
}
