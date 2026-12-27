from __future__ import annotations

import gzip
import sys
import unittest
import zlib
from pathlib import Path
from unittest.mock import patch
from urllib.error import HTTPError

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))

from daily_brief import fetchers  # noqa: E402
from daily_brief.models import FetchError, SourceConfig, canonicalize_url, item_id, parse_datetime  # noqa: E402

FIXTURES = Path(__file__).resolve().parent / "fixtures"


def fixture(name: str) -> str:
    return (FIXTURES / name).read_text(encoding="utf-8")


class FeedTests(unittest.TestCase):
    def test_parse_rss(self) -> None:
        items = fetchers.parse_feed(fixture("sample_rss.xml"), "https://example.com/feed.xml", 10)
        self.assertEqual(len(items), 2)
        first, second = items
        self.assertEqual(first.title, "OpenAI releases Test Model")
        self.assertEqual(first.url, "https://example.com/news/model?a=1&b=2")
        self.assertEqual(first.published_at, "2026-12-27T09:00:00+08:00")
        self.assertEqual(first.excerpt, "Official announcement of Test Model with a long context window.")
        self.assertNotIn("alert", first.excerpt)
        self.assertEqual(len(first.id), 16)
        self.assertEqual(first.id, item_id(first.url))
        self.assertEqual(second.url, "https://example.com/news/second")
        self.assertEqual(second.excerpt, "Second excerpt from content encoded.")
        self.assertEqual(second.published_at, "2026-12-26T18:00:00+08:00")

    def test_feed_limit(self) -> None:
        items = fetchers.parse_feed(fixture("sample_rss.xml"), "https://example.com/feed.xml", 1)
        self.assertEqual(len(items), 1)

    def test_parse_atom(self) -> None:
        items = fetchers.parse_feed(fixture("sample_atom.xml"), "https://example.org/feed.xml", 10)
        self.assertEqual([item.url for item in items], ["https://example.org/posts/one", "https://example.org/posts/two"])
        self.assertEqual(items[0].title, "Atom entry one")
        self.assertEqual(items[0].excerpt, "First Atom summary with markup.")
        self.assertEqual(items[0].published_at, "2026-12-25T16:00:00+08:00")
        self.assertEqual(items[1].excerpt, "Second Atom content.")
        self.assertEqual(items[1].published_at, "2026-12-24T16:00:00+08:00")

    def test_invalid_feed_raises(self) -> None:
        with self.assertRaises(FetchError):
            fetchers.parse_feed("<html><body>not a feed</body></html>", "https://example.com", 10)
        with self.assertRaises(FetchError):
            fetchers.parse_feed("<rss><item>", "https://example.com", 10)

    def test_date_only_uses_beijing_midnight(self) -> None:
        parsed = parse_datetime("2026-12-19")
        self.assertIsNotNone(parsed)
        self.assertEqual(parsed.isoformat(), "2026-12-19T00:00:00+08:00")
        parsed_en = parse_datetime("Dec 21, 2026")
        self.assertEqual(parsed_en.isoformat(), "2026-12-21T00:00:00+08:00")


class TrendingTests(unittest.TestCase):
    def test_parse_github_trending(self) -> None:
        items = fetchers.parse_github_trending(fixture("trending.html"), 10)
        self.assertEqual(len(items), 2)
        first, second = items
        self.assertEqual(first.url, "https://github.com/acme/rocket")
        self.assertEqual(first.title, "acme/rocket：A fast toolkit for testing things.")
        self.assertIn("主要语言：Python", first.excerpt)
        self.assertIn("累计 Star：12,345", first.excerpt)
        self.assertIn("今日新增 Star：321", first.excerpt)
        self.assertIsNone(first.published_at)
        self.assertEqual(second.url, "https://github.com/beta/delta")
        self.assertIn("主要语言：未标注", second.excerpt)
        self.assertIn("累计 Star：7,001", second.excerpt)
        self.assertIn("今日新增 Star：1,204", second.excerpt)

    def test_no_articles_returns_empty(self) -> None:
        self.assertEqual(fetchers.parse_github_trending("<html><body>maintenance</body></html>", 10), [])


