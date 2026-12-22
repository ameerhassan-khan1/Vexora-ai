"""FastAPI backend for Vexora. Provider and database secrets stay on the server."""
from __future__ import annotations

import base64
import binascii
import io
import logging
import os
import uuid
from typing import Any

import httpx
from fastapi import FastAPI, HTTPException, Request
from fastapi.responses import JSONResponse
from starlette.concurrency import run_in_threadpool
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field
from supabase import Client, create_client

logging.basicConfig(level=os.getenv("LOG_LEVEL", "INFO"))
logger = logging.getLogger("vexora")

ASSISTANT_NAME = "Vexora"
GEMINI_API_BASE = "https://generativelanguage.googleapis.com/v1beta/models"
GROQ_CHAT_URL = "https://api.groq.com/openai/v1/chat/completions"
MAX_ATTACHMENT_BYTES = 8 * 1024 * 1024

app = FastAPI(title="Vexora Backend", description="Private API for the Vexora personal AI assistant.", version="1.2.0")
allowed_origins = [x.strip() for x in os.getenv("CORS_ORIGINS", "*").split(",") if x.strip()]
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
    value: str = Field(min_length=1, max_length=20_000)


class ChatInput(BaseModel):
    """A message sent to a Vexora conversation session."""
    session_id: str = Field(default="default", min_length=1, max_length=200)
    client_message_id: str = Field(default_factory=lambda: str(uuid.uuid4()), min_length=1, max_length=100)
    message: str = Field(default="", max_length=20_000)
    image_base64: str | None = Field(default=None, max_length=12_000_000)
    image_mime_type: str = Field(default="image/jpeg", pattern=r"^image/(jpeg|png|webp)$")
    file_name: str | None = Field(default=None, max_length=255)
    file_base64: str | None = Field(default=None, max_length=12_000_000)
    file_mime_type: str | None = Field(default=None, max_length=150)



def get_supabase_auth_client() -> Client:
    """Create a public-key Supabase client used only to verify user access tokens."""
    url = os.getenv("SUPABASE_URL")
    publishable_key = os.getenv("SUPABASE_PUBLISHABLE_KEY") or os.getenv("SUPABASE_ANON_KEY")
    if not url or not publishable_key:
        raise HTTPException(status_code=503, detail="Supabase Auth is not configured. Set SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY.")
    try:
        return create_client(url, publishable_key)
    except Exception as exc:
        logger.exception("Could not initialize Supabase Auth client")
        raise HTTPException(status_code=503, detail="Supabase Auth configuration is invalid.") from exc


def resolve_supabase_user(access_token: str) -> str:
    """Ask Supabase Auth to validate the JWT; never trust unverified token claims."""
    try:
        result = get_supabase_auth_client().auth.get_user(access_token)
        user = getattr(result, "user", None)
        user_id = getattr(user, "id", None)
        if not user_id:
            raise HTTPException(status_code=401, detail="Invalid or expired access token.")
        return str(user_id)
    except HTTPException:
        raise
    except Exception as exc:
        logger.info("Supabase rejected an access token: %s", type(exc).__name__)
        raise HTTPException(status_code=401, detail="Invalid or expired access token.") from exc


@app.middleware("http")
async def supabase_auth_middleware(request: Request, call_next):
    """Require a Supabase Auth bearer token on all private API routes."""
    path = request.url.path
    protected = path in {"/chat", "/memory", "/sessions"} or path.startswith("/sessions/")
    if protected and request.method != "OPTIONS":
        header = request.headers.get("Authorization", "")
        scheme, _, token = header.partition(" ")
        if scheme.lower() != "bearer" or not token.strip():
            return JSONResponse(status_code=401, content={"detail": "A Supabase access token is required."})
        try:
            request.state.user_id = await run_in_threadpool(resolve_supabase_user, token.strip())
        except HTTPException as exc:
            return JSONResponse(status_code=exc.status_code, content={"detail": exc.detail})
    return await call_next(request)

