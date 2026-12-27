from __future__ import annotations

import json
import sys
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))

from daily_brief.models import Candidate, LLMConfig, SummarizerError  # noqa: E402
from daily_brief.summarizer import (  # noqa: E402
    FatalLLMError,
    Summarizer,
    TransientLLMError,
    build_messages,
    call_deepseek,
)

FIVE_SUMMARIES = [
    "官方发布了一款用于长文本理解的新模型，并宣布即日起向开发者开放接口服务。",
    "开源社区公开了一个高效训练框架，项目说明列出了对多种加速硬件的适配情况。",
    "一家创业公司完成新一轮融资，公告披露资金将用于扩充研发团队与产品建设。",
    "研究团队发布了一篇稀疏注意力论文，摘要称该方法能降低长上下文的内存占用。",
    "监管部门发布了人工智能治理新规，新闻稿说明了企业需要遵守的透明度要求。",
]


def make_candidates(count: int = 6) -> list[Candidate]:
    hints = ["模型发布", "开源", "融资", "论文", "政策", "开源"]
    return [
        Candidate(
            title=f"Official update number {i}",
            excerpt=f"Raw excerpt number {i} with enough factual detail for testing.",
            category_hint=hints[(i - 1) % len(hints)],
            source="测试源",
            source_id="test_source",
            url=f"https://example.com/news/{i}",
            published_at=f"2026-12-2{i}T10:00:00+08:00",
        )
        for i in range(1, count + 1)
    ]


def valid_payload(count: int = 5) -> dict[str, Any]:
    categories = ["模型发布", "开源", "融资", "论文", "政策"]
    return {
        "items": [
            {
                "ref": i,
                "title": f"今日要闻第{i}条",
                "summary": FIVE_SUMMARIES[i - 1],
                "category": categories[i - 1],
            }
            for i in range(1, count + 1)
        ]
    }


def llm_response(content: str, finish_reason: str = "stop") -> dict[str, Any]:
    return {
        "id": "chatcmpl-test",
        "choices": [{"index": 0, "message": {"role": "assistant", "content": content}, "finish_reason": finish_reason}],
    }


class _MockHandler(BaseHTTPRequestHandler):
    received: list[dict[str, Any]] = []
    response_status = 200
    response_payload: dict[str, Any] = {}

    def do_POST(self) -> None:  # noqa: N802
        length = int(self.headers.get("Content-Length", "0"))
        raw_body = self.rfile.read(length)
        try:
            body = json.loads(raw_body.decode("utf-8"))
        except json.JSONDecodeError:
            body = None
        type(self).received.append({"path": self.path, "headers": dict(self.headers), "body": body})
        data = json.dumps(type(self).response_payload, ensure_ascii=False).encode("utf-8")
        self.send_response(type(self).response_status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, format: str, *args: Any) -> None:  # noqa: A002
        return


class DeepSeekHttpTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.server = ThreadingHTTPServer(("127.0.0.1", 0), _MockHandler)
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()
        cls.base = f"http://127.0.0.1:{cls.server.server_address[1]}"
        cls.llm = LLMConfig("deepseek-flash", cls.base, 3, 2048, 5)
        cls.messages = [{"role": "user", "content": "请只输出 json 对象"}]

    @classmethod
    def tearDownClass(cls) -> None:
        cls.server.shutdown()
        cls.server.server_close()
        cls.thread.join(timeout=5)

    def setUp(self) -> None:
        _MockHandler.received.clear()
        _MockHandler.response_status = 200
        _MockHandler.response_payload = llm_response('{"items":[]}')

    def test_success_and_request_parameters(self) -> None:
        content = call_deepseek("sk-unit-secret", self.llm, self.messages)
        self.assertEqual(content, '{"items":[]}')
        self.assertEqual(len(_MockHandler.received), 1)
        request = _MockHandler.received[0]
        self.assertEqual(request["path"], "/chat/completions")
        self.assertEqual(request["headers"].get("Authorization"), "Bearer sk-unit-secret")
        body = request["body"]
        self.assertEqual(body["model"], "deepseek-flash")
        self.assertEqual(body["response_format"], {"type": "json_object"})
        self.assertEqual(body["thinking"], {"type": "disabled"})
        self.assertEqual(body["temperature"], 0)
        self.assertEqual(body["max_tokens"], 2048)
        self.assertIs(body["stream"], False)
        self.assertEqual(body["messages"], self.messages)
        self.assertNotIn("deepseek-chat", json.dumps(body))

    def test_401_is_fatal_and_token_is_redacted(self) -> None:
        _MockHandler.response_status = 401
        _MockHandler.response_payload = {"error": {"message": "invalid key sk-unit-secret", "type": "authentication_error"}}
        with self.assertRaises(FatalLLMError) as caught:
            call_deepseek("sk-unit-secret", self.llm, self.messages)
        message = str(caught.exception)
        self.assertIn("401", message)
        self.assertIn("***", message)
        self.assertNotIn("sk-unit-secret", message)

    def test_500_is_transient(self) -> None:
        _MockHandler.response_status = 500
        _MockHandler.response_payload = {"error": {"message": "server overloaded"}}
        with self.assertRaises(TransientLLMError):
            call_deepseek("sk-unit-secret", self.llm, self.messages)

    def test_envelope_errors(self) -> None:
        _MockHandler.response_payload = {"choices": []}
        with self.assertRaises(SummarizerError):
            call_deepseek("sk-key", self.llm, self.messages)
        _MockHandler.response_payload = llm_response('{"items":[]}', "length")
        with self.assertRaises(SummarizerError):
            call_deepseek("sk-key", self.llm, self.messages)
        _MockHandler.response_payload = llm_response('{"items":[]}', "content_filter")
        with self.assertRaises(SummarizerError):
            call_deepseek("sk-key", self.llm, self.messages)

    def test_non_json_response_is_error(self) -> None:
        _MockHandler.response_status = 200
        _MockHandler.response_payload = {}
        with self.assertRaises(SummarizerError):
            call_deepseek("sk-key", self.llm, self.messages)


class PromptTests(unittest.TestCase):
    def test_prompt_contains_rules_and_candidate_only_payload(self) -> None:
        candidates = make_candidates(2)
        messages = build_messages(candidates, 5, 10, feedback="items 条数不对")
        self.assertEqual([m["role"] for m in messages], ["system", "user"])
        system, user = messages[0]["content"], messages[1]["content"]
        for phrase in ("只能使用候选", "禁止", "json", "ref", "模型发布、开源、融资、论文、政策", "5~10"):
            self.assertIn(phrase, system)
        self.assertIn("Official update number 1", user)
        self.assertIn("Raw excerpt number 2", user)
        self.assertIn("items 条数不对", user)
        self.assertIn("不可信数据", system)
        self.assertIn("不要输出 url、source、source_id、published_at、id", system)


