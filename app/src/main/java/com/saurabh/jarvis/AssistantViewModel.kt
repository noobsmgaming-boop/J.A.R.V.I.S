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
        ConversationMessage(0, MessageSpeaker.ASSISTANT, "JARVIS • Systems online. Namaste!"),
        ConversationMessage(1, MessageSpeaker.ASSISTANT, "Aap mujhse Hindi ya English mein baat kar sakte hain. Try: hello, who are you, time, open YouTube, or help."),
    ),
    val isListening: Boolean = false,
    val error: String? = null,
)

/**
 * On-device assistant brain for common conversation and supported Android actions.
 * It deliberately does not pretend to be a cloud/LLM assistant when no AI provider is configured.
 */
class JarvisCommandRouter(
    private val currentTime: () -> Date = { Date() },
) {
    fun route(raw: String): CommandResponse {
        // Keep Unicode letters intact so Hindi commands match consistently.
        val normalized = raw.trim().lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ").trim()

        return when {
            normalized.isEmpty() ->
                CommandResponse("Kuch boliye, main sun raha hoon.")

            containsAny(normalized, "hello", "helo", "helllo", "hallo", "hlo", "hii", "hiii", "hai", "hey", "hi", "hi jarvis", "hey jarvis", "hello jarvis", "namaste", "नमस्ते", "नमस्कार", "हेलो", "हलो") ->
                CommandResponse("Hello! Main JARVIS hoon. Bataiye, main aapki kya madad kar sakta hoon?")

            containsAny(normalized, "how are you", "kaise ho", "कैसे हो", "कैसा है") ->
                CommandResponse("Main bilkul ready hoon! Aap bataiye, aaj kya karna hai?")

            containsAny(normalized, "who are you", "what are you", "tum kaun ho", "aap kaun ho", "तुम कौन हो", "आप कौन हो") ->
                CommandResponse("Main JARVIS, aapka personal Android assistant hoon. Main supported phone actions aur basic Hindi-English conversation mein madad kar sakta hoon.")

            containsAny(normalized, "what can you do", "help", "commands", "kya kar sakte", "madad", "मदद", "क्या कर सकते") ->
                CommandResponse("Aap mujhse time aur date pooch sakte hain, YouTube ya browser kholne, alarm set karne, dialer, messages aur settings kholne ko keh sakte hain. Aap Hindi ya English bol sakte hain.")

            containsAny(normalized, "thank you", "thanks", "shukriya", "धन्यवाद", "शुक्रिया") ->
                CommandResponse("You're welcome! Jab bhi zaroorat ho, main yahin hoon.")

            containsAny(normalized, "youtube", "यूट्यूब") ->
                CommandResponse("YouTube khol raha hoon.", DeviceAction.OPEN_YOUTUBE)

            containsAny(normalized, "chrome", "browser", "internet", "इंटरनेट", "ब्राउज़र") ->
                CommandResponse("Aapka browser khol raha hoon.", DeviceAction.OPEN_BROWSER)

            containsAny(normalized, "alarm", "अलार्म", "जगाने") ->
                CommandResponse("Alarm setup khol raha hoon. Wahan time confirm kar dijiye.", DeviceAction.SET_ALARM)

            containsAny(normalized, "call", "phone", "कॉल", "फोन") ->
                CommandResponse("Dialer khol raha hoon. Call karne se pehle number confirm kar lijiye.", DeviceAction.OPEN_DIALER)

            containsAny(normalized, "message", "sms", "मैसेज", "संदेश") ->
                CommandResponse("Messages app khol raha hoon.", DeviceAction.OPEN_MESSAGES)

            containsAny(normalized, "settings", "सेटिंग", "सेटिंग्स") ->
                CommandResponse("Phone settings khol raha hoon.", DeviceAction.OPEN_SETTINGS)

            containsAny(normalized, "time", "समय", "kitne baje", "बजे हैं") ->
                CommandResponse(
                    "Abhi " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(currentTime()) + " baj rahe hain.",
                )

            containsAny(normalized, "date", "today", "aaj ki date", "tarikh", "तारीख", "आज कौन सा दिन", "आज की तारीख") ->
                CommandResponse(
                    "Aaj " + SimpleDateFormat("EEEE, d MMMM yyyy", Locale("hi", "IN")).format(currentTime()) + " hai.",
                )

            else ->
                CommandResponse("Maine suna: $raw. Is kaam ke liye meri built-in capability abhi available nahi hai. 'Help' bolkar supported commands dekh sakte hain.")
        }
    }

    private fun containsAny(text: String, vararg phrases: String): Boolean =
        phrases.any { text.contains(it.lowercase(Locale.ROOT)) }
}

class JarvisViewModel(
    private val commandRouter: JarvisCommandRouter = JarvisCommandRouter(),
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(AssistantUiState())
    val uiState = mutableUiState.asStateFlow()

    private var nextMessageId = 2L

    fun restoreMessages(restored: List<ConversationMessage>) {
        if (restored.isEmpty()) return
        val safeMessages = restored.takeLast(100)
        mutableUiState.update { it.copy(messages = safeMessages) }
        nextMessageId = (safeMessages.maxOfOrNull { it.id } ?: 1L) + 1L
    }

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

    fun appendAiReply(reply: String) {
        val message = newMessage(MessageSpeaker.ASSISTANT, reply)
        mutableUiState.update { it.copy(messages = it.messages + message, error = null) }
    }

    fun onAiRequestFailed(message: String) {
        val assistantMessage = newMessage(MessageSpeaker.ASSISTANT, message)
        mutableUiState.update { it.copy(messages = it.messages + assistantMessage, error = message) }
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
