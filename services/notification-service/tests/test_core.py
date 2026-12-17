import json
import logging

from app.core.logging import JsonFormatter, mask_pii, trace_id_from_traceparent


def test_mask_pii_hides_emails_phones_and_ips():
    text = "Contact ali.ben@example.tn tel +216 71 000 001 depuis 192.168.1.20 ou 98 123 456"
    masked = mask_pii(text)
    assert "ali.ben@example.tn" not in masked and "***@***" in masked
    assert "+216" not in masked and "192.168" not in masked and "98 123 456" not in masked
    assert mask_pii("2026-12-17T10:00:00") == "2026-12-17T10:00:00"  # les dates ne sont pas masquées


def test_trace_id_extraction():
    tp = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
    assert trace_id_from_traceparent(tp) == "4bf92f3577b34da6a3ce929d0e0e4736"
    assert len(trace_id_from_traceparent(None)) == 32


def test_json_formatter_masks_message():
    record = logging.LogRecord("x", logging.INFO, __file__, 1, "mail %s", ("a@b.tn",), None)
    entry = json.loads(JsonFormatter("notification-service").format(record))
    assert entry["message"] == "mail ***@***" and entry["service"] == "notification-service"