def get_supabase_client() -> Client | None:
    """Create a server-side Supabase client, supporting the legacy misspelled Railway variable."""
    url = os.getenv("SUPABASE_URL")
    # Keep compatibility with the existing Railway service variable; never expose its value.
    service_role_key = (os.getenv("SUPABASE_SECRET_KEY") or os.getenv("SUPABASE_SERVICE_ROLE_KEY") or os.getenv("SUPABASS_SECRET_KEY"))
    if not url or not service_role_key:
        return None
    try:
        return create_client(url, service_role_key)
    except Exception as exc:
        logger.exception("Could not initialize Supabase client")
        raise HTTPException(status_code=503, detail="Supabase configuration is invalid.") from exc


def load_context(client: Client | None, session_id: str, user_id: str) -> tuple[list[dict[str, str]], list[dict[str, str]]]:
    """Load recent chat history and memories, or empty context without Supabase."""
    if client is None:
        return [], []
    try:
        history_result = (
            client.table("messages").select("role, content").eq("user_id", user_id).eq("session_id", session_id)
            .order("created_at", desc=True).limit(8).execute()
        )
        history = [{"role": row["role"], "content": row["content"]} for row in reversed(history_result.data or [])]
        memory_result = client.table("memories").select("key, value").eq("user_id", user_id).order("updated_at", desc=True).limit(20).execute()
        memories = [{"key": row["key"], "value": row["value"]} for row in (memory_result.data or [])]
        return history, memories
    except Exception as exc:
        logger.exception("Failed to load Supabase context")
        raise HTTPException(status_code=503, detail="Could not load context from Supabase. Check schema and credentials.") from exc


def build_system_instruction(memories: list[dict[str, str]]) -> str:
    """Build the assistant instruction with relevant saved memories."""
    base = os.getenv(
        "VEXORA_SYSTEM_PROMPT",
        "You are Vexora, a helpful, thoughtful personal AI assistant. Be accurate, clear, and honest about uncertainty.",
    ).strip()
    if not memories:
        return base
    lines = "\n".join(f"- {item['key']}: {item['value']}" for item in memories)
    return f"{base}\n\nStored user memories (use only when relevant):\n{lines}"


def decode_attachment(encoded: str | None) -> bytes | None:
    """Decode and enforce a strict attachment size limit."""
    if not encoded:
        return None
    try:
        data = base64.b64decode(encoded, validate=True)
    except (binascii.Error, ValueError) as exc:
        raise HTTPException(status_code=422, detail="Attachment must contain valid base64 data.") from exc
    if not data:
        raise HTTPException(status_code=422, detail="The attachment is empty.")
    if len(data) > MAX_ATTACHMENT_BYTES:
        raise HTTPException(status_code=413, detail="Attachment exceeds the 8 MB limit.")
    return data


def extract_document_text(data: bytes, filename: str | None, mime_type: str | None) -> str:
    """Extract text from text files, PDFs and DOCX files for model context."""
    suffix = (filename or "").lower().rsplit(".", 1)[-1] if "." in (filename or "") else ""
    mime = (mime_type or "").lower()
    try:
        if suffix in {"txt", "md", "csv", "json", "xml", "html"} or mime.startswith("text/") or mime in {"application/json", "application/xml"}:
            return data.decode("utf-8-sig")[:60_000]
        if suffix == "pdf" or mime == "application/pdf":
            from pypdf import PdfReader
            reader = PdfReader(io.BytesIO(data))
            return "\n".join(page.extract_text() or "" for page in reader.pages[:40])[:60_000]
        if suffix == "docx" or mime == "application/vnd.openxmlformats-officedocument.wordprocessingml.document":
            from docx import Document
            doc = Document(io.BytesIO(data))
            return "\n".join(p.text for p in doc.paragraphs)[:60_000]
    except Exception as exc:
        logger.exception("Document text extraction failed")
        raise HTTPException(status_code=422, detail="Could not read this document. Check that it is a valid, text-based file.") from exc
    raise HTTPException(status_code=415, detail="Supported documents: TXT, Markdown, CSV, JSON, XML, HTML, PDF and DOCX.")


