package com.sourendu.arthly.viewmodel

import android.util.Log
import com.sourendu.arthly.model.domain.usecase.Outcome
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import javax.inject.Inject
import javax.inject.Singleton

/** A one-off message for the snackbar. */
sealed interface UiEvent {
    val text: String

    data class Message(override val text: String) : UiEvent

    /** Offers Undo, carrying exactly what to restore. */
    data class TransactionsDeleted(override val text: String, val ids: Set<String>) : UiEvent
}

/**
 * One queue for every screen's messages, collected once by the host. Each is shown once, in order,
 * even if the screen that sent it is gone by then.
 */
@Singleton
class UiEventBus @Inject constructor() {
    private val channel = Channel<UiEvent>(Channel.BUFFERED)
    val events: Flow<UiEvent> = channel.receiveAsFlow()

    suspend fun send(event: UiEvent) = channel.send(event)

    suspend fun message(text: String) = send(UiEvent.Message(text))

    /** Shows why a write was refused, or [successMessage] if it went through. */
    suspend fun report(outcome: Outcome<*>, successMessage: String? = null) {
        when (outcome) {
            is Outcome.Success -> successMessage?.let { message(it) }
            is Outcome.Rejected -> message(outcome.reason)
            is Outcome.Failed -> {
                Log.e("Arthly", "Write failed", outcome.cause)
                message(FAILURE_MESSAGE)
            }
        }
    }

    companion object {
        const val FAILURE_MESSAGE = "Something went wrong. Nothing was saved."
    }
}
