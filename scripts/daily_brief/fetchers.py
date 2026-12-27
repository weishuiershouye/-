"""各来源的抓取与解析；网络失败统一抛出 FetchError，由上层逐源隔离。"""

from __future__ import annotations

import gzip
import json
import re
import socket
import zlib
from html.parser import HTMLParser
from typing import Any
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen
from xml.etree import ElementTree as ET

from .models import (
    Candidate,
    FetchError,
    SourceConfig,
    beijing_iso,
    canonicalize_url,
    clean_whitespace,
    html_to_text,
    parse_datetime,
    truncate,
)

USER_AGENT = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/131.0 Safari/537.36 AIDailyBrief/1.0"
)
MAX_RESPONSE_BYTES = 3_000_000
ANTHROPIC_CATEGORY_SLUGS = {
    "announcements",
    "policy",
    "features",
    "safeguards",
    "security",
    "product",
    "partnerships",
    "research",
    "company",
    "events",
    "category",
    "news",
}


def decode_body(raw: bytes, content_encoding: str = "", charset: str | None = None) -> str:
    """解压 gzip/deflate 并按 charset 解码；有些站点（如 DeepMind）未声明也返回 gzip。"""
    encoding = (content_encoding or "").lower()
    try:
        if raw[:2] == b"\x1f\x8b" or "gzip" in encoding:
            raw = gzip.decompress(raw)
        elif "deflate" in encoding:
            try:
                raw = zlib.decompress(raw)
            except zlib.error:
                raw = zlib.decompress(raw, -zlib.MAX_WBITS)
    except (OSError, EOFError, zlib.error) as exc:
        raise FetchError(f"响应解压失败: {exc}") from None
    candidates: list[str] = []
    if charset:
        candidates.append(charset)
    for name in ("utf-8", "gb18030", "latin-1"):
        if name not in candidates:
            candidates.append(name)
    for name in candidates:
        try:
            return raw.decode(name)
        except (LookupError, UnicodeDecodeError):
            continue
    return raw.decode("utf-8", errors="replace")


def http_get(url: str, timeout: int = 25, accept: str = "*/*", max_bytes: int = MAX_RESPONSE_BYTES) -> str:
    request = Request(
        url,
        headers={
            "User-Agent": USER_AGENT,
            "Accept": accept,
            "Accept-Language": "zh-CN,zh;q=0.9,en;q=0.8",
            "Accept-Encoding": "gzip, deflate, identity",
        },
    )
    try:
        with urlopen(request, timeout=timeout) as response:
            raw = response.read(max_bytes + 1)
            if len(raw) > max_bytes:
                raise FetchError(f"响应超过 {max_bytes} 字节上限")
            content_encoding = response.headers.get("Content-Encoding", "")
            charset = response.headers.get_content_charset()
            return decode_body(raw, content_encoding, charset)
    except HTTPError as exc:
        try:
            message = f"HTTP {exc.code} {truncate(str(exc.reason), 80)}"
        finally:
            exc.close()
        raise FetchError(message) from None
    except FetchError:
        raise
    except (URLError, TimeoutError, socket.timeout, OSError, ValueError) as exc:
        reason = getattr(exc, "reason", exc)
        raise FetchError(f"{type(exc).__name__}: {truncate(str(reason), 160)}") from None


def _local(tag: Any) -> str:
    if not isinstance(tag, str):
        return ""
    return tag.rsplit("}", 1)[-1].split(":")[-1].lower()


def _direct_children(elem: ET.Element, names: tuple[str, ...]) -> list[ET.Element]:
    return [child for child in list(elem) if _local(child.tag) in names]


def _first_child_text(elem: ET.Element, names: tuple[str, ...]) -> str:
    for name in names:
        for child in list(elem):
            if _local(child.tag) == name:
                text = "".join(child.itertext())
                if text and text.strip():
                    return text
    return ""


def _feed_link(elem: ET.Element, base_url: str, atom: bool) -> str:
    if atom:
        fallback = ""
        for child in _direct_children(elem, ("link",)):
            href = (child.attrib.get("href") or "").strip()
            if not href:
                continue
            rel = (child.attrib.get("rel") or "alternate").lower()
            if rel == "alternate":
                return href
            if not fallback:
                fallback = href
        return fallback
    text = ""
    for child in _direct_children(elem, ("link",)):
        if child.text and child.text.strip():
            text = child.text.strip()
            break
        if child.attrib.get("href"):
            text = child.attrib["href"].strip()
            break
    if not text:
        guid = _first_child_text(elem, ("guid", "id")).strip()
        if guid.startswith(("http://", "https://")):
            text = guid
    return text


