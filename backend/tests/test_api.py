"""Unit tests for Vexora's HTTP contract and offline fallback."""
from __future__ import annotations

import base64
import os
import sys
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, MagicMock, patch

from fastapi.testclient import TestClient

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import main  # noqa: E402


class VexoraApiTests(unittest.TestCase):
    def setUp(self) -> None:
        self.device_gate_patcher = patch.dict(os.environ, {"VEXORA_DEVICE_APPROVAL_REQUIRED": "false"})
        self.device_gate_patcher.start()
        self.auth_patcher = patch("main.resolve_supabase_user", return_value="11111111-1111-4111-8111-111111111111")
        self.auth_patcher.start()
        self.client = TestClient(main.app, headers={"Authorization": "Bearer unit-test-token"})

    def tearDown(self) -> None:
        self.auth_patcher.stop()
        self.device_gate_patcher.stop()

    def test_private_routes_require_bearer_token(self) -> None:
        unauthenticated = TestClient(main.app)
        response = unauthenticated.get("/memory")
        self.assertEqual(response.status_code, 401)

    def test_invalid_bearer_token_is_rejected(self) -> None:
        with patch("main.resolve_supabase_user", side_effect=main.HTTPException(status_code=401, detail="Invalid token")):
            response = self.client.get("/memory")
        self.assertEqual(response.status_code, 401)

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

    @patch.dict(os.environ, {"AI_PROVIDER": "groq", "GROQ_API_KEY": "unit-test-key"})
    @patch("main.get_supabase_client", return_value=None)
    def test_chat_requires_supabase_for_authenticated_persistence(self, _client) -> None:
        response = self.client.post("/chat", json={"session_id": "unit-test", "message": "Hello"})
        self.assertEqual(response.status_code, 503)
        self.assertIn("Supabase is required", response.json()["detail"])

    def test_device_protected_routes_require_approved_device_header(self) -> None:
        with patch.dict(os.environ, {"VEXORA_DEVICE_APPROVAL_REQUIRED": "true"}):
            response = self.client.get("/memory")
        self.assertEqual(response.status_code, 403)
        self.assertIn("not registered", response.json()["detail"])

    def test_owner_identity_uses_configured_user_id(self) -> None:
        from starlette.requests import Request
        request = Request({"type": "http", "headers": []})
        request.state.user_id = "owner-user-id"
        with patch.dict(os.environ, {"VEXORA_OWNER_USER_ID": "owner-user-id"}):
            self.assertEqual(main.require_owner(request), "owner-user-id")

    def test_non_owner_cannot_use_owner_actions(self) -> None:
        from starlette.requests import Request
        request = Request({"type": "http", "headers": []})
        request.state.user_id = "ordinary-user-id"
        with patch.dict(os.environ, {"VEXORA_OWNER_USER_ID": "owner-user-id"}):
            with self.assertRaises(main.HTTPException) as error:
                main.require_owner(request)
        self.assertEqual(error.exception.status_code, 403)

    def test_device_registration_requires_valid_country_code(self) -> None:
        with self.assertRaises(Exception):
            main.DeviceRegistrationInput(
                device_id="device-12345678",
                country_code="Pakistan",
            )

    def test_device_registration_rejects_location_without_consent(self) -> None:
        payload = main.DeviceRegistrationInput(
            device_id="device-12345678",
            country_code="PK",
            location_consent=False,
            location_latitude=33.6,
            location_longitude=73.0,
        )
        with self.assertRaises(main.HTTPException) as error:
            main.validate_device_location(payload)
        self.assertEqual(error.exception.status_code, 422)

    def test_device_registration_allows_location_only_after_consent(self) -> None:
        payload = main.DeviceRegistrationInput(
            device_id="device-12345678",
            country_code="PK",
            location_consent=True,
            location_latitude=33.6,
            location_longitude=73.0,
            location_accuracy_m=50,
        )
        main.validate_device_location(payload)

    def test_chat_request_generates_client_message_id(self) -> None:
        first = main.ChatInput(session_id="s", message="hello")
        second = main.ChatInput(session_id="s", message="hello")
        self.assertTrue(first.client_message_id)
        self.assertNotEqual(first.client_message_id, second.client_message_id)

    def test_supabase_user_resolution_uses_auth_server(self) -> None:
        auth = MagicMock()
        auth.auth.get_user.return_value = SimpleNamespace(user=SimpleNamespace(id="22222222-2222-4222-8222-222222222222"))
        with patch("main.get_supabase_auth_client", return_value=auth):
            user_id = self.auth_patcher.temp_original("valid-access-token")
        self.assertEqual(user_id, "22222222-2222-4222-8222-222222222222")
        auth.auth.get_user.assert_called_once_with("valid-access-token")

    def test_message_retry_does_not_insert_duplicate_row(self) -> None:
        query = MagicMock()
        query.eq.return_value = query
        query.limit.return_value = query
        query.execute.side_effect = [
            SimpleNamespace(data=[]),
            SimpleNamespace(data=[{"id": "already-stored"}]),
        ]
        table = MagicMock()
        table.select.return_value = query
        table.insert.return_value.execute.return_value = SimpleNamespace(data=[])
        client = MagicMock()
        client.table.return_value = table

        for _ in range(2):
            main.save_message(
                client,
                "11111111-1111-4111-8111-111111111111",
                "session-a",
                "request-123",
                "user",
                "Hello",
            )

        self.assertEqual(table.insert.call_count, 1)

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
