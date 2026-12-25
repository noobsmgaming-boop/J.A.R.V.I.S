package com.saurabh.jarvis

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.util.Locale

private val Night = Color(0xFF070B16)
private val Panel = Color(0xFF111A2B)
private val Cyan = Color(0xFF55DDF5)
private val Blue = Color(0xFF477BFF)

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var speech: SpeechRecognizer? = null
    private var onText: ((String) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        if (SpeechRecognizer.isRecognitionAvailable(this)) speech = SpeechRecognizer.createSpeechRecognizer(this)
        setContent { JarvisScreen(::startListening, ::speak, ::runCommand) }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) tts?.language = Locale("hi", "IN")
    }

    private fun speak(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_reply")
    }

    private fun startListening(callback: (String) -> Unit) {
        onText = callback
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            callback("MIC_PERMISSION_REQUIRED")
            return
        }
        val recognizer = speech ?: run { callback("Speech recognition is unavailable on this device."); return }
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                onText?.invoke(text.ifBlank { "I couldn't hear that. Please try again." })
            }
            override fun onError(error: Int) { onText?.invoke("I couldn't hear that. Please try again.") }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Hey, I'm listening")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        recognizer.startListening(intent)
    }

    private fun runCommand(raw: String): String {
        val q = raw.lowercase(Locale.ROOT)
        return try {
            when {
                q.contains("youtube") -> { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://m.youtube.com"))); "Opening YouTube." }
                q.contains("chrome") || q.contains("browser") || q.contains("इंटरनेट") -> { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.google.com"))); "Opening your browser." }
                q.contains("alarm") || q.contains("अलार्म") -> { startActivity(Intent("android.intent.action.SET_ALARM").putExtra("android.intent.extra.MESSAGE", "JARVIS alarm")); "Opening alarm setup. Please choose the time." }
                q.contains("call") || q.contains("phone") || q.contains("कॉल") -> { startActivity(Intent(Intent.ACTION_DIAL)); "Opening the dialer. You can choose who to call." }
                q.contains("message") || q.contains("sms") || q.contains("मैसेज") -> { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)); "Opening messages." }
                q.contains("settings") || q.contains("सेटिंग") -> { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)); "Opening settings." }
                q.contains("time") || q.contains("समय") -> "The time is " + java.text.SimpleDateFormat("h:mm a", Locale.getDefault()).format(java.util.Date())
                else -> "I heard: $raw. Connect an AI provider in a future setup to enable open-ended AI answers."
            }
        } catch (_: Exception) { "I couldn't complete that action on this device." }
    }

    override fun onDestroy() {
        speech?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun JarvisScreen(listen: ((String) -> Unit) -> Unit, speak: (String) -> Unit, command: (String) -> String) {
    var listening by remember { mutableStateOf(false) }
    var transcript by remember { mutableStateOf("Hello. I'm JARVIS, your personal assistant.") }
    var input by remember { mutableStateOf("") }
    var permissionNeeded by remember { mutableStateOf(false) }
    val history = remember { mutableStateListOf("JARVIS  •  Systems online", "Try: open YouTube, set alarm, or what time is it?") }
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0.94f, targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(1300), RepeatMode.Reverse), label = "pulseScale"
    )
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionNeeded = !granted
        if (granted) listen { result -> listening = false; transcript = result; history.add("YOU  •  $result"); val answer = command(result); history.add("JARVIS  •  $answer"); speak(answer) }
    }

    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF101D35), Night, Color(0xFF05070D))))
            .statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("J.A.R.V.I.S", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                Text("PERSONAL AI SYSTEM", color = Cyan, fontSize = 10.sp, letterSpacing = 2.sp)
            }
            Surface(color = Color(0x223ED9F5), shape = RoundedCornerShape(50)) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).background(Cyan, CircleShape))
                    Spacer(Modifier.width(7.dp))
                    Text("SYSTEM READY", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(Modifier.height(22.dp))
        Box(Modifier.fillMaxWidth().weight(0.9f), contentAlignment = Alignment.Center) {
            Box(Modifier.size(250.dp).scale(pulse).border(1.dp, Cyan.copy(alpha = 0.18f), CircleShape).padding(18.dp)
                .border(1.dp, Blue.copy(alpha = 0.28f), CircleShape).padding(18.dp)
                .background(Brush.radialGradient(listOf(Color(0xFF174E78), Color(0xFF0C1A32), Night)), CircleShape)
                .border(2.dp, Cyan.copy(alpha = 0.55f), CircleShape), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.GraphicEq, null, tint = Cyan, modifier = Modifier.size(54.dp))
                    Spacer(Modifier.height(8.dp))
                    Text(if (listening) "LISTENING" else "JARVIS", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Light, letterSpacing = 4.sp)
                    Text(if (listening) "Speak now..." else "AT YOUR SERVICE", color = Cyan, fontSize = 9.sp, letterSpacing = 2.sp)
                }
            }
        }

        Text("CONVERSATION", color = Cyan, fontSize = 11.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Surface(Modifier.fillMaxWidth().height(150.dp), color = Panel.copy(alpha = 0.88f), shape = RoundedCornerShape(18.dp)) {
            LazyColumn(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                items(history.takeLast(8)) { line -> Text(line, color = if (line.startsWith("YOU")) Color(0xFFB8C7E2) else Color.White, fontSize = 13.sp) }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f),
                placeholder = { Text("Ask JARVIS anything...", color = Color.Gray) }, singleLine = true,
                shape = RoundedCornerShape(16.dp), colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                    focusedBorderColor = Cyan, unfocusedBorderColor = Color(0xFF34445F)
                ))
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = {
                if (input.isNotBlank()) { history.add("YOU  •  $input"); val a = command(input); history.add("JARVIS  •  $a"); speak(a); input = "" }
            }) { Icon(Icons.Default.Send, "Send", tint = Cyan) }
        }
        Spacer(Modifier.height(12.dp))
        Button(onClick = {
            if (permissionNeeded || true) permission.launch(Manifest.permission.RECORD_AUDIO)
            listening = true
        }, modifier = Modifier.fillMaxWidth().height(58.dp), shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Blue)) {
            Icon(Icons.Default.Mic, null)
            Spacer(Modifier.width(10.dp))
            Text(if (listening) "LISTENING..." else "TALK TO JARVIS", fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        }
        Spacer(Modifier.height(10.dp))
        Text("Voice actions use Android's supported intents. Always-on wake word and cloud AI setup are not enabled yet.", color = Color(0xFF7F91AD), fontSize = 10.sp)
        Spacer(Modifier.height(12.dp))
    }
}
