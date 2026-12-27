"""latest.json / index.json 的运行时校验（纯标准库，与 schema/ 保持一致）。"""

from __future__ import annotations

import json
import re
from datetime import datetime
from pathlib import Path
from typing import Any

from . import CATEGORIES, SCHEMA_VERSION
from .models import canonicalize_url, item_id

DATE_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
ID_RE = re.compile(r"^[0-9a-f]{16}$")
SOURCE_ID_RE = re.compile(r"^[a-z0-9_]+$")
CJK_RE = re.compile(r"[\u3400-\u9fff]")
LATEST_TOP_KEYS = {"schema_version", "date", "generated_at", "timezone", "model", "items", "meta"}
ITEM_KEYS = {"id", "title", "summary", "category", "source", "source_id", "url", "published_at"}
META_KEYS = {"candidate_count", "selected_count", "sources_ok", "sources_failed", "sources"}
HEALTH_KEYS = {"id", "name", "ok", "fetched", "error"}
INDEX_KEYS = {"schema_version", "latest", "dates", "updated_at"}


def _is_int(value: Any) -> bool:
    return isinstance(value, int) and not isinstance(value, bool)


def _valid_date(value: Any) -> bool:
    if not isinstance(value, str) or not DATE_RE.match(value):
        return False
    try:
        datetime.strptime(value, "%Y-%m-%d")
    except ValueError:
        return False
    return True


def _valid_iso(value: Any) -> bool:
    if not isinstance(value, str) or not value.strip():
        return False
    raw = value[:-1] + "+00:00" if value.endswith(("Z", "z")) else value
    try:
        parsed = datetime.fromisoformat(raw)
    except ValueError:
        return False
    return parsed.tzinfo is not None


def _check_keys(obj: dict[str, Any], expected: set[str], where: str, errors: list[str]) -> None:
    missing = expected - set(obj)
    unknown = set(obj) - expected
    if missing:
        errors.append(f"{where} 缺少字段: {', '.join(sorted(missing))}")
    if unknown:
        errors.append(f"{where} 含未知字段: {', '.join(sorted(unknown))}")


def validate_latest(data: Any, min_items: int = 5, max_items: int = 10) -> list[str]:
    errors: list[str] = []
    if not isinstance(data, dict):
        return ["latest 顶层必须是对象"]
    _check_keys(data, LATEST_TOP_KEYS, "latest", errors)
    if data.get("schema_version") != SCHEMA_VERSION:
        errors.append(f"schema_version 必须为 {SCHEMA_VERSION}")
    if not _valid_date(data.get("date")):
        errors.append("date 必须是合法的 YYYY-MM-DD（北京时间）")
    if not _valid_iso(data.get("generated_at")):
        errors.append("generated_at 必须是带时区的 ISO 8601 时间")
    if data.get("timezone") != "Asia/Shanghai":
        errors.append("timezone 必须为 Asia/Shanghai")
    model = data.get("model")
    if not isinstance(model, str) or not model or model == "deepseek-chat":
        errors.append("model 必须是非空字符串且不能使用已停用的 deepseek-chat")

    items = data.get("items")
    if not isinstance(items, list):
        errors.append("items 必须是数组")
        items = []
    elif not min_items <= len(items) <= max_items:
        errors.append(f"items 条数必须在 {min_items}~{max_items} 之间，实际 {len(items)}")
    seen_ids: set[str] = set()
    seen_urls: set[str] = set()
    for index, item in enumerate(items):
        where = f"items[{index}]"
        if not isinstance(item, dict):
            errors.append(f"{where} 必须是对象")
            continue
        _check_keys(item, ITEM_KEYS, where, errors)
        item_identifier = item.get("id")
        if not isinstance(item_identifier, str) or not ID_RE.match(item_identifier):
            errors.append(f"{where}.id 必须是 16 位小写十六进制")
        elif item_identifier in seen_ids:
            errors.append(f"{where}.id 重复")
        else:
            seen_ids.add(item_identifier)
        title = item.get("title")
        if not isinstance(title, str) or not title.strip() or len(title) > 200:
            errors.append(f"{where}.title 必须是 1~200 字符的字符串")
        summary = item.get("summary")
        if not isinstance(summary, str) or not 10 <= len(summary) <= 800:
            errors.append(f"{where}.summary 必须是 10~800 字符的字符串")
        elif not CJK_RE.search(summary):
            errors.append(f"{where}.summary 必须包含中文")
        category = item.get("category")
        if category not in CATEGORIES:
            errors.append(f"{where}.category 必须是 {'/'.join(CATEGORIES)} 之一")
        source = item.get("source")
        if not isinstance(source, str) or not source.strip() or len(source) > 80:
            errors.append(f"{where}.source 必须是 1~80 字符的字符串")
        source_id = item.get("source_id")
        if not isinstance(source_id, str) or not SOURCE_ID_RE.match(source_id) or len(source_id) > 60:
            errors.append(f"{where}.source_id 不合法")
        url = item.get("url")
        canon = ""
        if not isinstance(url, str) or not re.match(r"^https?://", url):
            errors.append(f"{where}.url 必须是 http(s) 链接")
        else:
            try:
                canon = canonicalize_url(url)
            except ValueError:
                errors.append(f"{where}.url 无法解析")
            else:
                if canon != url:
                    errors.append(f"{where}.url 不是规范化链接")
                if url in seen_urls:
                    errors.append(f"{where}.url 重复")
                seen_urls.add(url)
                if isinstance(item_identifier, str) and item_identifier != item_id(canon):
                    errors.append(f"{where}.id 与 url 的 SHA-1 前 16 位不一致")
        published = item.get("published_at")
        if published is not None and not _valid_iso(published):
            errors.append(f"{where}.published_at 必须是带时区的 ISO 8601 时间或 null")

    meta = data.get("meta")
    if not isinstance(meta, dict):
        errors.append("meta 必须是对象")
        return errors
    _check_keys(meta, META_KEYS, "meta", errors)
    if not _is_int(meta.get("candidate_count")) or meta.get("candidate_count", -1) < 0:
        errors.append("meta.candidate_count 必须是非负整数")
    elif _is_int(meta.get("candidate_count")) and meta["candidate_count"] < len(items):
        errors.append("meta.candidate_count 不能小于入选条数")
    if not _is_int(meta.get("selected_count")) or meta.get("selected_count") != len(items):
        errors.append("meta.selected_count 必须等于 items 长度")
    sources = meta.get("sources")
    if not isinstance(sources, list):
        errors.append("meta.sources 必须是数组")
        sources = []
    ok_count = failed_count = 0
    health_ids: set[str] = set()
    for index, health in enumerate(sources):
        where = f"meta.sources[{index}]"
        if not isinstance(health, dict):
            errors.append(f"{where} 必须是对象")
            continue
        _check_keys(health, HEALTH_KEYS, where, errors)
        hid = health.get("id")
        if not isinstance(hid, str) or not SOURCE_ID_RE.match(hid) or len(hid) > 60:
            errors.append(f"{where}.id 不合法")
        elif hid in health_ids:
            errors.append(f"{where}.id 重复")
        else:
            health_ids.add(hid)
        if not isinstance(health.get("name"), str) or not health.get("name", "").strip():
            errors.append(f"{where}.name 不合法")
        ok = health.get("ok")
        if not isinstance(ok, bool):
            errors.append(f"{where}.ok 必须是布尔值")
        elif ok:
            ok_count += 1
        else:
            failed_count += 1
        fetched = health.get("fetched")
        if not _is_int(fetched) or fetched < 0:
            errors.append(f"{where}.fetched 必须是非负整数")
        error = health.get("error")
        if error is not None and (not isinstance(error, str) or len(error) > 300):
            errors.append(f"{where}.error 必须是 null 或不超过 300 字符的字符串")
    if _is_int(meta.get("sources_ok")) and meta["sources_ok"] != ok_count:
        errors.append("meta.sources_ok 与 sources 中 ok=true 的数量不一致")
    if _is_int(meta.get("sources_failed")) and meta["sources_failed"] != failed_count:
        errors.append("meta.sources_failed 与 sources 中 ok=false 的数量不一致")
    for key in ("sources_ok", "sources_failed"):
        if not _is_int(meta.get(key)) or meta.get(key, -1) < 0:
            errors.append(f"meta.{key} 必须是非负整数")
    return errors


