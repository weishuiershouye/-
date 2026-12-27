"""共享数据模型、时间与 URL 规范化工具。"""

from __future__ import annotations

import hashlib
import html
import re
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from email.utils import parsedate_to_datetime
from typing import Any
from urllib.parse import parse_qsl, urlencode, urljoin, urlsplit, urlunsplit

from . import BEIJING_NAME, CATEGORIES

# 中国自 1991 年起不实行夏令时，固定 UTC+8 不依赖系统 tzdata。
BEIJING = timezone(timedelta(hours=8), BEIJING_NAME)
TRACKING_KEYS = {"fbclid", "gclid", "igshid", "mc_cid", "mc_eid", "msclkid"}
TRACKING_PREFIXES = ("utm_",)


class FetchError(Exception):
    """单个来源抓取失败，消息可以记录到日志与 meta，不含密钥。"""


class ConfigError(Exception):
    """配置不合法。"""


class SummarizerError(Exception):
    """模型调用或返回内容校验失败。"""


class DataValidationError(Exception):
    """输出数据未通过结构校验。"""


def clean_whitespace(value: str) -> str:
    return re.sub(r"\s+", " ", value or "").strip()


def truncate(value: str, limit: int) -> str:
    value = clean_whitespace(value)
    if len(value) <= limit:
        return value
    if limit <= 1:
        return value[:limit]
    return value[: limit - 1].rstrip() + "…"


def html_to_text(fragment: str) -> str:
    """把 RSS 描述或 HTML 片段变为纯文本，同时去除脚本与样式。"""
    if not fragment:
        return ""
    text = re.sub(r"(?is)<(script|style|noscript|template)\b[^>]*>.*?</\1\s*>", " ", fragment)
    text = re.sub(r"(?s)<!\[CDATA\[(.*?)\]\]>", r"\1", text)
    text = re.sub(r"(?s)<!--.*?-->", " ", text)
    text = re.sub(r"(?s)<[^>]+>", " ", text)
    text = clean_whitespace(html.unescape(text))
    # 去掉标签后，标点前不应留下空格（例如 "<b>markup</b>." → "markup ." → "markup."）。
    return re.sub(r"\s+([.,;:!?%)\]}，。；：！？、])", r"\1", text)


def canonicalize_url(url: str, base: str | None = None) -> str:
    """规范化原文链接：补全相对地址、去跟踪参数与片段并排序查询参数。"""
    raw = (url or "").strip()
    if not raw:
        raise ValueError("空链接")
    if base:
        raw = urljoin(base, raw)
    parts = urlsplit(raw)
    scheme = parts.scheme.lower()
    if scheme not in ("http", "https") or not parts.hostname:
        raise ValueError(f"不支持的链接: {raw[:120]}")
    host = parts.hostname.lower()
    port = parts.port
    netloc = host
    if port and not ((scheme == "http" and port == 80) or (scheme == "https" and port == 443)):
        netloc = f"{host}:{port}"
    query_items = []
    for key, value in parse_qsl(parts.query, keep_blank_values=True):
        low = key.lower()
        if low in TRACKING_KEYS or low.startswith(TRACKING_PREFIXES):
            continue
        query_items.append((key, value))
    query_items.sort()
    path = parts.path or "/"
    return urlunsplit((scheme, netloc, path, urlencode(query_items, doseq=True), ""))


def item_id(url: str) -> str:
    return hashlib.sha1(url.encode("utf-8")).hexdigest()[:16]


def parse_datetime(value: Any) -> datetime | None:
    """解析源数据时间并转为北京时间；无时区按 UTC 处理；仅日期按北京时间零点处理。"""
    if not isinstance(value, str):
        return None
    raw = value.strip()
    if not raw:
        return None
    parsed: datetime | None = None
    try:
        if re.match(r"^\d{4}-\d{2}-\d{2}$", raw):
            return datetime.strptime(raw, "%Y-%m-%d").replace(tzinfo=BEIJING)
        if re.match(r"^[A-Za-z]{3,9}\s+\d{1,2},\s+\d{4}$", raw):
            return datetime.strptime(raw, "%b %d, %Y").replace(tzinfo=BEIJING)
        iso_candidate = raw[:-1] + "+00:00" if raw.endswith(("Z", "z")) else raw
        try:
            parsed = datetime.fromisoformat(iso_candidate)
        except ValueError:
            parsed = parsedate_to_datetime(raw)
    except (ValueError, TypeError, IndexError, OverflowError):
        return None
    if parsed is None:
        return None
    if parsed.tzinfo is None:
        parsed = parsed.replace(tzinfo=timezone.utc)
    return parsed.astimezone(BEIJING)


def beijing_iso(value: datetime) -> str:
    if value.tzinfo is None:
        value = value.replace(tzinfo=BEIJING)
    return value.astimezone(BEIJING).isoformat(timespec="seconds")


@dataclass(frozen=True)
class LLMConfig:
    model: str
    api_base: str
    max_retries: int
    max_tokens: int
    timeout_seconds: int


@dataclass(frozen=True)
class SourceConfig:
    id: str
    name: str
    type: str
    url: str
    enabled: bool
    max_items: int
    category_hint: str | None = None


@dataclass(frozen=True)
class AppConfig:
    lookback_days: int
    candidate_limit: int
    min_items: int
    max_items: int
    llm: LLMConfig
    sources: tuple[SourceConfig, ...]


@dataclass
class Candidate:
    title: str
    excerpt: str
    category_hint: str | None
    source: str
    source_id: str
    url: str
    published_at: str | None = None
    extra: dict[str, Any] = field(default_factory=dict)

    @property
    def id(self) -> str:
        return item_id(self.url)

    def prompt_dict(self, ref: int) -> dict[str, Any]:
        data: dict[str, Any] = {
            "ref": ref,
            "source": self.source,
            "category_hint": self.category_hint or "",
            "title": self.title,
            "excerpt": self.excerpt,
            "published_at": self.published_at,
        }
        return data


@dataclass(frozen=True)
class SourceHealth:
    id: str
    name: str
    ok: bool
    fetched: int
    error: str | None

    def to_dict(self) -> dict[str, Any]:
        return {
            "id": self.id,
            "name": self.name,
            "ok": self.ok,
            "fetched": self.fetched,
            "error": self.error,
        }


def ensure_allowed_category(category: str) -> str:
    if category not in CATEGORIES:
        raise ValueError(f"不支持的分类: {category}")
    return category