async def generate_gemini(
    message: str,
    history: list[dict[str, str]],
    system_instruction: str,
    image_data: bytes | None,
    image_mime_type: str,
) -> str:
    """Generate a response using Gemini generateContent."""
    api_key = os.getenv("GEMINI_API_KEY")
    model = os.getenv("GEMINI_MODEL", "gemini-2.5-flash").strip()
    if not api_key:
        raise HTTPException(status_code=503, detail="Gemini is not configured. Set GEMINI_API_KEY in Railway Variables.")
    contents: list[dict[str, Any]] = []
    for item in history:
        contents.append({"role": "model" if item["role"] == "assistant" else "user", "parts": [{"text": item["content"]}]})
    parts: list[dict[str, Any]] = [{"text": message}]
    if image_data:
        parts.append({"inlineData": {"mimeType": image_mime_type, "data": base64.b64encode(image_data).decode("ascii")}})
    contents.append({"role": "user", "parts": parts})
    payload = {
        "systemInstruction": {"parts": [{"text": system_instruction}]},
        "contents": contents,
        "generationConfig": {"temperature": 0.7},
    }
    try:
        async with httpx.AsyncClient(timeout=60.0) as client:
            response = await client.post(
                f"{GEMINI_API_BASE}/{model}:generateContent",
                headers={"x-goog-api-key": api_key},
                json=payload,
            )
    except httpx.TimeoutException as exc:
        raise HTTPException(status_code=504, detail="Gemini request timed out. Please try again.") from exc
    except httpx.HTTPError as exc:
        logger.exception("Gemini request failed")
        raise HTTPException(status_code=502, detail="Could not reach Gemini.") from exc
    if response.status_code == 429:
        raise HTTPException(status_code=429, detail="Gemini rate limit or quota reached. Please try again later.")
    if response.status_code != 200:
        logger.warning("Gemini HTTP %s: %s", response.status_code, response.text[:800])
        raise HTTPException(status_code=502, detail=f"Gemini API returned HTTP {response.status_code}. Check model, key and quota.")
    try:
        result = response.json()["candidates"][0]["content"]["parts"][0]["text"].strip()
    except (KeyError, IndexError, TypeError, ValueError) as exc:
        raise HTTPException(status_code=502, detail="Gemini returned an unexpected or empty response.") from exc
    if not result:
        raise HTTPException(status_code=502, detail="Gemini returned an empty response.")
    return result


async def generate_groq(
    message: str,
    history: list[dict[str, str]],
    system_instruction: str,
    image_data: bytes | None = None,
    image_mime_type: str = "image/jpeg",
) -> str:
    """Generate text or image-aware responses using the existing Groq deployment."""
    api_key = os.getenv("GROQ_API_KEY")
    model = os.getenv("GROQ_VISION_MODEL", "qwen/qwen3.8-27b") if image_data else os.getenv("GROQ_MODEL", "llama-3.3-70b-versatile")
    if not api_key:
        raise HTTPException(status_code=503, detail="Groq is selected but GROQ_API_KEY is not configured.")
    messages: list[dict[str, Any]] = [{"role": "system", "content": system_instruction}]
    messages.extend({"role": item["role"], "content": item["content"]} for item in history)
    if image_data:
        encoded = base64.b64encode(image_data).decode("ascii")
        user_content: Any = [
            {"type": "text", "text": message or "Describe this image."},
            {"type": "image_url", "image_url": {"url": f"data:{image_mime_type};base64,{encoded}", "detail": "auto"}},
        ]
    else:
        user_content = message
    messages.append({"role": "user", "content": user_content})
    try:
        async with httpx.AsyncClient(timeout=60.0) as client:
            response = await client.post(
                GROQ_CHAT_URL,
                headers={"Authorization": f"Bearer {api_key}"},
                json={"model": model, "messages": messages, "temperature": 0.7},
            )
    except httpx.TimeoutException as exc:
        raise HTTPException(status_code=504, detail="Groq request timed out. Please try again.") from exc
    except httpx.HTTPError as exc:
        logger.exception("Groq request failed")
        raise HTTPException(status_code=502, detail="Could not reach Groq.") from exc
    if response.status_code == 429:
        raise HTTPException(status_code=429, detail="Groq rate limit or quota reached. Please try again later.")
    if response.status_code != 200:
        logger.warning("Groq HTTP %s: %s", response.status_code, response.text[:800])
        raise HTTPException(status_code=502, detail=f"Groq API returned HTTP {response.status_code}. Check model, key and quota.")
    try:
        result = response.json()["choices"][0]["message"]["content"].strip()
    except (KeyError, IndexError, TypeError, ValueError) as exc:
        raise HTTPException(status_code=502, detail="Groq returned an unexpected or empty response.") from exc
    if not result:
        raise HTTPException(status_code=502, detail="Groq returned an empty response.")
    return result


