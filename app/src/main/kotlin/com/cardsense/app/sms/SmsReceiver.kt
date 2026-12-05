package com.cardsense.app.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.cardsense.app.notify.Notifier
import com.cardsense.core.model.TransactionSource
import com.cardsense.data.sms.IngestResult
import com.cardsense.data.sms.SmsIngestor
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant

/**
 * Receives incoming SMS (system broadcast only: the manifest requires BROADCAST_SMS
 * from the sender). Multi-part messages are joined, then handed to [SmsIngestor].
 * Nothing about the message is logged. Non-bank messages and OTPs are dropped by the
 * ingestor without being stored. Each recorded transaction posts a local
 * notification, then the monthly budget is checked.
 */
class SmsReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun ingestor(): SmsIngestor
        fun notifier(): Notifier
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val messages = parts.filterNotNull()
            .groupBy { it.originatingAddress.orEmpty() }
            .mapValues { (_, list) -> list.joinToString("") { it.messageBody.orEmpty() } }
        if (messages.isEmpty()) return

        val deps = EntryPointAccessors.fromApplication(context.applicationContext, Deps::class.java)
        val ingestor = deps.ingestor()
        val notifier = deps.notifier()
        val receivedAt = Instant.now()
        val pending = goAsync()
        scope.launch {
            try {
                // Broadcasts must finish within ~10 s; parsing + one DB write takes milliseconds.
                withTimeoutOrNull(8_000) {
                    var recorded = false
                    messages.forEach { (sender, body) ->
                        val result = runCatching { ingestor.ingest(sender, body, receivedAt, TransactionSource.SMS) }.getOrNull()
                        when (result) {
                            is IngestResult.Added -> {
                                recorded = true
                                runCatching { notifier.onRecorded(result.transactionId, result.needsReview) }
                            }
                            is IngestResult.Income -> runCatching { notifier.onIncome(result.transactionId, result.needsAmount) }
                            is IngestResult.Statement -> runCatching { notifier.onStatement(result.statementId) }
                            else -> Unit
                        }
                    }
                    if (recorded) runCatching { notifier.checkBudget() }
                }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