def parse_feed(content: str, base_url: str, limit: int) -> list[Candidate]:
    """解析 RSS 2.0 / Atom / RSS 1.0，按源顺序返回条目。"""
    text = (content or "").lstrip("\ufeff")
    text = re.sub(r"^\s*<\?xml[^>]*\?>", "", text, count=1, flags=re.I)
    text = re.sub(r"[\x00-\x08\x0b\x0c\x0e-\x1f]", "", text)
    try:
        root = ET.fromstring(text)
    except ET.ParseError as exc:
        raise FetchError(f"XML 解析失败: {truncate(str(exc), 160)}") from None
    items = [element for element in root.iter() if _local(element.tag) == "item"]
    atom = False
    if not items:
        items = [element for element in root.iter() if _local(element.tag) == "entry"]
        atom = True
    if not items:
        raise FetchError("不是有效的 RSS/Atom：未找到 item 或 entry")

    results: list[Candidate] = []
    seen: set[str] = set()
    for element in items:
        title_raw = _first_child_text(element, ("title",))
        title = truncate(html_to_text(title_raw), 240)
        link_raw = _feed_link(element, base_url, atom)
        if not title or not link_raw:
            continue
        try:
            url = canonicalize_url(link_raw, base_url)
        except ValueError:
            continue
        if url in seen:
            continue
        date_raw = _first_child_text(element, ("pubdate", "published", "updated", "date", "created"))
        parsed_date = parse_datetime(date_raw)
        description_raw = _first_child_text(element, ("description", "summary", "encoded", "content"))
        excerpt = truncate(html_to_text(description_raw) or title, 700)
        seen.add(url)
        results.append(
            Candidate(
                title=title,
                excerpt=excerpt,
                category_hint=None,
                source="",
                source_id="",
                url=url,
                published_at=beijing_iso(parsed_date) if parsed_date else None,
            )
        )
        if len(results) >= limit:
            break
    return results


class _TrendingParser(HTMLParser):
    REPO_RE = re.compile(r"^/([^/?#]+)/([^/?#]+)/?$")
    RESERVED = {
        "login", "signup", "features", "topics", "trending", "sponsors", "settings",
        "orgs", "marketplace", "collections", "events", "explore", "notifications",
    }

    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.in_article = False
        self.rec: dict[str, Any] | None = None
        self.frames: list[dict[str, Any]] = []
        self.article_text: list[str] = []
        self.done: list[dict[str, str]] = []

    def _close_frame(self, frame: dict[str, Any]) -> None:
        if self.rec is None:
            return
        value = clean_whitespace(" ".join(frame["parts"]))
        if not value:
            return
        field = frame["field"]
        if field == "repo":
            self.rec["href"] = frame.get("href", "")
        else:
            self.rec[field] = value

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        attr = {key: value or "" for key, value in attrs}
        tag = tag.lower()
        if tag == "article":
            if not self.in_article and "Box-row" in attr.get("class", "").split():
                self.in_article = True
                self.rec = {"href": "", "desc": "", "lang": "", "stars": ""}
                self.frames = []
                self.article_text = []
            return
        if not self.in_article or self.rec is None:
            return
        if tag == "a":
            href = attr.get("href", "")
            match = self.REPO_RE.match(href)
            if match and match.group(1) not in self.RESERVED and not self.rec["href"]:
                self.frames.append({"tag": "a", "field": "repo", "parts": [], "href": href})
            elif href.endswith("/stargazers"):
                self.frames.append({"tag": "a", "field": "stars", "parts": [], "href": href})
        elif tag == "p" and "col-9" in attr.get("class", "").split():
            self.frames.append({"tag": "p", "field": "desc", "parts": []})
        elif tag == "span" and attr.get("itemprop") == "programmingLanguage":
            self.frames.append({"tag": "span", "field": "lang", "parts": []})

    def handle_data(self, data: str) -> None:
        if not self.in_article or self.rec is None:
            return
        self.article_text.append(data)
        for frame in self.frames:
            frame["parts"].append(data)

    def handle_endtag(self, tag: str) -> None:
        tag = tag.lower()
        if not self.in_article or self.rec is None:
            return
        if tag == "article":
            for frame in reversed(self.frames):
                self._close_frame(frame)
            self.frames = []
            article_text = clean_whitespace(" ".join(self.article_text))
            today_match = re.search(r"([\d,]+)\s+stars?\s+today", article_text, re.I)
            self.rec["today"] = today_match.group(1) if today_match else ""
            self.done.append(self.rec)
            self.in_article = False
            self.rec = None
            return
        for index in range(len(self.frames) - 1, -1, -1):
            if self.frames[index]["tag"] == tag:
                self._close_frame(self.frames[index])
                del self.frames[index:]
                break


