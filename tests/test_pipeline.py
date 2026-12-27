from __future__ import annotations

import json
import sys
import tempfile
import unittest
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))

from daily_brief.models import AppConfig, Candidate, FetchError, LLMConfig, SourceConfig  # noqa: E402
from daily_brief.pipeline import PipelineError, generate_brief  # noqa: E402
from daily_brief.summarizer import SummarizerError  # noqa: E402
from daily_brief.validator import validate_files, validate_latest  # noqa: E402

MARKER = "候选数据（json，ref 为整数，excerpt 是抓取到的原文摘要或元数据）：\n"
FIXED_NOW = datetime(2026, 12, 27, 10, 0, tzinfo=timezone(timedelta(hours=8)))


def source(source_id: str, max_items: int = 8, name: str | None = None, category_hint: str = "模型发布") -> SourceConfig:
    return SourceConfig(
        id=source_id,
        name=name or f"来源{source_id}",
        type="feed",
        url=f"https://example.com/{source_id}.xml",
        enabled=True,
        max_items=max_items,
        category_hint=category_hint,
    )


def candidate(
    src: SourceConfig,
    key: str,
    *,
    url: str | None = None,
    published_at: str | None = "2026-12-26T10:00:00+08:00",
    hint: str | None = None,
) -> Candidate:
    return Candidate(
        title=f"{key} 的官方动态",
        excerpt=f"这是 {key} 的原始摘要，包含来自抓取内容的事实说明，不添加其他背景。",
        category_hint=hint if hint is not None else src.category_hint,
        source=src.name,
        source_id=src.id,
        url=url or f"https://example.com/{src.id}/{key.lower()}",
        published_at=published_at,
    )


def config_for(sources: list[SourceConfig], *, max_retries: int = 3, min_items: int = 5, max_items: int = 10, candidate_limit: int = 100) -> AppConfig:
    return AppConfig(
        lookback_days=4,
        candidate_limit=candidate_limit,
        min_items=min_items,
        max_items=max_items,
        llm=LLMConfig("deepseek-flash", "http://127.0.0.1:9", max_retries, 2048, 5),
        sources=tuple(sources),
    )


def prompt_candidates(messages: list[dict[str, str]]) -> list[dict[str, Any]]:
    user = messages[-1]["content"]
    fragment = user.split(MARKER, 1)[1]
    # 首次调用没有反馈尾部；测试里需要反馈时由调用方单独处理。
    if "\n\n上一次回答未通过程序校验" in fragment:
        fragment = fragment.split("\n\n上一次回答未通过程序校验", 1)[0]
    return json.loads(fragment)


def build_reply(messages: list[dict[str, str]]) -> str:
    candidates = prompt_candidates(messages)
    payload = {"items": []}
    for index, item in enumerate(candidates[:5], start=1):
        payload["items"].append(
            {
                "ref": index,
                "title": f"今日动态：{item['title']}",
                "summary": f"候选资料显示：{item['excerpt']} 以上是测试摘要，仅复述抓取内容，不补充任何其他背景。",
                "category": item["category_hint"] or "开源",
            }
        )
    return json.dumps(payload, ensure_ascii=False)


def valid_reply(api_key: str, llm: LLMConfig, messages: list[dict[str, str]]) -> str:
    return build_reply(messages)


def run(data_dir: Path, config: AppConfig, fetcher: Any, call_fn: Any = valid_reply, **kwargs: Any) -> dict[str, Any]:
    return generate_brief(data_dir, config, "sk-test-key", now=kwargs.pop("now", FIXED_NOW), fetcher=fetcher, call_fn=call_fn, sleep_fn=lambda _: None, **kwargs)


