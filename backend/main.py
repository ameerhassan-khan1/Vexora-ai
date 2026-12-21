"""FastAPI backend for the Vexora personal AI assistant."""
from __future__ import annotations

import logging
import os
from typing import Any

import httpx
from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field
from supabase import Client, create_client

logging.basicConfig(level=os.getenv("LOG_LEVEL", "INFO"))
logger = logging.getLogger("vexora")

ASSISTANT_NAME = "Vexora"
GEMINI_API_BASE = "https://generativelanguage.googleapis.com/v1beta/models"

app = FastAPI(
    title="Vexora Backend",
    description="API for the Vexora personal AI assistant.",
    version="1.0.0",
)

allowed_origins = [
    origin.strip()
    for origin in os.getenv("CORS_ORIGINS", "*").split(",")
    if origin.strip()
]
app.add_middleware(
    CORSMiddleware,
    allow_origins=allowed_origins,
    allow_credentials=False,
    allow_methods=["GET", "POST", "OPTIONS"],
    allow_headers=["*"],
)


class MemoryInput(BaseModel):
    """A key/value memory to persist for the assistant."""
    key: str = Field(min_length=1, max_length=200)
    value: str = Field(min_length=1)


class ChatInput(BaseModel):
    """A message sent to a Vexora conversation session."""
    session_id: str = Field(default="default", min_length=1, max_length=200)
    message: str = Field(min_length=1)


def get_supabase_client() -> Client | None:
    """Return a Supabase client when server-side credentials are configured."""
    url = os.getenv("SUPABASE_URL")
    service_role_key = os.getenv("SUPABASS_SECRET_KEY") or os.getenv("SUPABASE_SERVICE_ROLE_KEY")
    if not url or not service_role_key:
        return None
    try:
        return create_client(url, service_role_key)
    except Exception as exc:
        logger.exception("Could not initialize Supabase client")
        raise HTTPException(status_code=503, detail="Supabase configuration is invalid.") from exc


def load_context(client: Client | None, session_id: str) -> tuple[list[dict[str, str]], list[dict[str, str]]]:
    """Load recent chat history and saved memories, or empty context without Supabase."""
    if client is None:
        return [], []
    try:
        history_result = (
            client.table("messages").select("role, content")
            .eq("session_id", session_id)
            .order("created_at", desc=True).limit(8).execute()
        )
        history = [
            {"role": row["role"], "content": row["content"]}
            for row in reversed(history_result.data or [])
        ]
        memory_result = (
            client.table("memories").select("key, value")
            .order("updated_at", desc=True).limit(20).execute()
        )
        memories = [
            {"key": row["key"], "value": row["value"]}
            for row in (memory_result.data or [])
        ]
        return history, memories
    except Exception as exc:
        logger.exception("Failed to load conversation context")
        raise HTTPException(
            status_code=503,
            detail="Could not load context from Supabase. Check the database schema and credentials.",
        ) from exc


def build_system_instruction(memories: list[dict[str, str]]) -> str:
    """Build Vexora's system instruction, including stored memories."""
    base_prompt = os.getenv(
        "VEXORA_SYSTEM_PROMPT",
        "You are Vexora, a helpful, thoughtful personal AI assistant. Be accurate, clear, and honest about uncertainty.",
    ).strip()
    if not memories:
        return base_prompt
    memory_lines = "\n".join(f"- {item['key']}: {item['value']}" for item in memories)
    return f"{base_prompt}\n\nStored user memories (use only when relevant):\n{memory_lines}"


