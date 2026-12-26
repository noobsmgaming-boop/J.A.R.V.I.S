import os
from typing import Literal

from fastapi import FastAPI, HTTPException, Response
from fastapi.middleware.cors import CORSMiddleware
from openai import OpenAI
from pydantic import BaseModel, Field

app = FastAPI(title="JARVIS AI Backend", version="1.0.0")
app.add_middleware(
    CORSMiddleware,
    allow_origins=os.getenv("JARVIS_ALLOWED_ORIGINS", "").split(",") if os.getenv("JARVIS_ALLOWED_ORIGINS") else [],
    allow_credentials=False,
    allow_methods=["POST", "GET"],
    allow_headers=["Content-Type", "Authorization"],
)

class ChatMessage(BaseModel):
    role: Literal["user", "assistant"]
    content: str = Field(min_length=1, max_length=8000)

class ChatRequest(BaseModel):
    messages: list[ChatMessage] = Field(min_length=1, max_length=30)
    language: Literal["auto", "hi", "en"] = "auto"

class ChatResponse(BaseModel):
    reply: str

class SpeechRequest(BaseModel):
    text: str = Field(min_length=1, max_length=4000)

@app.get("/health")
def health():
    return {"status": "ok", "service": "jarvis-ai-backend"}

@app.post("/v1/speech")
def speech(request: SpeechRequest):
    api_key = os.getenv("OPENAI_API_KEY")
    if not api_key:
        raise HTTPException(status_code=503, detail="AI service is not configured. Add OPENAI_API_KEY to the server environment.")
    try:
        client = OpenAI(api_key=api_key)
        audio = client.audio.speech.create(
            model=os.getenv("OPENAI_TTS_MODEL", "gpt-4o-mini-tts"),
            voice=os.getenv("OPENAI_TTS_VOICE", "onyx"),
            input=request.text,
            instructions=(
                "Speak as an original cinematic AI assistant: calm, confident, warm, "
                "clear diction, measured pace, and a naturally deep masculine-sounding tone. "
                "Do not imitate any actor or existing fictional character."
            ),
        )
        return Response(content=audio.content, media_type="audio/mpeg")
    except Exception as exc:
        raise HTTPException(status_code=502, detail="The voice service could not generate audio.") from exc

@app.post("/v1/chat", response_model=ChatResponse)
def chat(request: ChatRequest):
    api_key = os.getenv("OPENAI_API_KEY")
    if not api_key:
        raise HTTPException(status_code=503, detail="AI service is not configured. Add OPENAI_API_KEY to the server environment.")
    try:
        client = OpenAI(api_key=api_key)
        response = client.responses.create(
            model=os.getenv("OPENAI_MODEL", "gpt-4.1-mini"),
            instructions=(
                "You are JARVIS, a helpful personal assistant. Reply naturally and concisely. "
                "Understand Hindi, Hinglish, and English. Reply in the language used by the user. "
                "Never claim to have performed a phone action. Ask for confirmation before consequential actions."
            ),
            input=[{"role": item.role, "content": item.content} for item in request.messages],
        )
        reply = (response.output_text or "").strip()
        if not reply:
            raise HTTPException(status_code=502, detail="The AI provider returned an empty reply.")
        return ChatResponse(reply=reply)
    except HTTPException:
        raise
    except Exception as exc:
        # Do not expose provider credentials or raw exception details to clients.
        raise HTTPException(status_code=502, detail="The AI service could not complete the request.") from exc
