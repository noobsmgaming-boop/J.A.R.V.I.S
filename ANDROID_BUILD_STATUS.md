# JARVIS Android build status

This branch contains the first native Kotlin/Jetpack Compose Android application foundation.

## Included in this initial implementation
- Premium dark blue/cyan JARVIS dashboard.
- Hindi-first Android speech recognition using the device speech-recognition service.
- Text-to-speech replies.
- Basic Android intent actions: open browser/YouTube, open alarm setup, dialer, messages, settings, and report current time.
- GitHub Actions workflow to build and upload a debug APK.

## Not yet implemented
- Always-on "Hey Jarvis" / "Jarvis" hotword detection.
- Cloud AI provider integration and secure API-key configuration.
- Persistent conversational memory.
- Background microphone foreground service and lock-screen controls.
- Full device automation (Android intentionally restricts some actions and requires explicit user permissions/confirmation).

These features must not be described as working until implemented and tested. The GitHub Actions build is the next verification step.