def save_message(client: Client, user_id: str, session_id: str, client_message_id: str, role: str, content: str) -> None:
    """Persist a message with a stable per-user request id; duplicate retries are harmless."""
    row = {"user_id": user_id, "session_id": session_id, "client_message_id": client_message_id, "role": role, "content": content}
    try:
        existing = (client.table("messages").select("id, content")
            .eq("user_id", user_id).eq("session_id", session_id)
            .eq("client_message_id", client_message_id).eq("role", role).limit(1).execute())
        if existing.data:
            return
        client.table("messages").insert(row).execute()
    except Exception as exc:
        try:
            existing = (client.table("messages").select("id")
                .eq("user_id", user_id).eq("session_id", session_id)
                .eq("client_message_id", client_message_id).eq("role", role).limit(1).execute())
            if existing.data:
                return
        except Exception:
            pass
        logger.exception("Failed to save %s message", role)
        raise HTTPException(status_code=503, detail="Could not persist the conversation message.") from exc


def get_existing_reply(client: Client, user_id: str, session_id: str, client_message_id: str) -> str | None:
    """Return the assistant response already stored for a retried client request."""
    result = (client.table("messages").select("content")
        .eq("user_id", user_id).eq("session_id", session_id)
        .eq("client_message_id", client_message_id).eq("role", "assistant").limit(1).execute())
    return result.data[0]["content"] if result.data else None


def upsert_chat_session(client: Client, user_id: str, session_id: str, title: str) -> None:
    """Create/update the authenticated user's cloud session index."""
    from datetime import datetime, timezone
    try:
        client.table("chat_sessions").upsert(
            {"user_id": user_id, "session_id": session_id, "title": title[:100],
             "updated_at": datetime.now(timezone.utc).isoformat()},
            on_conflict="user_id,session_id",
        ).execute()
    except Exception as exc:
        logger.exception("Failed to update cloud session index")
        raise HTTPException(status_code=503, detail="Could not sync the chat session.") from exc



@app.get("/health")
async def health() -> dict[str, str]:
    """Return a lightweight health-check response."""
    return {"status": "ok", "assistant": ASSISTANT_NAME}



@app.get("/ready")
async def readiness() -> dict[str, str]:
    """Verify that the configured AI provider and Supabase database are reachable."""
    provider = os.getenv("AI_PROVIDER", "gemini").strip().lower()
    provider_key = os.getenv("GROQ_API_KEY") if provider == "groq" else os.getenv("GEMINI_API_KEY")
    if provider not in {"gemini", "groq"} or not provider_key:
        raise HTTPException(status_code=503, detail="The configured AI provider is not ready.")
    client = get_supabase_client()
    if client is None:
        raise HTTPException(status_code=503, detail="Supabase is not configured.")
    try:
        client.table("messages").select("id").limit(1).execute()
    except Exception as exc:
        logger.exception("Supabase readiness check failed")
        raise HTTPException(status_code=503, detail="Supabase database is not reachable or the credentials are invalid.") from exc
    return {"status": "ready", "assistant": ASSISTANT_NAME, "database": "connected", "provider": provider}


@app.get("/memory")
async def list_memories(request: Request) -> dict[str, list[dict[str, Any]]]:
    """List only the authenticated user's saved memories."""
    user_id = request.state.user_id
    client = get_supabase_client()
    if client is None:
        return {"memories": []}
    try:
        result = client.table("memories").select("id, key, value, updated_at").eq("user_id", user_id).order("updated_at", desc=True).limit(100).execute()
        return {"memories": result.data or []}
    except Exception as exc:
        logger.exception("Failed to list memories")
        raise HTTPException(status_code=503, detail="Could not load saved memories.") from exc


@app.post("/memory")
async def save_memory(payload: MemoryInput, request: Request) -> dict[str, Any]:
    """Insert or update a memory by key within the authenticated user's account."""
    user_id = request.state.user_id
    client = get_supabase_client()
    if client is None:
        raise HTTPException(status_code=503, detail="Supabase is not configured. Set SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY.")
    try:
        from datetime import datetime, timezone
        result = client.table("memories").upsert(
            {"user_id": user_id, "key": payload.key.strip(), "value": payload.value.strip(), "updated_at": datetime.now(timezone.utc).isoformat()},
            on_conflict="user_id,key",
        ).execute()
    except Exception as exc:
        logger.exception("Failed to save memory")
        raise HTTPException(status_code=503, detail="Could not save memory to Supabase.") from exc
    if not result.data:
        raise HTTPException(status_code=500, detail="Supabase did not return the saved memory.")
    return result.data[0]