class PipelineSuccessTests(unittest.TestCase):
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.data = self.root / "data"

    def tearDown(self) -> None:
        self.temp.cleanup()

    def test_success_writes_latest_archive_index_and_validates(self) -> None:
        src = source("alpha")
        raw = [candidate(src, f"Alpha{i}") for i in range(1, 7)]
        payload = run(self.data, config_for([src]), lambda s: raw)

        self.assertEqual(payload["schema_version"], 1)
        self.assertEqual(payload["date"], "2026-12-27")
        self.assertEqual(payload["generated_at"], "2026-12-27T10:00:00+08:00")
        self.assertEqual(payload["timezone"], "Asia/Shanghai")
        self.assertEqual(payload["model"], "deepseek-flash")
        self.assertEqual(len(payload["items"]), 5)
        self.assertEqual(payload["meta"]["candidate_count"], 6)
        self.assertEqual(payload["meta"]["selected_count"], 5)
        self.assertEqual(payload["meta"]["sources_ok"], 1)
        self.assertEqual(payload["meta"]["sources_failed"], 0)
        self.assertEqual(payload["meta"]["sources"], [{"id": "alpha", "name": "来源alpha", "ok": True, "fetched": 6, "error": None}])
        first = payload["items"][0]
        self.assertEqual(first["url"], "https://example.com/alpha/alpha1")
        self.assertEqual(first["source"], "来源alpha")
        self.assertEqual(first["source_id"], "alpha")
        self.assertEqual(first["published_at"], "2026-12-26T10:00:00+08:00")
        self.assertEqual(len(first["id"]), 16)

        latest = json.loads((self.data / "latest.json").read_text(encoding="utf-8"))
        archive = json.loads((self.data / "archive" / "2026-12-27.json").read_text(encoding="utf-8"))
        index = json.loads((self.data / "index.json").read_text(encoding="utf-8"))
        self.assertEqual(latest, payload)
        self.assertEqual(archive, payload)
        self.assertEqual(index["schema_version"], 1)
        self.assertEqual(index["latest"], "2026-12-27")
        self.assertEqual(index["dates"], ["2026-12-27"])
        self.assertEqual(index["updated_at"], "2026-12-27T10:00:00+08:00")
        self.assertEqual(validate_latest(payload), [])
        self.assertEqual(validate_files(self.root), [])
        self.assertEqual(list(self.data.rglob("*.tmp")), [])

    def test_index_accumulates_archive_dates_and_overwrites_same_day(self) -> None:
        src = source("alpha")
        raw = [candidate(src, f"Alpha{i}") for i in range(1, 7)]
        first_day = FIXED_NOW - timedelta(days=1)
        run(self.data, config_for([src]), lambda s: raw, now=first_day)
        second = run(self.data, config_for([src]), lambda s: raw, now=FIXED_NOW)
        index = json.loads((self.data / "index.json").read_text(encoding="utf-8"))
        self.assertEqual(index["dates"], ["2026-12-27", "2026-12-26"])
        self.assertEqual(index["latest"], "2026-12-27")
        self.assertTrue((self.data / "archive" / "2026-12-26.json").is_file())
        self.assertTrue((self.data / "archive" / "2026-12-27.json").is_file())
        self.assertEqual(validate_files(self.root), [])

        # 同一天再跑：更新归档内容，不产生重复日期。
        raw_more = raw + [candidate(src, "Alpha7")]
        third = run(self.data, config_for([src]), lambda s: raw_more, now=FIXED_NOW)
        index = json.loads((self.data / "index.json").read_text(encoding="utf-8"))
        self.assertEqual(index["dates"], ["2026-12-27", "2026-12-26"])
        self.assertEqual(third["meta"]["candidate_count"], 7)
        archive = json.loads((self.data / "archive" / "2026-12-27.json").read_text(encoding="utf-8"))
        self.assertEqual(archive["meta"]["candidate_count"], 7)
        self.assertEqual(validate_files(self.root), [])
        self.assertEqual(second["date"], "2026-12-27")

    def test_one_source_failure_is_logged_and_skipped(self) -> None:
        bad = source("bad")
        good = source("good", category_hint="开源")
        raw = [candidate(good, f"Good{i}") for i in range(1, 6)]

        def fetcher(src: SourceConfig) -> list[Candidate]:
            if src.id == "bad":
                raise FetchError("HTTP 503 Service Unavailable")
            return raw

        with self.assertLogs("daily_brief.pipeline", level="WARNING") as logs:
            payload = run(self.data, config_for([bad, good]), fetcher)
        self.assertTrue(any("bad" in line and "已跳过" in line for line in logs.output))
        self.assertEqual(payload["meta"]["sources_ok"], 1)
        self.assertEqual(payload["meta"]["sources_failed"], 1)
        self.assertEqual(payload["meta"]["sources"][0], {"id": "bad", "name": "来源bad", "ok": False, "fetched": 0, "error": "FetchError: HTTP 503 Service Unavailable"})
        self.assertEqual(payload["meta"]["sources"][1]["ok"], True)
        self.assertEqual(validate_files(self.root), [])

    def test_filtering_caps_dedupe_and_global_limit(self) -> None:
        src_a = source("a", max_items=2)
        src_b = source("b", max_items=2, category_hint="开源")
        src_c = source("c", max_items=1, category_hint="论文")
        src_d = source("d", max_items=1, category_hint="政策")
        data = {
            "a": [
                candidate(src_a, "Old", published_at="2026-12-20T10:00:00+08:00"),
                candidate(src_a, "A1"),
                candidate(src_a, "A2"),
                candidate(src_a, "A3"),
            ],
            "b": [
                candidate(src_b, "BDup", url="https://example.com/a/a1?utm_source=feed"),
                candidate(src_b, "B1"),
                candidate(src_b, "B2"),
                candidate(src_b, "B3"),
            ],
            "c": [candidate(src_c, "C1")],
            "d": [candidate(src_d, "D1")],
        }
        captured: list[list[dict[str, Any]]] = []

        def call_fn(api_key: str, llm: LLMConfig, messages: list[dict[str, str]]) -> str:
            captured.append(prompt_candidates(messages))
            return build_reply(messages)

        config = config_for([src_a, src_b, src_c, src_d], candidate_limit=5)
        payload = run(self.data, config, lambda s: data[s.id], call_fn=call_fn)
        parsed = captured[0]
        self.assertEqual([entry["title"].split(" ")[0] for entry in parsed], ["A1", "A2", "B1", "B2", "C1"])
        self.assertEqual([entry["ref"] for entry in parsed], [1, 2, 3, 4, 5])
        self.assertEqual(payload["meta"]["candidate_count"], 5)
        self.assertEqual(payload["meta"]["sources_ok"], 4)
        self.assertEqual([entry["fetched"] for entry in payload["meta"]["sources"]], [4, 4, 1, 1])
        self.assertEqual(parsed[0]["category_hint"], "模型发布")
        self.assertEqual(parsed[2]["category_hint"], "开源")
        self.assertEqual(parsed[4]["category_hint"], "论文")

    def test_candidate_without_published_at_is_kept(self) -> None:
        src = source("gh")
        raw = [candidate(src, "NoDate", published_at=None, hint="开源") for _ in range(1)]
        raw += [candidate(src, f"Fresh{i}") for i in range(1, 5)]
        raw[0].url = "https://github.com/acme/rocket"
        raw[0].title = "acme/rocket：GitHub 今日热门项目"
        captured: list[list[dict[str, Any]]] = []

        def call_fn(api_key: str, llm: LLMConfig, messages: list[dict[str, str]]) -> str:
            captured.append(prompt_candidates(messages))
            return build_reply(messages)

        config = config_for([src], candidate_limit=5)
        payload = run(self.data, config, lambda s: raw, call_fn=call_fn)
        titles = [entry["title"] for entry in captured[0]]
        self.assertTrue(any("acme/rocket" in title for title in titles))
        selected = [item for item in payload["items"] if item["url"] == "https://github.com/acme/rocket"]
        self.assertEqual(len(selected), 1)
        self.assertIsNone(selected[0]["published_at"])