async def generate_reply(message: str, history: list[dict[str, str]], system_instruction: str) -> str:
    """Send conversation context to the configured AI provider and return generated text."""
    provider = os.getenv("AI_PROVIDER", "gemini").strip().lower()

    if provider == "groq":
        api_key = os.getenv("GROQ_API_KEY")
        model = os.getenv("GROQ_MODEL", "openai/gpt-oss-120b").strip()
        if not api_key:
            raise HTTPException(status_code=503, detail="Groq is not configured. Set GROQ_API_KEY in the environment.")
        messages: list[dict[str, str]] = [{"role": "system", "content": system_instruction}]
        messages.extend(
            {"role": item["role"], "content": item["content"]}
            for item in history
        )
        messages.append({"role": "user", "content": message})
        try:
            async with httpx.AsyncClient(timeout=60.0) as client:
                response = await client.post(
                    "https://api.groq.com/openai/v1/chat/completions",
                    headers={"Authorization": f"Bearer {api_key}"},
                    json={
                        "model": model,
                        "messages": messages,
                        "temperature": 0.7,
                    },
                )
        except httpx.TimeoutException as exc:
            raise HTTPException(status_code=504, detail="Groq request timed out. Please try again.") from exc
        except httpx.HTTPError as exc:
            logger.exception("Groq request failed")
            raise HTTPException(status_code=502, detail="Could not reach the Groq API.") from exc

        if response.status_code == 429:
            raise HTTPException(status_code=429, detail="Groq rate limit or quota reached. Please try again later.")
        if response.status_code != 200:
            logger.warning("Groq returned HTTP %s: %s", response.status_code, response.text[:1000])
            raise HTTPException(
                status_code=502,
                detail=f"Groq API returned HTTP {response.status_code}. Check the API key, model, and quota.",
            )
        try:
            data = response.json()
            reply = data["choices"][0]["message"]["content"].strip()
        except (KeyError, IndexError, TypeError, ValueError) as exc:
            logger.warning("Unexpected Groq response: %s", response.text[:1000])
            raise HTTPException(status_code=502, detail="Groq returned an unexpected or empty response.") from exc
        if not reply:
            raise HTTPException(status_code=502, detail="Groq returned an empty response.")
        return reply

    if provider != "gemini":
        raise HTTPException(status_code=500, detail="Unsupported AI_PROVIDER. Use 'groq' or 'gemini'.")

    api_key = os.getenv("GAMINI_API_KEY_CHET-A") or os.getenv("GEMINI_API_KEY")
    model = os.getenv("GEMINI_MODEL", "gemini-2.5-flash").strip()
    if not api_key:
        raise HTTPException(status_code=503, detail="Gemini is not configured. Set GAMINI_API_KEY_CHET-A in the environment.")

    contents: list[dict[str, Any]] = []
    for item in history:
        role = "model" if item["role"] == "assistant" else "user"
        contents.append({"role": role, "parts": [{"text": item["content"]}]})
    contents.append({"role": "user", "parts": [{"text": message}]})

    url = f"{GEMINI_API_BASE}/{model}:generateContent"
    payload = {
        "systemInstruction": {"parts": [{"text": system_instruction}]},
        "contents": contents,
        "generationConfig": {"temperature": 0.7},
    }
    try:
        async with httpx.AsyncClient(timeout=60.0) as client:
            response = await client.post(url, headers={"x-goog-api-key": api_key}, json=payload)
    except httpx.TimeoutException as exc:
        raise HTTPException(status_code=504, detail="Gemini request timed out. Please try again.") from exc
    except httpx.HTTPError as exc:
        logger.exception("Gemini request failed")
        raise HTTPException(status_code=502, detail="Could not reach the Gemini API.") from exc

    if response.status_code == 429:
        raise HTTPException(status_code=429, detail="Gemini rate limit or quota reached. Please try again later.")
    if response.status_code != 200:
        logger.warning("Gemini returned HTTP %s: %s", response.status_code, response.text[:1000])
        raise HTTPException(
            status_code=502,
            detail=f"Gemini API returned HTTP {response.status_code}. Check the API key, model, and quota.",
        )
    try:
        data = response.json()
        reply = data["candidates"][0]["content"]["parts"][0]["text"].strip()
    except (KeyError, IndexError, TypeError, ValueError) as exc:
        logger.warning("Unexpected Gemini response: %s", response.text[:1000])
        raise HTTPException(status_code=502, detail="Gemini returned an unexpected or empty response.") from exc
    if not reply:
        raise HTTPException(status_code=502, detail="Gemini returned an empty response.")
    return reply


def save_message(client: Client, session_id: str, role: str, content: str) -> None:
    """Persist one chat message in Supabase."""
    try:
        client.table("messages").insert(
            {"session_id": session_id, "role": role, "content": content}
        ).execute()
    except Exception as exc:
        logger.exception("Failed to save %s message", role)
        raise HTTPException(status_code=503, detail="The reply was generated, but saving the conversation failed.") from exc


@app.get("/health")
async def health() -> dict[str, str]:
    """Return a lightweight health-check response."""
    return {"status": "ok", "assistant": ASSISTANT_NAME}


@app.post("/memory")
async def save_memory(payload: MemoryInput) -> dict[str, Any]:
    """Insert or update a memory by its unique key."""
    client = get_supabase_client()
    if client is None:
        raise HTTPException(
            status_code=503,
            detail="Supabase is not configured. Set SUPABASE_URL and SUPABASS_SECRET_KEY.",
        )
    try:
        result = client.table("memories").upsert(
            {"key": payload.key.strip(), "value": payload.value},
            on_conflict="key",
        ).execute()
    except Exception as exc:
        logger.exception("Failed to save memory")
        raise HTTPException(status_code=503, detail="Could not save memory to Supabase.") from exc
    if not result.data:
        raise HTTPException(status_code=500, detail="Supabase did not return the saved memory.")
    return result.data[0]


@app.post("/chat")
async def chat(payload: ChatInput) -> dict[str, str]:
    """Generate a Vexora response and persist the exchange when Supabase is configured."""
    client = get_supabase_client()
    history, memories = load_context(client, payload.session_id)
    reply = await generate_reply(
        payload.message, history, build_system_instruction(memories)
    )
    if client is not None:
        save_message(client, payload.session_id, "user", payload.message)
        save_message(client, payload.session_id, "assistant", reply)
    return {"assistant": ASSISTANT_NAME, "session_id": payload.session_id, "reply": reply}
