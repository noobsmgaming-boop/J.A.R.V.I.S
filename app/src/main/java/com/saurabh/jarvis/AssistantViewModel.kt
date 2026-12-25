package com.saurabh.jarvis

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class MessageSpeaker {
    USER,
    ASSISTANT,
}

data class ConversationMessage(
    val id: Long,
    val speaker: MessageSpeaker,
    val text: String,
)

enum class DeviceAction {
    OPEN_YOUTUBE,
    OPEN_BROWSER,
    SET_ALARM,
    OPEN_DIALER,
    OPEN_MESSAGES,
    OPEN_SETTINGS,
}

data class CommandResponse(
    val message: String,
    val action: DeviceAction? = null,
)

data class AssistantUiState(
    val input: String = "",
    val messages: List<ConversationMessage> = listOf(
        ConversationMessage(0, MessageSpeaker.ASSISTANT, "JARVIS  •  Systems online"),
        ConversationMessage(1, MessageSpeaker.ASSISTANT, "Try: open YouTube, set alarm, or what time is it?"),
    ),
    val isListening: Boolean = false,
    val error: String? = null,
)

class JarvisCommandRouter(
    private val currentTime: () -> Date = { Date() },
) {
    fun route(raw: String): CommandResponse {
        val query = raw.lowercase(Locale.ROOT)
        return when {
            query.contains("youtube") ->
                CommandResponse("Opening YouTube.", DeviceAction.OPEN_YOUTUBE)
            query.contains("chrome") || query.contains("browser") || query.contains("इंटरनेट") ->
                CommandResponse("Opening your browser.", DeviceAction.OPEN_BROWSER)
            query.contains("alarm") || query.contains("अलार्म") ->
                CommandResponse("Opening alarm setup. Please choose the time.", DeviceAction.SET_ALARM)
            query.contains("call") || query.contains("phone") || query.contains("कॉल") ->
                CommandResponse("Opening the dialer. You can choose who to call.", DeviceAction.OPEN_DIALER)
            query.contains("message") || query.contains("sms") || query.contains("मैसेज") ->
                CommandResponse("Opening messages.", DeviceAction.OPEN_MESSAGES)
            query.contains("settings") || query.contains("सेटिंग") ->
                CommandResponse("Opening settings.", DeviceAction.OPEN_SETTINGS)
            query.contains("time") || query.contains("समय") ->
                CommandResponse(
                    "The time is " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(currentTime()),
                )
            else -> CommandResponse("I heard: $raw. I don't have a matching built-in command for that.")
        }
    }
}

class JarvisViewModel(
    private val commandRouter: JarvisCommandRouter = JarvisCommandRouter(),
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(AssistantUiState())
    val uiState = mutableUiState.asStateFlow()

    private var nextMessageId = 2L

    fun onInputChanged(input: String) {
        mutableUiState.update { it.copy(input = input, error = null) }
    }

    fun submitInput(): CommandResponse? {
        val input = mutableUiState.value.input.trim()
        if (input.isEmpty()) return null

        mutableUiState.update { it.copy(input = "") }
        return processInput(input)
    }

    fun onSpeechResult(result: String): CommandResponse? {
        mutableUiState.update { it.copy(isListening = false) }
        val input = result.trim()
        if (input.isEmpty()) {
            onSpeechError("I couldn't hear that. Please try again.")
            return null
        }
        return processInput(input)
    }

    fun onListeningStarted() {
        mutableUiState.update { it.copy(isListening = true, error = null) }
    }

    fun onListeningStopped() {
        mutableUiState.update { it.copy(isListening = false) }
    }

    fun onMicrophonePermissionDenied() {
        mutableUiState.update {
            it.copy(
                isListening = false,
                error = "Microphone permission is required for voice input. Allow it in app settings to use the microphone.",
            )
        }
    }

    fun onSpeechError(message: String) {
        mutableUiState.update { it.copy(isListening = false, error = message) }
    }

    fun onActionFailure(message: String) {
        val errorMessage = newMessage(MessageSpeaker.ASSISTANT, message)
        mutableUiState.update {
            it.copy(
                error = message,
                messages = it.messages + errorMessage,
            )
        }
    }

    fun clearError() {
        mutableUiState.update { it.copy(error = null) }
    }

    private fun processInput(input: String): CommandResponse {
        val response = commandRouter.route(input)
        val userMessage = newMessage(MessageSpeaker.USER, input)
        val assistantMessage = newMessage(MessageSpeaker.ASSISTANT, response.message)
        mutableUiState.update {
            it.copy(
                messages = it.messages + userMessage + assistantMessage,
                error = null,
            )
        }
        return response
    }

    private fun newMessage(speaker: MessageSpeaker, text: String) =
        ConversationMessage(nextMessageId++, speaker, text)
}