def validate_index(data: Any) -> list[str]:
    errors: list[str] = []
    if not isinstance(data, dict):
        return ["index 顶层必须是对象"]
    _check_keys(data, INDEX_KEYS, "index", errors)
    if data.get("schema_version") != SCHEMA_VERSION:
        errors.append(f"schema_version 必须为 {SCHEMA_VERSION}")
    latest = data.get("latest")
    if not _valid_date(latest):
        errors.append("latest 必须是合法的 YYYY-MM-DD")
    if not _valid_iso(data.get("updated_at")):
        errors.append("updated_at 必须是带时区的 ISO 8601 时间")
    dates = data.get("dates")
    if not isinstance(dates, list):
        errors.append("dates 必须是数组")
        return errors
    if len(set(dates)) != len(dates):
        errors.append("dates 不能包含重复日期")
    for index, value in enumerate(dates):
        if not _valid_date(value):
            errors.append(f"dates[{index}] 不是合法日期")
    valid_dates = [value for value in dates if isinstance(value, str)]
    if valid_dates != sorted(valid_dates, reverse=True):
        errors.append("dates 必须按日期倒序排列")
    if _valid_date(latest) and latest not in valid_dates:
        errors.append("latest 必须包含在 dates 中")
    return errors


def validate_files(root: str | Path) -> list[str]:
    """校验 data/latest.json、data/index.json 与所有归档；文件缺失也视为错误。"""
    base = Path(root) / "data"
    errors: list[str] = []
    latest_path = base / "latest.json"
    index_path = base / "index.json"
    try:
        latest = json.loads(latest_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        errors.append(f"无法读取 data/latest.json: {exc}")
        return errors
    errors.extend(f"latest: {message}" for message in validate_latest(latest))
    try:
        index = json.loads(index_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        errors.append(f"无法读取 data/index.json: {exc}")
        return errors
    errors.extend(f"index: {message}" for message in validate_index(index))
    if errors:
        return errors
    if index["latest"] != latest["date"]:
        errors.append("index.latest 与 latest.date 不一致")
    if latest["date"] not in index["dates"]:
        errors.append("index.dates 未包含 latest.date")
    for date_value in index["dates"]:
        archive_path = base / "archive" / f"{date_value}.json"
        try:
            archived = json.loads(archive_path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError) as exc:
            errors.append(f"无法读取归档 data/archive/{date_value}.json: {exc}")
            continue
        for message in validate_latest(archived):
            errors.append(f"archive/{date_value}.json: {message}")
        if archived.get("date") != date_value:
            errors.append(f"archive/{date_value}.json 内的 date 与文件名不一致")
    return errors
