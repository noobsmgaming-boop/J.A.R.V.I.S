package com.saurabh.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.media.MediaPlayer
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Opt-in background voice assistant.
 *
 * Android's general-purpose SpeechRecognizer is not a dedicated low-power wake-word engine.
 * This service keeps a foreground recognition session active and restarts it between utterances.
 */
class JarvisWakeWordService : Service(), TextToSpeech.OnInitListener {
    private val handler = Handler(Looper.getMainLooper())
    private val network = Executors.newSingleThreadExecutor()
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var waitingForCommand = false
    private var listening = false
    private var stopped = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var voicePlayer: MediaPlayer? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        tts = TextToSpeech(this, this)
        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Jarvis::WakeWord").apply {
            setReferenceCounted(false)
            acquire()
        }
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { speech ->
                speech.setRecognitionListener(listener)
            }
        } else {
            speak("Is phone par speech recognition available nahi hai.")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, buildNotification())
        if (recognizer == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        scheduleListening(250)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            tts?.setLanguage(Locale("hi", "IN"))
            tts?.setPitch(0.86f)
            tts?.setSpeechRate(0.94f)
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: android.os.Bundle?) { listening = true }
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() { listening = false }
        override fun onPartialResults(partialResults: android.os.Bundle?) = Unit
        override fun onEvent(eventType: Int, params: android.os.Bundle?) = Unit

        override fun onResults(results: android.os.Bundle?) {
            listening = false
            val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull().orEmpty().trim()
            handleRecognizedSpeech(heard)
        }

        override fun onError(error: Int) {
            listening = false
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                speak("Microphone permission band hai. JARVIS ko microphone permission dijiye.")
                stopSelf()
            } else {
                scheduleListening(900)
            }
        }
    }

    private fun handleRecognizedSpeech(heard: String) {
        if (heard.isBlank()) {
            scheduleListening(500)
            return
        }
        if (waitingForCommand) {
            waitingForCommand = false
            askBackend(heard)
            return
        }

        val wakePattern = Regex("(?i)\\b(?:hey\\s+)?jarvis\\b|जार्विस|जारविस")
        if (wakePattern.containsMatchIn(heard)) {
            val command = wakePattern.replace(heard, "").trim(' ', ',', '.', '!', '?')
            if (command.isNotBlank()) {
                askBackend(command)
            } else {
                waitingForCommand = true
                speak("Yes sir, boliye.") { scheduleListening(250) }
            }
        } else {
            scheduleListening(350)
        }
    }

    private fun scheduleListening(delayMs: Long) {
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ startRecognition() }, delayMs)
    }

    private fun startRecognition() {
        if (listening || stopped) return
        val speech = recognizer ?: return
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            }
            speech.startListening(intent)
        } catch (_: Exception) {
            scheduleListening(1500)
        }
    }

    private fun askBackend(userText: String) {
        speak("Ek pal sir.") {
            network.execute {
                val answer = runCatching { requestAiReply(userText) }
                    .getOrElse { "Sir, AI server se abhi connect nahi ho pa raha. Internet aur backend check kijiye." }
                handler.post {
                    speak(answer) { scheduleListening(500) }
                }
            }
        }
    }

    private fun requestAiReply(userText: String): String {
        val baseUrl = BuildConfig.JARVIS_API_BASE_URL.trim().trimEnd('/')
        check(baseUrl.startsWith("https://")) { "Backend URL is not configured" }
        val payload = JSONObject().apply {
            put("language", "auto")
            put("messages", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", userText)
            }))
        }
        val connection = (URL("$baseUrl/v1/chat").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 45000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            check(status in 200..299) { "AI server returned HTTP $status" }
            return JSONObject(body).optString("reply").ifBlank { "Sir, mujhe jawab nahi mila." }
        } finally {
            connection.disconnect()
        }
    }

    private fun speak(text: String, after: (() -> Unit)? = null) {
        network.execute {
            val audio = runCatching { requestAiSpeech(text) }.getOrNull()
            handler.post {
                if (audio != null && audio.isNotEmpty() && playRemoteVoice(audio, text, after)) return@post
                speakOnDevice(text, after)
            }
        }
    }

    private fun requestAiSpeech(text: String): ByteArray {
        val baseUrl = BuildConfig.JARVIS_API_BASE_URL.trim().trimEnd('/')
        check(baseUrl.startsWith("https://")) { "Backend URL is not configured" }
        val connection = (URL("$baseUrl/v1/speech").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 60000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            connection.outputStream.use {
                it.write(JSONObject().put("text", text).toString().toByteArray(Charsets.UTF_8))
            }
            check(connection.responseCode in 200..299) { "Voice service unavailable" }
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    private fun playRemoteVoice(audio: ByteArray, fallbackText: String, after: (() -> Unit)?): Boolean {
        val file = File(cacheDir, "jarvis-background-${System.currentTimeMillis()}.mp3")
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
                after?.let { callback -> handler.post { callback.invoke() } }
            }
            player.setOnErrorListener { failedPlayer, _, _ ->
                failedPlayer.release()
                if (voicePlayer === failedPlayer) voicePlayer = null
                file.delete()
                speakOnDevice(fallbackText, after)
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

    private fun speakOnDevice(text: String, after: (() -> Unit)? = null) {
        val engine = tts
        if (!ttsReady || engine == null) {
            after?.invoke()
            return
        }
        val spokenText = text.ifBlank { "Sir, voice service abhi available nahi hai." }
        val isHindi = spokenText.any { it.code in 0x0900..0x097F }
        engine.setLanguage(if (isHindi) Locale("hi", "IN") else Locale("en", "IN"))
        engine.setPitch(0.86f)
        engine.setSpeechRate(0.94f)
        if (after != null) {
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) { handler.post { after.invoke() } }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { handler.post { after.invoke() } }
            })
        }
        engine.speak(spokenText, TextToSpeech.QUEUE_FLUSH, null, "jarvis_reply_" + System.currentTimeMillis())
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "JARVIS background listening", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Visible while JARVIS is listening for its wake word."
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, JarvisWakeWordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openIntent = PendingIntent.getActivity(
            this, 2, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("JARVIS is active")
            .setContentText("Listening for “Jarvis” / “Hey Jarvis” • Tap Stop to disable")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(android.R.drawable.ic_media_pause, "Stop listening", stopIntent)
            .build()
    }

    override fun onDestroy() {
        stopped = true
        handler.removeCallbacksAndMessages(null)
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
        voicePlayer?.release()
        voicePlayer = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        network.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.saurabh.jarvis.action.STOP_WAKE_WORD"
        private const val CHANNEL_ID = "jarvis_wake_word"
        private const val NOTIFICATION_ID = 7101
    }
}