def parse_github_trending(html_text: str, limit: int) -> list[Candidate]:
    parser = _TrendingParser()
    try:
        parser.feed(html_text)
        parser.close()
    except Exception as exc:  # HTMLParser 对极端畸形输入可能抛错
        raise FetchError(f"GitHub Trending 页面解析失败: {truncate(str(exc), 120)}") from None
    candidates: list[Candidate] = []
    seen: set[str] = set()
    for rec in parser.done:
        href = rec.get("href", "")
        if not href:
            continue
        repo = href.strip("/")
        try:
            url = canonicalize_url(f"https://github.com/{repo}")
        except ValueError:
            continue
        if url in seen:
            continue
        desc = truncate(rec.get("desc", ""), 320)
        lang = truncate(rec.get("lang", ""), 40)
        stars_text = rec.get("stars", "")
        total_match = re.search(r"[\d,]+", stars_text)
        total_stars = total_match.group(0) if total_match else ""
        today = rec.get("today", "")
        title = f"{repo}：{desc[:150]}" if desc else f"{repo}：GitHub 今日热门项目"
        excerpt = (
            f"仓库 {repo}；项目说明：{desc or '未提供'}；主要语言：{lang or '未标注'}；"
            f"累计 Star：{total_stars or '未显示'}；今日新增 Star：{today or '未显示'}。"
        )
        seen.add(url)
        candidates.append(
            Candidate(
                title=title,
                excerpt=excerpt,
                category_hint=None,
                source="",
                source_id="",
                url=url,
                published_at=None,
            )
        )
        if len(candidates) >= limit:
            break
    return candidates


def parse_hf_models(content: str, limit: int) -> list[Candidate]:
    try:
        data = json.loads(content)
    except json.JSONDecodeError as exc:
        raise FetchError(f"Hugging Face 模型接口返回非 JSON: {truncate(str(exc), 120)}") from None
    if not isinstance(data, list):
        raise FetchError("Hugging Face 模型接口返回结构不是数组")
    results: list[Candidate] = []
    seen: set[str] = set()
    for item in data:
        if not isinstance(item, dict):
            continue
        model_id = str(item.get("id") or item.get("modelId") or "").strip().strip("/")
        if not model_id or "/" not in model_id:
            continue
        try:
            url = canonicalize_url(f"https://huggingface.co/{model_id}")
        except ValueError:
            continue
        if url in seen:
            continue
        tags = [str(tag) for tag in (item.get("tags") or []) if isinstance(tag, str) and not tag.startswith("license:")][:8]
        created = parse_datetime(item.get("createdAt"))
        facts = [
            f"Hugging Face 模型 {model_id}",
            f"任务类型：{item.get('pipeline_tag') or '未标注'}",
            f"库：{item.get('library_name') or '未标注'}",
            f"点赞：{item.get('likes', '未显示')}",
            f"下载：{item.get('downloads', '未显示')}",
        ]
        if item.get("trendingScore") is not None:
            facts.append(f"trendingScore：{item.get('trendingScore')}")
        if tags:
            facts.append("标签：" + "、".join(tags))
        if created:
            facts.append("创建时间：" + beijing_iso(created))
        seen.add(url)
        results.append(
            Candidate(
                title=f"热门模型 {model_id}",
                excerpt=truncate("；".join(facts) + "。", 700),
                category_hint=None,
                source="",
                source_id="",
                url=url,
                published_at=beijing_iso(created) if created else None,
            )
        )
        if len(results) >= limit:
            break
    if not results:
        raise FetchError("Hugging Face 模型接口未返回有效模型")
    return results