class PipelineFailureTests(unittest.TestCase):
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.data = self.root / "data"
        (self.data / "archive").mkdir(parents=True)
        self.old_latest = b'{"old": "latest", "must": "stay"}\n'
        self.old_index = b'{"old": "index", "must": "stay"}\n'
        (self.data / "latest.json").write_bytes(self.old_latest)
        (self.data / "index.json").write_bytes(self.old_index)
        self.old_archive = b'{"old": "archive"}\n'
        (self.data / "archive" / "2026-12-26.json").write_bytes(self.old_archive)

    def tearDown(self) -> None:
        self.temp.cleanup()

    def assert_untouched(self) -> None:
        self.assertEqual((self.data / "latest.json").read_bytes(), self.old_latest)
        self.assertEqual((self.data / "index.json").read_bytes(), self.old_index)
        self.assertEqual((self.data / "archive" / "2026-12-26.json").read_bytes(), self.old_archive)
        self.assertEqual(sorted(p.name for p in (self.data / "archive").iterdir()), ["2026-12-26.json"])
        self.assertEqual(list(self.data.rglob("*.tmp")), [])

    def test_all_sources_fail_keeps_old_latest(self) -> None:
        src = source("a")
        called = {"api": 0}

        def call_fn(*args: Any) -> str:
            called["api"] += 1
            return "{}"

        with self.assertLogs("daily_brief.pipeline", level="WARNING"):
            with self.assertRaises(PipelineError) as caught:
                run(self.data, config_for([src]), lambda s: (_ for _ in ()).throw(FetchError("network down")), call_fn=call_fn)
        self.assertIn("抓取结果为空", str(caught.exception))
        self.assertEqual(called["api"], 0)
        self.assert_untouched()

    def test_empty_results_keep_old_latest(self) -> None:
        src = source("a")
        with self.assertRaises(PipelineError):
            run(self.data, config_for([src]), lambda s: [])
        self.assert_untouched()

    def test_too_few_candidates_keep_old_latest(self) -> None:
        src = source("a")
        raw = [candidate(src, f"A{i}") for i in range(1, 4)]
        with self.assertRaises(PipelineError) as caught:
            run(self.data, config_for([src]), lambda s: raw, call_fn=lambda *args: (_ for _ in ()).throw(AssertionError("不应调用模型")))
        self.assertIn("少于精选下限", str(caught.exception))
        self.assert_untouched()

    def test_missing_api_key_keeps_old_data_without_fetching(self) -> None:
        src = source("a")
        with self.assertRaises(PipelineError) as caught:
            generate_brief(self.data, config_for([src]), "", fetcher=lambda s: (_ for _ in ()).throw(AssertionError("不应抓取")))
        self.assertIn("DEEPSEEK_API_KEY", str(caught.exception))
        self.assert_untouched()

    def test_invalid_model_output_retried_then_keeps_old_data(self) -> None:
        src = source("a")
        raw = [candidate(src, f"A{i}") for i in range(1, 6)]
        calls: list[list[dict[str, str]]] = []

        def call_fn(api_key: str, llm: LLMConfig, messages: list[dict[str, str]]) -> str:
            calls.append(messages)
            return "{}"

        with self.assertLogs(level="WARNING"):
            with self.assertRaises(SummarizerError):
                run(self.data, config_for([src], max_retries=2), lambda s: raw, call_fn=call_fn)
        self.assertEqual(len(calls), 2)
        self.assertIn("items 必须是数组", calls[1][1]["content"])
        self.assert_untouched()

    def test_exception_in_fetcher_of_one_source_does_not_abort_others(self) -> None:
        # 即使一个源抛出非 FetchError 的异常，另一个正常源也能生成。
        bad, good = source("bad"), source("good")
        raw = [candidate(good, f"G{i}") for i in range(1, 6)]

        def fetcher(src: SourceConfig) -> list[Candidate]:
            if src.id == "bad":
                raise ValueError("unexpected parser bug")
            return raw

        (self.data / "archive" / "2026-12-26.json").unlink()
        with self.assertLogs("daily_brief.pipeline", level="WARNING"):
            payload = run(self.data, config_for([bad, good]), fetcher)
        self.assertEqual(payload["meta"]["sources_failed"], 1)
        self.assertIn("ValueError", payload["meta"]["sources"][0]["error"])
        self.assertEqual((self.data / "latest.json").read_bytes() != self.old_latest, True)
        self.assertEqual(validate_files(self.root), [])


if __name__ == "__main__":
    unittest.main()
