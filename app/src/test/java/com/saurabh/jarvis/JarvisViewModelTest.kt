package com.saurabh.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class JarvisViewModelTest {
    @Test
    fun routerPreservesSupportedDeviceCommands() {
        val router = JarvisCommandRouter()

        assertEquals(DeviceAction.OPEN_YOUTUBE, router.route("open YouTube").action)
        assertEquals(DeviceAction.OPEN_BROWSER, router.route("open browser").action)
        assertEquals(DeviceAction.SET_ALARM, router.route("set alarm").action)
        assertEquals(DeviceAction.OPEN_DIALER, router.route("call someone").action)
        assertEquals(DeviceAction.OPEN_MESSAGES, router.route("open messages").action)
        assertEquals(DeviceAction.OPEN_SETTINGS, router.route("open settings").action)
        assertNull(router.route("what time is it").action)
    }

    @Test
    fun routerRecognizesExistingHindiCommands() {
        val router = JarvisCommandRouter()

        assertEquals(DeviceAction.OPEN_BROWSER, router.route("इंटरनेट खोलो").action)
        assertEquals(DeviceAction.SET_ALARM, router.route("अलार्म लगाओ").action)
        assertEquals(DeviceAction.OPEN_DIALER, router.route("कॉल करो").action)
        assertEquals(DeviceAction.OPEN_MESSAGES, router.route("मैसेज खोलो").action)
        assertEquals(DeviceAction.OPEN_SETTINGS, router.route("सेटिंग खोलो").action)
    }

    @Test
    fun unknownInputIsReportedWithoutPretendingToUseAi() {
        val response = JarvisCommandRouter().route("tell me a story")

        assertNull(response.action)
        assertEquals(
            "I heard: tell me a story. I don't have a matching built-in command for that.",
            response.message,
        )
    }

    @Test
    fun submitInputAddsBothMessagesAndClearsInput() {
        val viewModel = JarvisViewModel()
        viewModel.onInputChanged("open YouTube")

        val response = viewModel.submitInput()

        assertEquals(DeviceAction.OPEN_YOUTUBE, response?.action)
        assertEquals("", viewModel.uiState.value.input)
        assertEquals("open YouTube", viewModel.uiState.value.messages.last { it.speaker == MessageSpeaker.USER }.text)
        assertEquals("Opening YouTube.", viewModel.uiState.value.messages.last().text)
    }

    @Test
    fun emptyInputDoesNothing() {
        val viewModel = JarvisViewModel()
        val originalMessages = viewModel.uiState.value.messages

        assertNull(viewModel.submitInput())
        assertEquals(originalMessages, viewModel.uiState.value.messages)
    }

    @Test
    fun deniedMicrophonePermissionLeavesListeningStoppedAndExplainsHowToRecover() {
        val viewModel = JarvisViewModel()
        viewModel.onListeningStarted()

        viewModel.onMicrophonePermissionDenied()

        assertFalse(viewModel.uiState.value.isListening)
        assertTrue(viewModel.uiState.value.error.orEmpty().contains("Microphone permission"))
    }

    @Test
    fun speechErrorStopsListeningAndSurfacesTheFailure() {
        val viewModel = JarvisViewModel()
        viewModel.onListeningStarted()

        viewModel.onSpeechError("Speech recognition failed.")

        assertFalse(viewModel.uiState.value.isListening)
        assertEquals("Speech recognition failed.", viewModel.uiState.value.error)
    }

    @Test
    fun speechResultUsesTheSameRouterAndStopsListening() {
        val viewModel = JarvisViewModel(JarvisCommandRouter { Date(0) })
        viewModel.onListeningStarted()

        val response = viewModel.onSpeechResult("what time is it")

        assertNull(response?.action)
        assertTrue(response?.message?.startsWith("The time is ") == true)
        assertFalse(viewModel.uiState.value.isListening)
        assertEquals(MessageSpeaker.USER, viewModel.uiState.value.messages[2].speaker)
    }

    @Test
    fun actionFailureIsAddedToConversationAndVisibleAsAnError() {
        val viewModel = JarvisViewModel()

        viewModel.onActionFailure("No compatible app is available.")

        assertEquals("No compatible app is available.", viewModel.uiState.value.error)
        assertEquals("No compatible app is available.", viewModel.uiState.value.messages.last().text)
    }
}