def parse_hf_papers(content: str, limit: int) -> list[Candidate]:
    try:
        data = json.loads(content)
    except json.JSONDecodeError as exc:
        raise FetchError(f"Hugging Face 论文接口返回非 JSON: {truncate(str(exc), 120)}") from None
    if not isinstance(data, list):
        raise FetchError("Hugging Face 论文接口返回结构不是数组")
    results: list[Candidate] = []
    seen: set[str] = set()
    for item in data:
        if not isinstance(item, dict):
            continue
        paper = item.get("paper") if isinstance(item.get("paper"), dict) else {}
        paper_id = str(paper.get("id") or item.get("id") or "").strip()
        title = clean_whitespace(str(item.get("title") or paper.get("title") or ""))
        if not paper_id or not title:
            continue
        url = f"https://huggingface.co/papers/{paper_id}"
        if url in seen:
            continue
        summary = clean_whitespace(str(item.get("summary") or paper.get("summary") or ""))
        published = parse_datetime(item.get("publishedAt") or paper.get("publishedAt"))
        upvotes = paper.get("upvotes")
        if upvotes is None:
            upvotes = item.get("upvotes")
        facts = [f"论文标题：{title}", f"摘要：{summary or '未提供'}"]
        if upvotes is not None:
            facts.append(f"社区点赞：{upvotes}")
        seen.add(url)
        results.append(
            Candidate(
                title=truncate(f"论文：{title}", 240),
                excerpt=truncate("；".join(facts), 900),
                category_hint=None,
                source="",
                source_id="",
                url=url,
                published_at=beijing_iso(published) if published else None,
            )
        )
        if len(results) >= limit:
            break
    if not results:
        raise FetchError("Hugging Face 论文接口未返回有效论文")
    return results


class _AnthropicParser(HTMLParser):
    """解析 Anthropic 新闻列表行；旧版卡片结构或改版时改用通用锚文本回退。"""

    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.in_row = False
        self.li_depth = 0
        self.rec: dict[str, Any] | None = None
        self.frames: list[dict[str, Any]] = []
        self.rows: list[dict[str, Any]] = []
        self.all_anchors: list[tuple[str, str]] = []
        self.anchor_stack: list[dict[str, Any]] = []

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        tag = tag.lower()
        attr = {key: value or "" for key, value in attrs}
        cls = attr.get("class", "")
        if tag == "a":
            anchor = {"href": attr.get("href", ""), "parts": [], "depth": 0}
            self.anchor_stack.append(anchor)
        elif tag == "li":
            if self.in_row:
                self.li_depth += 1
            elif "bxgyUW_row" in cls.split():
                self.in_row = True
                self.li_depth = 1
                self.rec = {"title": "", "excerpt": "", "href": "", "time_text": "", "time_datetime": ""}
                self.frames = []
            return
        if not self.in_row or self.rec is None:
            return
        if tag == "a":
            if "bxgyUW_title-link" in cls.split():
                self.frames.append({"tag": "a", "field": "title", "parts": [], "href": attr.get("href", "")})
            elif "bxgyUW_above-link" in cls.split():
                self.frames.append({"tag": "a", "field": "excerpt", "parts": []})
        elif tag == "time":
            self.frames.append(
                {"tag": "time", "field": "time", "parts": [], "datetime": attr.get("datetime", "")}
            )

    def handle_data(self, data: str) -> None:
        for anchor in self.anchor_stack:
            anchor["parts"].append(data)
        for frame in self.frames:
            frame["parts"].append(data)

    def handle_endtag(self, tag: str) -> None:
        tag = tag.lower()
        if tag == "a" and self.anchor_stack:
            anchor = self.anchor_stack.pop()
            href = anchor["href"]
            if href.startswith("/news/"):
                self.all_anchors.append((href, clean_whitespace(" ".join(anchor["parts"]))))
        if not self.in_row or self.rec is None:
            return
        if tag == "li":
            self.li_depth -= 1
            if self.li_depth <= 0:
                self.rows.append(self.rec)
                self.in_row = False
                self.rec = None
                self.frames = []
                self.li_depth = 0
            return
        for index in range(len(self.frames) - 1, -1, -1):
            frame = self.frames[index]
            if frame["tag"] != tag:
                continue
            del self.frames[index:]
            value = clean_whitespace(" ".join(frame["parts"]))
            field = frame["field"]
            if field == "title":
                if value and (not self.rec["title"] or len(value) > len(self.rec["title"])):
                    self.rec["title"] = value
                if frame.get("href"):
                    self.rec["href"] = frame["href"]
            elif field == "excerpt":
                if value and (not self.rec["excerpt"] or len(value) > len(self.rec["excerpt"])):
                    self.rec["excerpt"] = value
            elif field == "time":
                self.rec["time_text"] = value
                self.rec["time_datetime"] = frame.get("datetime", "")
            break


