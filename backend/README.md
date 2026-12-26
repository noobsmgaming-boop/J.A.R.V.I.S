# JARVIS AI backend

This FastAPI service connects the Android app to the official OpenAI Python SDK. The API key stays on the server and must never be placed in the Android app, APK, or Git repository.

## Run locally

```bash
cd backend
python -m venv .venv
# Activate the virtual environment, then:
pip install -r requirements.txt
export OPENAI_API_KEY='your-key'  # Windows PowerShell: $env:OPENAI_API_KEY='your-key'
uvicorn main:app --host 0.0.0.0 --port 8000
```

Health check: `GET /health`
Chat endpoint: `POST /v1/chat`

Example request:

```json
{
  "language": "auto",
  "messages": [{"role": "user", "content": "नमस्ते JARVIS"}]
}
```

Example response: `{"reply":"नमस्ते! बताइए, मैं आपकी क्या मदद कर सकता हूँ?"}`

Before connecting a public Android build, deploy this service behind HTTPS and configure the app's `JARVIS_API_BASE_URL` Gradle property to the base URL (without a trailing slash). Set `OPENAI_API_KEY` only in the hosting provider's secret/environment settings. OpenAI API usage is billed separately from ChatGPT subscriptions. Add authentication and rate limiting before exposing this endpoint to the public internet.
