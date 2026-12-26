package com.saurabh.jarvis

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.os.Build
import android.media.MediaPlayer
import android.provider.AlarmClock
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.util.Locale
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

private val Night = Color(0xFF070B16)
private val Panel = Color(0xFF111A2B)
private val Cyan = Color(0xFF55DDF5)
private val Blue = Color(0xFF477BFF)

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private lateinit var viewModel: JarvisViewModel
    private var tts: TextToSpeech? = null
    private var speech: SpeechRecognizer? = null
    private var voicePlayer: MediaPlayer? = null

    private val wakePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        if (permissions[Manifest.permission.RECORD_AUDIO] == true) {
            startWakeWordService()
        } else {
            viewModel.onMicrophonePermissionDenied()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel = ViewModelProvider(this)[JarvisViewModel::class.java]
        restoreChatHistory()
        lifecycleScope.launch {
            viewModel.uiState.collect { state -> persistChatHistory(state.messages) }
        }
        tts = TextToSpeech(this, this)
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            speech = SpeechRecognizer.createSpeechRecognizer(this)
        }
        setContent {
            JarvisScreen(
                viewModel = viewModel,
                onStartListening = ::startListening,
                onStopListening = ::stopListening,
                onMicrophonePermissionGranted = ::startListening,
                onCommandResponse = ::handleCommandResponse,
                onEnableWakeWord = ::enableWakeWord,
            )
        }
    }

    private fun enableWakeWord() {
        val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions += Manifest.permission.POST_NOTIFICATIONS
        }
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            startWakeWordService()
        } else {
            wakePermissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun startWakeWordService() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            viewModel.onMicrophonePermissionDenied()
            return
        }
        val intent = Intent(this, JarvisWakeWordService::class.java)
        try {
            ContextCompat.startForegroundService(this, intent)
        } catch (_: Exception) {
            viewModel.onSpeechError("Background listening could not start. Open JARVIS and try again.")
        }
    }

    private fun restoreChatHistory() {
        val saved = getSharedPreferences("jarvis_chat", MODE_PRIVATE).getString("messages", null) ?: return
        runCatching {
            val array = JSONArray(saved)
            val messages = buildList {
                for (index in 0 until array.length()) {
                    val item = array.getJSONObject(index)
                    val speaker = runCatching {
                        MessageSpeaker.valueOf(item.optString("speaker"))
                    }.getOrNull() ?: continue
                    add(
                        ConversationMessage(
                            id = item.optLong("id", index.toLong()),
                            speaker = speaker,
                            text = item.optString("text"),
                        )
                    )
                }
            }
            viewModel.restoreMessages(messages)
        }
    }

    private fun persistChatHistory(messages: List<ConversationMessage>) {
        val array = JSONArray()
        messages.takeLast(100).forEach { message ->
            array.put(JSONObject().apply {
                put("id", message.id)
                put("speaker", message.speaker.name)
                put("text", message.text)
            })
        }
        getSharedPreferences("jarvis_chat", MODE_PRIVATE)
            .edit()
            .putString("messages", array.toString())
            .apply()
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            viewModel.onSpeechError("Text-to-speech could not be initialized.")
            return
        }
        tts?.setPitch(0.86f)
        tts?.setSpeechRate(0.94f)
        val languageStatus = tts?.setLanguage(Locale("hi", "IN"))
        if (languageStatus == null || languageStatus < TextToSpeech.LANG_AVAILABLE) {
            viewModel.onSpeechError("Hindi text-to-speech is unavailable on this device.")
        }
    }

    private fun speak(text: String) {
        lifecycleScope.launch {
            val audio = runCatching { JarvisAiClient().speech(text) }.getOrNull()
            if (audio != null && audio.isNotEmpty() && playRemoteVoice(audio, text)) return@launch
            speakOnDevice(text)
        }
    }

    private fun playRemoteVoice(audio: ByteArray, fallbackText: String): Boolean {
        val file = File(cacheDir, "jarvis-voice-${System.currentTimeMillis()}.mp3")
        val player = MediaPlayer()
        return try {
            file.writeBytes(audio)
            voicePlayer?.release()
            voicePlayer = player
            player.setDataSource(file.absolutePath)
            player.setOnPreparedListener { it.start() }
            player.setOnCompletionListener {
                it.release()
                if (voicePlayer === it) voicePlayer = null
                file.delete()
            }
            player.setOnErrorListener { failedPlayer, _, _ ->
                failedPlayer.release()
                if (voicePlayer === failedPlayer) voicePlayer = null
                file.delete()
                speakOnDevice(fallbackText)
                true
            }
            player.prepareAsync()
            true
        } catch (_: Exception) {
            runCatching { player.release() }
            file.delete()
            false
        }
    }

    private fun speakOnDevice(text: String) {
        val engine = tts
        if (engine == null) {
            viewModel.onSpeechError("Text-to-speech is not ready yet.")
            return
        }
        val replyLocale = if (text.any { it.code in 0x0900..0x097F }) Locale("hi", "IN") else Locale("en", "IN")
        engine.setLanguage(replyLocale)
        engine.setPitch(0.86f)
        engine.setSpeechRate(0.94f)
        if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_reply") == TextToSpeech.ERROR) {
            viewModel.onSpeechError("The reply could not be spoken.")
        }
    }

    private fun startListening() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            viewModel.onMicrophonePermissionDenied()
            return
        }
        val recognizer = speech
        if (recognizer == null) {
            viewModel.onSpeechError("Speech recognition is unavailable on this device.")
            return
        }
        try {
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) {
                    if (!viewModel.uiState.value.isListening) return
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    handleCommandResponse(viewModel.onSpeechResult(text))
                }

                override fun onError(error: Int) {
                    if (!viewModel.uiState.value.isListening) return
                    val message = when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                            "Microphone permission is required for voice input."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Speech recognition could not connect. Check your connection and try again."
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                            "I couldn't hear that. Please try again."
                        else -> "Speech recognition failed. Please try again."
                    }
                    viewModel.onSpeechError(message)
                }

                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Hey, I'm listening")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            viewModel.clearError()
            viewModel.onListeningStarted()
            recognizer.startListening(intent)
        } catch (_: IllegalStateException) {
            viewModel.onSpeechError("Speech recognition is busy. Wait a moment and try again.")
        } catch (_: SecurityException) {
            viewModel.onMicrophonePermissionDenied()
        }
    }

    private fun stopListening() {
        speech?.cancel()
        viewModel.onListeningStopped()
    }

    private fun requestAiReply() {
        val conversation = viewModel.uiState.value.messages
        lifecycleScope.launch {
            try {
                val reply = JarvisAiClient().reply(conversation)
                viewModel.appendAiReply(reply)
                speak(reply)
            } catch (error: Exception) {
                val message = error.message ?: "JARVIS AI could not connect. Please try again."
                viewModel.onAiRequestFailed(message)
                speak("AI service abhi connect nahi hai. Backend setup check kijiye.")
            }
        }
    }

    private fun handleCommandResponse(response: CommandResponse?) {
        if (response == null) return
        if (response.message.contains("built-in capability")) {
            requestAiReply()
            return
        }
        val action = response.action
        if (action != null) {
            try {
                startActivity(intentFor(action))
            } catch (_: ActivityNotFoundException) {
                val message = "No compatible app is available to complete that action."
                viewModel.onActionFailure(message)
                speak(message)
                return
            } catch (_: SecurityException) {
                val message = "Android denied that action. Check the app permissions and try again."
                viewModel.onActionFailure(message)
                speak(message)
                return
            }
        }
        speak(response.message)
    }

    private fun intentFor(action: DeviceAction): Intent = when (action) {
        DeviceAction.OPEN_YOUTUBE ->
            Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://m.youtube.com"))
        DeviceAction.OPEN_BROWSER ->
            Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.google.com"))
        DeviceAction.SET_ALARM ->
            Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_MESSAGE, "JARVIS alarm")
        DeviceAction.OPEN_DIALER ->
            Intent(Intent.ACTION_DIAL)
        DeviceAction.OPEN_MESSAGES ->
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)
        DeviceAction.OPEN_SETTINGS ->
            Intent(Settings.ACTION_SETTINGS)
    }

    override fun onStop() {
        if (viewModel.uiState.value.isListening) stopListening()
        super.onStop()
    }

    override fun onDestroy() {
        speech?.destroy()
        voicePlayer?.release()
        voicePlayer = null
        tts?.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun JarvisScreen(
    viewModel: JarvisViewModel,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onMicrophonePermissionGranted: () -> Unit,
    onCommandResponse: (CommandResponse?) -> Unit,
    onEnableWakeWord: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0.94f, targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(1300), RepeatMode.Reverse), label = "pulseScale"
    )
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            onMicrophonePermissionGranted()
        } else {
            viewModel.onMicrophonePermissionDenied()
        }
    }
    val handleMicClick = {
        if (state.isListening) {
            onStopListening()
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            onStartListening()
        } else {
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val submitInput = {
        onCommandResponse(viewModel.submitInput())
    }

    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF101D35), Night, Color(0xFF05070D))))
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        if (landscape) {
            Row(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Column(
                    Modifier.weight(0.85f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Header(state.isListening)
                    AssistantOrb(state.isListening, pulse, 170.dp)
                    MicrophoneButton(state.isListening, handleMicClick)
                    Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onEnableWakeWord, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.RecordVoiceOver, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("ENABLE BACKGROUND WAKE WORD")
                }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1.15f).fillMaxHeight()) {
                    ConversationPanel(state.messages, Modifier.weight(1f), fillHeight = true)
                    Spacer(Modifier.height(10.dp))
                    InputRow(state.input, viewModel::onInputChanged, submitInput)
                    StatusMessage(state.error)
                }
            }
        } else {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Header(state.isListening)
                AssistantOrb(state.isListening, pulse, 145.dp)
                ConversationPanel(state.messages, Modifier.weight(1f), fillHeight = true)
                StatusMessage(state.error)
                Spacer(Modifier.height(12.dp))
                InputRow(state.input, viewModel::onInputChanged, submitInput)
                Spacer(Modifier.height(12.dp))
                MicrophoneButton(state.isListening, handleMicClick)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onEnableWakeWord, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.RecordVoiceOver, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("ENABLE BACKGROUND WAKE WORD")
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Wake word runs as an opt-in foreground service. Battery use may increase; stop it from its notification.",
                    color = Color(0xFFB7C4D8),
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
            }
        }
    }
}