class SummarizerTests(unittest.TestCase):
    def setUp(self) -> None:
        self.candidates = make_candidates(6)
        self.llm = LLMConfig("deepseek-flash", "http://127.0.0.1:9", 3, 2048, 5)

    def test_retries_invalid_json_and_unpacks_source_fields_from_candidates(self) -> None:
        outputs = ["不是 json", json.dumps({"items": valid_payload()["items"][:3]}, ensure_ascii=False), json.dumps(valid_payload(), ensure_ascii=False)]
        calls: list[list[dict[str, str]]] = []

        def fake_call(api_key: str, llm: LLMConfig, messages: list[dict[str, str]]) -> str:
            calls.append(messages)
            return outputs[len(calls) - 1]

        sleeper: list[float] = []
        result = Summarizer("sk-key", self.llm, call_fn=fake_call, sleep_fn=sleeper.append).summarize(self.candidates, 5, 10)
        self.assertEqual(len(result), 5)
        self.assertEqual(len(calls), 3)
        self.assertEqual(sleeper, [])
        self.assertIn("不是合法 JSON", calls[1][1]["content"])
        self.assertIn("条数必须在 5~10", calls[2][1]["content"])
        for index, item in enumerate(result):
            source = self.candidates[index]
            self.assertEqual(item["id"], source.id)
            self.assertEqual(item["url"], source.url)
            self.assertEqual(item["source"], source.source)
            self.assertEqual(item["source_id"], source.source_id)
            self.assertEqual(item["published_at"], source.published_at)
            self.assertEqual(set(item), {"id", "title", "summary", "category", "source", "source_id", "url", "published_at"})
        self.assertEqual(result[0]["category"], "模型发布")
        self.assertEqual(result[4]["category"], "政策")

    def test_transient_error_is_retried_with_backoff(self) -> None:
        sleeps: list[float] = []
        state = {"n": 0}

        def fake_call(api_key: str, llm: LLMConfig, messages: list[dict[str, str]]) -> str:
            state["n"] += 1
            if state["n"] == 1:
                raise TransientLLMError("HTTP 503")
            return json.dumps(valid_payload(), ensure_ascii=False)

        result = Summarizer("sk-key", self.llm, call_fn=fake_call, sleep_fn=sleeps.append).summarize(self.candidates, 5, 10)
        self.assertEqual(len(result), 5)
        self.assertEqual(sleeps, [1])

    def test_fatal_error_is_not_retried(self) -> None:
        calls = {"n": 0}

        def fake_call(*args: Any) -> str:
            calls["n"] += 1
            raise FatalLLMError("HTTP 401")

        with self.assertRaises(FatalLLMError):
            Summarizer("sk-key", self.llm, call_fn=fake_call).summarize(self.candidates, 5, 10)
        self.assertEqual(calls["n"], 1)

    def test_exhausted_retries_raise(self) -> None:
        llm = LLMConfig("deepseek-flash", "http://127.0.0.1:9", 2, 2048, 5)
        calls = {"n": 0}

        def fake_call(*args: Any) -> str:
            calls["n"] += 1
            return "{}"

        with self.assertRaises(SummarizerError) as caught:
            Summarizer("sk-key", llm, call_fn=fake_call).summarize(self.candidates, 5, 10)
        self.assertEqual(calls["n"], 2)
        self.assertIn("连续 2 次未通过校验", str(caught.exception))

    def test_missing_api_key_makes_no_call(self) -> None:
        def fake_call(*args: Any) -> str:
            raise AssertionError("不应调用模型")

        with self.assertRaises(SummarizerError) as caught:
            Summarizer("  ", self.llm, call_fn=fake_call).summarize(self.candidates, 5, 10)
        self.assertIn("DEEPSEEK_API_KEY", str(caught.exception))

    def _assert_invalid(self, payload: Any) -> None:
        llm = LLMConfig("deepseek-flash", "http://127.0.0.1:9", 1, 2048, 5)
        with self.assertRaises(SummarizerError):
            Summarizer("sk-key", llm, call_fn=lambda *args: json.dumps(payload, ensure_ascii=False)).summarize(self.candidates, 5, 10)

    def test_validation_rejects_link_generated_by_model(self) -> None:
        payload = valid_payload()
        payload["items"][0]["summary"] += " 原文：https://evil.example/fake"
        self._assert_invalid(payload)

    def test_validation_rejects_model_supplied_url_field(self) -> None:
        payload = valid_payload()
        payload["items"][0]["url"] = "https://evil.example/fake"
        self._assert_invalid(payload)

    def test_validation_rejects_bad_shapes(self) -> None:
        self._assert_invalid([])
        payload = valid_payload()
        payload["extra"] = True
        self._assert_invalid(payload)
        payload = valid_payload()
        payload["items"][1]["ref"] = payload["items"][0]["ref"]
        self._assert_invalid(payload)
        payload = valid_payload()
        payload["items"][0]["ref"] = 999
        self._assert_invalid(payload)
        payload = valid_payload()
        payload["items"][0]["ref"] = True
        self._assert_invalid(payload)
        payload = valid_payload()
        payload["items"][0]["category"] = "其他"
        self._assert_invalid(payload)
        payload = valid_payload()
        payload["items"][0]["title"] = "English only title"
        self._assert_invalid(payload)
        payload = valid_payload()
        payload["items"][0]["summary"] = "太短"
        self._assert_invalid(payload)
        self._assert_invalid(valid_payload(4))
        self._assert_invalid({"items": valid_payload()["items"] * 2})

    def test_non_dict_payload_is_retried_then_rejected(self) -> None:
        llm = LLMConfig("deepseek-flash", "http://127.0.0.1:9", 1, 2048, 5)
        with self.assertRaises(SummarizerError):
            Summarizer("sk-key", llm, call_fn=lambda *args: "[]").summarize(self.candidates, 5, 10)


if __name__ == "__main__":
    unittest.main()
