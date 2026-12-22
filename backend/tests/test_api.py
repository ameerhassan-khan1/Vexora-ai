"""Unit tests for Vexora's HTTP contract and offline fallback."""
from __future__ import annotations

import base64
import os
import sys
import unittest
from pathlib import Path
from unittest.mock import AsyncMock, patch

from fastapi.testclient import TestClient

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import main  # noqa: E402


class VexoraApiTests(unittest.TestCase):
    def setUp(self) -> None:
        self.client = TestClient(main.app)

    def test_health_contract(self) -> None:
        response = self.client.get("/health")
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.json(), {"status": "ok", "assistant": "Vexora"})

    @patch.dict(os.environ, {"AI_PROVIDER": "groq", "GROQ_API_KEY": "unit-test-key"})
    @patch("main.get_supabase_client", return_value=None)
    def test_readiness_requires_supabase(self, _client) -> None:
        response = self.client.get("/ready")
        self.assertEqual(response.status_code, 503)
        self.assertIn("Supabase is not configured", response.json()["detail"])

    @patch("main.get_supabase_client", return_value=None)
    def test_memory_list_falls_back_to_empty(self, _client) -> None:
        response = self.client.get("/memory")
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.json(), {"memories": []})

    @patch("main.get_supabase_client", return_value=None)
    def test_memory_write_explains_missing_database(self, _client) -> None:
        response = self.client.post("/memory", json={"key": "theme", "value": "dark"})
        self.assertEqual(response.status_code, 503)
        self.assertIn("Supabase is not configured", response.json()["detail"])

    def test_chat_rejects_empty_payload(self) -> None:
        response = self.client.post("/chat", json={"session_id": "test", "message": " "})
        self.assertEqual(response.status_code, 422)

    @patch.dict(os.environ, {"AI_PROVIDER": "gemini", "GEMINI_API_KEY": "unit-test-key"})
    @patch("main.get_supabase_client", return_value=None)
    @patch("main.generate_gemini", new_callable=AsyncMock, return_value="Hello from Vexora")
    def test_chat_works_without_supabase(self, _generate, _client) -> None:
        response = self.client.post("/chat", json={"session_id": "unit-test", "message": "Hello"})
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.json(), {
            "assistant": "Vexora",
            "session_id": "unit-test",
            "reply": "Hello from Vexora",
        })

    def test_text_document_extraction(self) -> None:
        extracted = main.extract_document_text(b"Vexora document test", "note.txt", "text/plain")
        self.assertEqual(extracted, "Vexora document test")

    def test_attachment_base64_decoding(self) -> None:
        encoded = base64.b64encode(b"hello").decode("ascii")
        self.assertEqual(main.decode_attachment(encoded), b"hello")

    def test_invalid_attachment_base64_is_rejected(self) -> None:
        with self.assertRaises(main.HTTPException) as error:
            main.decode_attachment("not-valid-base64!")
        self.assertEqual(error.exception.status_code, 422)

    def test_attachment_size_limit_is_enforced(self) -> None:
        encoded = base64.b64encode(b"x" * (main.MAX_ATTACHMENT_BYTES + 1)).decode("ascii")
        with self.assertRaises(main.HTTPException) as error:
            main.decode_attachment(encoded)
        self.assertEqual(error.exception.status_code, 413)

    def test_saved_memories_are_added_to_system_instruction(self) -> None:
        instruction = main.build_system_instruction([{"key": "preferred_language", "value": "Roman Urdu"}])
        self.assertIn("preferred_language: Roman Urdu", instruction)

    def test_unsupported_document_type_is_rejected(self) -> None:
        with self.assertRaises(main.HTTPException) as error:
            main.extract_document_text(b"binary", "archive.zip", "application/zip")
        self.assertEqual(error.exception.status_code, 415)


if __name__ == "__main__":
    unittest.main()