@Composable
private fun Header(isListening: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("J.A.R.V.I.S", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
            Text("PERSONAL AI SYSTEM", color = Cyan, fontSize = 12.sp, letterSpacing = 2.sp)
        }
        Surface(color = Color(0x223ED9F5), shape = RoundedCornerShape(50)) {
            Text(
                if (isListening) "LISTENING" else "READY",
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                color = Cyan,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun AssistantOrb(isListening: Boolean, pulse: Float, size: androidx.compose.ui.unit.Dp) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = size, max = size + 22.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(size).scale(pulse)
                .border(1.dp, Cyan.copy(alpha = 0.18f), CircleShape).padding(18.dp)
                .border(1.dp, Blue.copy(alpha = 0.28f), CircleShape).padding(18.dp)
                .background(Brush.radialGradient(listOf(Color(0xFF174E78), Color(0xFF0C1A32), Night)), CircleShape)
                .border(2.dp, Cyan.copy(alpha = 0.55f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.GraphicEq, contentDescription = null, tint = Cyan, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(8.dp))
                Text(if (isListening) "LISTENING" else "JARVIS", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Light, letterSpacing = 3.sp)
                Text(if (isListening) "Speak now..." else "AT YOUR SERVICE", color = Cyan, fontSize = 9.sp, letterSpacing = 2.sp)
            }
        }
    }
}