def _valid_news_href(href: str) -> bool:
    clean = href.split("?", 1)[0].rstrip("/")
    if not re.match(r"^/news/[a-z0-9-]+$", clean):
        return False
    slug = clean.rsplit("/", 1)[-1]
    return slug not in ANTHROPIC_CATEGORY_SLUGS and len(slug) > 3


def parse_anthropic_news(html_text: str, limit: int) -> list[Candidate]:
    parser = _AnthropicParser()
    try:
        parser.feed(html_text)
        parser.close()
    except Exception as exc:
        raise FetchError(f"Anthropic 新闻页解析失败: {truncate(str(exc), 120)}") from None
    results: list[Candidate] = []
    seen: set[str] = set()
    for row in parser.rows:
        href = row.get("href", "")
        title = truncate(row.get("title", ""), 240)
        if not _valid_news_href(href) or len(title) < 5:
            continue
        try:
            url = canonicalize_url(href, "https://www.anthropic.com")
        except ValueError:
            continue
        if url in seen:
            continue
        excerpt = truncate(row.get("excerpt", "") or title, 700)
        date = parse_datetime(row.get("time_datetime") or row.get("time_text"))
        seen.add(url)
        results.append(
            Candidate(
                title=title,
                excerpt=excerpt,
                category_hint=None,
                source="",
                source_id="",
                url=url,
                published_at=beijing_iso(date) if date else None,
            )
        )
        if len(results) >= limit:
            break
    if results:
        return results
    # 回退：页面改版导致旧 class 消失时，从所有 /news/<slug> 链接里取足够长的锚文本。
    merged: dict[str, str] = {}
    for href, text in parser.all_anchors:
        if not _valid_news_href(href) or len(text) < 20:
            continue
        if href not in merged or len(text) > len(merged[href]):
            merged[href] = text
    for href, text in merged.items():
        try:
            url = canonicalize_url(href, "https://www.anthropic.com")
        except ValueError:
            continue
        if url in seen:
            continue
        seen.add(url)
        results.append(
            Candidate(
                title=truncate(text, 160),
                excerpt=truncate(text, 700),
                category_hint=None,
                source="",
                source_id="",
                url=url,
                published_at=None,
            )
        )
        if len(results) >= limit:
            break
    return results


def fetch_source(source: SourceConfig, timeout: int = 25) -> list[Candidate]:
    """按来源类型抓取；返回的 Candidate 已填 source/source_id/category_hint，未做时间过滤。"""
    limit = min(60, max(source.max_items * 4, 12))
    accept = {
        "feed": "application/rss+xml, application/atom+xml, application/xml, text/xml, */*",
        "html_links": "text/html, application/xhtml+xml",
        "github_trending": "text/html, application/xhtml+xml",
        "hf_models": "application/json",
        "hf_papers": "application/json",
    }.get(source.type, "*/*")
    content = http_get(source.url, timeout=timeout, accept=accept)
    if source.type == "feed":
        items = parse_feed(content, source.url, limit)
    elif source.type == "github_trending":
        items = parse_github_trending(content, limit)
    elif source.type == "hf_models":
        items = parse_hf_models(content, limit)
    elif source.type == "hf_papers":
        items = parse_hf_papers(content, limit)
    elif source.type == "html_links":
        items = parse_anthropic_news(content, limit)
    else:
        raise FetchError(f"未知来源类型: {source.type}")
    for item in items:
        item.source = source.name
        item.source_id = source.id
        item.category_hint = source.category_hint
    return items