@app.post("/chat")
async def chat(payload: ChatInput, request: Request) -> dict[str, str]:
    """Generate a reply for the authenticated user and persist it idempotently."""
    user_id = request.state.user_id
    if not payload.message.strip() and not payload.image_base64 and not payload.file_base64:
        raise HTTPException(status_code=422, detail="Enter a message or attach a supported file.")
    image_data = decode_attachment(payload.image_base64)
    file_data = decode_attachment(payload.file_base64)
    message = payload.message.strip()
    if file_data:
        extracted = extract_document_text(file_data, payload.file_name, payload.file_mime_type)
        message = (message + "\n\nDocument: " + (payload.file_name or "attachment") + "\n" + extracted).strip()
        if not extracted.strip():
            raise HTTPException(status_code=422, detail="No selectable text was found in this document.")
    client = get_supabase_client()
    if client is None:
        raise HTTPException(status_code=503, detail="Supabase is required for authenticated chat persistence.")
    try:
        cached_reply = get_existing_reply(client, user_id, payload.session_id, payload.client_message_id)
    except Exception as exc:
        logger.exception("Idempotency lookup failed")
        raise HTTPException(status_code=503, detail="Could not check message retry status.") from exc
    if cached_reply is not None:
        return {"assistant": ASSISTANT_NAME, "session_id": payload.session_id, "client_message_id": payload.client_message_id, "reply": cached_reply}
    history, memories = load_context(client, payload.session_id, user_id)
    stored_user_content = message or ("[Image attached]" if image_data else "[File attached]")
    save_message(client, user_id, payload.session_id, payload.client_message_id, "user", stored_user_content[:20_000])
    upsert_chat_session(client, user_id, payload.session_id, message[:100] or "New chat")
    instruction = build_system_instruction(memories)
    provider = os.getenv("AI_PROVIDER", "gemini").strip().lower()
    if provider == "groq":
        reply = await generate_groq(message, history, instruction, image_data, payload.image_mime_type)
    elif provider == "gemini":
        reply = await generate_gemini(message, history, instruction, image_data, payload.image_mime_type)
    else:
        raise HTTPException(status_code=500, detail="Unsupported AI_PROVIDER. Choose 'gemini' or 'groq'.")
    save_message(client, user_id, payload.session_id, payload.client_message_id, "assistant", reply)
    return {"assistant": ASSISTANT_NAME, "session_id": payload.session_id, "client_message_id": payload.client_message_id, "reply": reply}


@app.get("/sessions")
async def list_sessions(request: Request) -> dict[str, list[dict[str, Any]]]:
    """List cloud chat sessions belonging only to the authenticated user."""
    client = get_supabase_client()
    if client is None:
        raise HTTPException(status_code=503, detail="Supabase is not configured.")
    try:
        result = (client.table("chat_sessions").select("session_id, title, created_at, updated_at")
            .eq("user_id", request.state.user_id).order("updated_at", desc=True).limit(100).execute())
        return {"sessions": result.data or []}
    except Exception as exc:
        logger.exception("Failed to list chat sessions")
        raise HTTPException(status_code=503, detail="Could not load cloud chat history.") from exc


@app.get("/sessions/{session_id}/messages")
async def list_session_messages(session_id: str, request: Request) -> dict[str, Any]:
    """Return messages only when they belong to this user and session."""
    client = get_supabase_client()
    if client is None:
        raise HTTPException(status_code=503, detail="Supabase is not configured.")
    try:
        result = (client.table("messages").select("id, session_id, client_message_id, role, content, created_at")
            .eq("user_id", request.state.user_id).eq("session_id", session_id)
            .order("created_at", desc=False).limit(500).execute())
        return {"session_id": session_id, "messages": result.data or []}
    except Exception as exc:
        logger.exception("Failed to load session messages")
        raise HTTPException(status_code=503, detail="Could not load this conversation.") from exc