@Composable
private fun ConversationPanel(
    messages: List<ConversationMessage>,
    modifier: Modifier,
    fillHeight: Boolean,
) {
    val visibleMessages = messages
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(visibleMessages.lastOrNull()?.id) {
        if (visibleMessages.isNotEmpty()) listState.animateScrollToItem(visibleMessages.lastIndex)
    }
    Column(modifier.fillMaxWidth().then(if (fillHeight) Modifier.fillMaxHeight() else Modifier)) {
        Text("CONVERSATION", color = Cyan, fontSize = 11.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        val listModifier = if (fillHeight) Modifier.fillMaxSize() else Modifier.heightIn(min = 112.dp, max = 180.dp)
        Surface(
            Modifier.fillMaxWidth().then(
                if (fillHeight) Modifier.weight(1f) else Modifier.heightIn(min = 128.dp, max = 196.dp),
            ),
            color = Panel.copy(alpha = 0.88f),
            shape = RoundedCornerShape(18.dp),
        ) {
            LazyColumn(
                listModifier.padding(14.dp),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                items(visibleMessages, key = { it.id }) { message ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = if (message.speaker == MessageSpeaker.USER) Arrangement.End else Arrangement.Start,
                    ) {
                        Surface(
                            modifier = Modifier.widthIn(max = 300.dp),
                            color = if (message.speaker == MessageSpeaker.USER) Color(0xFF244B83) else Color(0xFF1B2940),
                            shape = RoundedCornerShape(
                                topStart = 16.dp,
                                topEnd = 16.dp,
                                bottomStart = if (message.speaker == MessageSpeaker.USER) 16.dp else 4.dp,
                                bottomEnd = if (message.speaker == MessageSpeaker.USER) 4.dp else 16.dp,
                            ),
                        ) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Text(
                                    if (message.speaker == MessageSpeaker.USER) "YOU" else "JARVIS",
                                    color = if (message.speaker == MessageSpeaker.USER) Color(0xFFB8D5FF) else Cyan,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp,
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = message.text,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InputRow(
    input: String,
    onInputChanged: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = input,
            onValueChange = onInputChanged,
            modifier = Modifier.weight(1f),
            label = { Text("Message JARVIS") },
            placeholder = { Text("Enter a command") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSubmit() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Cyan,
                unfocusedBorderColor = Color(0xFF52617A),
            ),
        )
        Spacer(Modifier.width(8.dp))
        IconButton(
            onClick = onSubmit,
            enabled = input.isNotBlank(),
            modifier = Modifier.size(56.dp),
        ) {
            Icon(Icons.Default.Send, contentDescription = "Send command", tint = Cyan)
        }
    }
}

@Composable
private fun MicrophoneButton(isListening: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(containerColor = if (isListening) Color(0xFF9B3543) else Blue),
    ) {
        Icon(
            if (isListening) Icons.Default.Stop else Icons.Default.Mic,
            contentDescription = null,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            if (isListening) "STOP LISTENING" else "TALK TO JARVIS",
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp,
        )
    }
}

@Composable
private fun StatusMessage(message: String?) {
    if (message != null) {
        Text(
            message,
            Modifier.fillMaxWidth().padding(top = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            color = Color(0xFFFFB4AB),
            fontSize = 13.sp,
            lineHeight = 18.sp,
        )
    }
}
