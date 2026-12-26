# Deploy the JARVIS AI backend

This repository includes a Render Blueprint at the repository root (`render.yaml`).

1. Sign in to Render and choose **New → Blueprint**.
2. Connect `noobsmgaming-boop/J.A.R.V.I.S` and select branch `android-app`.
3. Review the `jarvis-ai-backend` web service and deploy it.
4. In the Render service environment settings, add `OPENAI_API_KEY` using your own OpenAI API key. Keep this key on the server; never put it in the Android app or commit it to Git.
5. After deployment, open `https://YOUR-SERVICE.onrender.com/health`. It should return JSON with `"status":"ok"`.
6. In GitHub, open **Settings → Secrets and variables → Actions → Variables**, create a repository variable named `JARVIS_API_BASE_URL`, and set its value to the service's HTTPS origin (for example, `https://jarvis-ai-backend.onrender.com`, with no trailing slash).
7. Run the **JARVIS Android APK** workflow on `android-app`. The build injects this public backend URL into the app's BuildConfig. Download and install the newly built APK.

The Android app sends chat requests to `/v1/chat`. The backend reads `OPENAI_API_KEY` from its server environment and uses `OPENAI_MODEL` (default: `gpt-4.1-mini`). A successful Android build alone does not mean the hosted AI service is configured; verify the health endpoint and then test a normal conversational prompt in the installed APK.