class HuggingFaceTests(unittest.TestCase):
    def test_models(self) -> None:
        items = fetchers.parse_hf_models(fixture("hf_models.json"), 10)
        self.assertEqual(len(items), 2)
        first, second = items
        self.assertEqual(first.url, "https://huggingface.co/acme/rocket-7b")
        self.assertEqual(first.title, "热门模型 acme/rocket-7b")
        self.assertEqual(first.published_at, "2026-12-20T20:00:00+08:00")
        self.assertIn("点赞：1234", first.excerpt)
        self.assertIn("下载：56789", first.excerpt)
        self.assertIn("trendingScore：456", first.excerpt)
        self.assertIn("任务类型：text-generation", first.excerpt)
        self.assertNotIn("license:apache-2.0", first.excerpt)
        self.assertEqual(second.url, "https://huggingface.co/acme/vision-small")
        self.assertIn("库：未标注", second.excerpt)

    def test_models_errors(self) -> None:
        with self.assertRaises(FetchError):
            fetchers.parse_hf_models("not json", 10)
        with self.assertRaises(FetchError):
            fetchers.parse_hf_models("{}", 10)
        with self.assertRaises(FetchError):
            fetchers.parse_hf_models("[]", 10)

    def test_papers(self) -> None:
        items = fetchers.parse_hf_papers(fixture("hf_papers.json"), 10)
        self.assertEqual(len(items), 2)
        first, second = items
        self.assertEqual(first.url, "https://huggingface.co/papers/2612.01234")
        self.assertEqual(first.title, "论文：Efficient Long Context Attention")
        self.assertEqual(first.published_at, "2026-12-19T09:00:00+08:00")
        self.assertIn("社区点赞：88", first.excerpt)
        self.assertIn("linear memory", first.excerpt)
        self.assertEqual(second.url, "https://huggingface.co/papers/2612.05678")
        self.assertEqual(second.title, "论文：Top Level Paper")
        self.assertEqual(second.published_at, "2026-12-20T08:00:00+08:00")
        self.assertIn("社区点赞：5", second.excerpt)


class AnthropicTests(unittest.TestCase):
    def test_rows(self) -> None:
        items = fetchers.parse_anthropic_news(fixture("anthropic.html"), 10)
        self.assertEqual(len(items), 2)
        first, second = items
        self.assertEqual(first.url, "https://www.anthropic.com/news/test-model-launch")
        self.assertEqual(first.title, "Test model launch")
        self.assertIn("release description", first.excerpt)
        self.assertEqual(first.published_at, "2026-12-21T18:00:00+08:00")
        self.assertEqual(second.url, "https://www.anthropic.com/news/safety-report-2026")
        self.assertEqual(second.published_at, "2026-12-19T00:00:00+08:00")

    def test_fallback(self) -> None:
        items = fetchers.parse_anthropic_news(fixture("anthropic_fallback.html"), 10)
        self.assertEqual(len(items), 1)
        self.assertEqual(items[0].url, "https://www.anthropic.com/news/new-announcement")
        self.assertIn("sufficiently long announcement", items[0].title)
        self.assertIsNone(items[0].published_at)


class DecodeAndHttpTests(unittest.TestCase):
    def test_decode_gzip_utf8(self) -> None:
        raw = gzip.compress("<rss>中文测试</rss>".encode("utf-8"))
        self.assertEqual(fetchers.decode_body(raw, "gzip", "utf-8"), "<rss>中文测试</rss>")
        # 未声明 Content-Encoding 的 gzip 也要识别
        self.assertEqual(fetchers.decode_body(raw), "<rss>中文测试</rss>")

    def test_decode_deflate_and_gb18030(self) -> None:
        raw = zlib.compress("中文内容".encode("gb18030"))
        self.assertEqual(fetchers.decode_body(raw, "deflate", "gb18030"), "中文内容")
        raw2 = zlib.compress("raw deflate".encode("utf-8"))[2:-4]
        self.assertEqual(fetchers.decode_body(raw2, "deflate"), "raw deflate")

    def test_decode_bad_gzip(self) -> None:
        with self.assertRaises(FetchError):
            fetchers.decode_body(b"\x1f\x8bnot-really-gzip")

    def test_fetch_source_assigns_source_fields(self) -> None:
        source = SourceConfig(
            id="test_feed", name="测试源", type="feed", url="https://example.com/feed.xml",
            enabled=True, max_items=6, category_hint="融资",
        )
        with patch.object(fetchers, "http_get", return_value=fixture("sample_rss.xml")):
            items = fetchers.fetch_source(source)
        self.assertEqual(len(items), 2)
        for item in items:
            self.assertEqual(item.source, "测试源")
            self.assertEqual(item.source_id, "test_feed")
            self.assertEqual(item.category_hint, "融资")

    def test_http_error_becomes_fetch_error(self) -> None:
        error = HTTPError("https://example.com/x", 404, "Not Found", {}, None)
        with patch.object(fetchers, "urlopen", side_effect=error):
            with self.assertRaises(FetchError) as caught:
                fetchers.http_get("https://example.com/x")
        self.assertIn("HTTP 404", str(caught.exception))

    def test_canonical_url(self) -> None:
        self.assertEqual(canonicalize_url("https://EXAMPLE.com/a/?utm_medium=x&b=2&a=1#frag"), "https://example.com/a/?a=1&b=2")
        self.assertEqual(canonicalize_url("/news/x", "https://example.com/a/b"), "https://example.com/news/x")
        with self.assertRaises(ValueError):
            canonicalize_url("javascript:alert(1)")


if __name__ == "__main__":
    unittest.main()
