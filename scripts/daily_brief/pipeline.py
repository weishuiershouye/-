"""每日简报生成流水线：抓取 → 过滤去重 → DeepSeek → 校验 → 原子写入。"""

from __future__ import annotations

import json
import logging
import os
import re
import tempfile
import time
from concurrent.futures import ThreadPoolExecutor
from dataclasses import replace
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Callable, Sequence

from . import SCHEMA_VERSION
from .fetchers import fetch_source
from .models import (
    BEIJING,
    AppConfig,
    Candidate,
    DataValidationError,
    LLMConfig,
    SourceConfig,
    SourceHealth,
    beijing_iso,
    canonicalize_url,
    clean_whitespace,
    parse_datetime,
    truncate,
)
from .summarizer import Summarizer, call_deepseek
from .validator import validate_index, validate_latest

LOGGER = logging.getLogger(__name__)
DATE_FILE_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")


class PipelineError(Exception):
    """流水线无法生成合格的新简报；调用方应保留旧数据并退出非零。"""


def atomic_write_json(path: Path, payload: Any) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    text = json.dumps(payload, ensure_ascii=False, indent=2) + "\n"
    fd, temp_name = tempfile.mkstemp(prefix=f".{path.name}.", suffix=".tmp", dir=str(path.parent))
    try:
        with os.fdopen(fd, "w", encoding="utf-8", newline="\n") as handle:
            handle.write(text)
            handle.flush()
            os.fsync(handle.fileno())
        os.replace(temp_name, path)
    except BaseException:
        try:
            os.unlink(temp_name)
        except OSError:
            pass
        raise


def _fetch_all(
    sources: Sequence[SourceConfig],
    fetcher: Callable[[SourceConfig], list[Candidate]],
    max_workers: int,
    logger: logging.Logger,
) -> tuple[list[tuple[SourceConfig, list[Candidate]]], list[SourceHealth]]:
    results: list[tuple[SourceConfig, list[Candidate]]] = []
    health: list[SourceHealth] = []
    with ThreadPoolExecutor(max_workers=max(1, min(max_workers, len(sources) or 1))) as executor:
        futures = [executor.submit(fetcher, source) for source in sources]
        for source, future in zip(sources, futures):
            try:
                raw = future.result()
                if not isinstance(raw, list):
                    raise TypeError("抓取器未返回列表")
                # 统一规范化，防止抓取器遗漏或重复。
                cleaned: list[Candidate] = []
                for candidate in raw:
                    if not isinstance(candidate, Candidate):
                        raise TypeError("抓取器返回了非 Candidate 对象")
                    url = canonicalize_url(candidate.url)
                    candidate.url = url
                    candidate.source = source.name
                    candidate.source_id = source.id
                    if not candidate.category_hint:
                        candidate.category_hint = source.category_hint
                    cleaned.append(candidate)
                results.append((source, cleaned))
                health.append(SourceHealth(source.id, source.name, True, len(cleaned), None))
                logger.info("来源 %s 抓取成功：%d 条", source.id, len(cleaned))
            except Exception as exc:  # 单源失败只记录并跳过
                message = truncate(f"{type(exc).__name__}: {exc}", 300)
                health.append(SourceHealth(source.id, source.name, False, 0, message))
                logger.warning("来源 %s 抓取失败，已跳过：%s", source.id, message)
    return results, health


def _select_candidates(
    fetched: Sequence[tuple[SourceConfig, list[Candidate]]],
    config: AppConfig,
    now: datetime,
    logger: logging.Logger,
) -> list[Candidate]:
    cutoff = now.astimezone(timezone.utc) - timedelta(days=config.lookback_days)
    seen_urls: set[str] = set()
    selected: list[Candidate] = []
    for source, candidates in fetched:
        kept_for_source = 0
        for candidate in candidates:
            if len(selected) >= config.candidate_limit:
                break
            if kept_for_source >= source.max_items:
                break
            if not candidate.title.strip() or not candidate.excerpt.strip():
                logger.info("丢弃缺少标题或摘要的候选：%s", candidate.source_id)
                continue
            if candidate.published_at:
                try:
                    published = parse_datetime(candidate.published_at)
                except (ValueError, TypeError):
                    published = None
                if published is not None and published < cutoff:
                    continue
            title = clean_whitespace(candidate.title)
            excerpt = clean_whitespace(candidate.excerpt)
            candidate = replace(
                candidate,
                title=title[:300],
                excerpt=truncate(excerpt, 900),
                url=canonicalize_url(candidate.url),
            )
            if candidate.url in seen_urls:
                continue
            seen_urls.add(candidate.url)
            selected.append(candidate)
            kept_for_source += 1
        if len(selected) >= config.candidate_limit:
            break
    return selected


def _archive_dates(data_dir: Path) -> list[str]:
    archive_dir = data_dir / "archive"
    if not archive_dir.is_dir():
        return []
    return sorted(
        (entry.stem for entry in archive_dir.iterdir() if entry.is_file() and DATE_FILE_RE.match(entry.stem)),
        reverse=True,
    )


def generate_brief(
    data_dir: str | Path,
    config: AppConfig,
    api_key: str,
    now: datetime | None = None,
    fetcher: Callable[[SourceConfig], list[Candidate]] = fetch_source,
    call_fn: Callable[[str, LLMConfig, list[dict[str, str]]], str] = call_deepseek,
    sleep_fn: Callable[[float], None] = time.sleep,
    max_workers: int = 8,
    logger: logging.Logger = LOGGER,
) -> dict[str, Any]:
    """生成并写入最新简报。任何一步失败都会抛异常，且不会改动原有 latest.json。"""
    data_path = Path(data_dir)
    moment = (now or datetime.now(timezone.utc)).astimezone(timezone.utc)
    sources = [source for source in config.sources if source.enabled]
    if not sources:
        raise PipelineError("没有启用的资讯来源")
    if not api_key or not api_key.strip():
        raise PipelineError("缺少 DEEPSEEK_API_KEY")

    fetched, health = _fetch_all(sources, fetcher, max_workers, logger)
    candidates = _select_candidates(fetched, config, moment, logger)
    if not candidates:
        raise PipelineError("抓取结果为空（或全部来源失败），保留原有 latest.json")
    if len(candidates) < config.min_items:
        raise PipelineError(f"可用候选仅 {len(candidates)} 条，少于精选下限 {config.min_items} 条，保留原有 latest.json")
    logger.info("候选筛选完成：%d 条（来源成功 %d / 失败 %d）", len(candidates), sum(h.ok for h in health), sum(not h.ok for h in health))

    summarizer = Summarizer(api_key.strip(), config.llm, call_fn=call_fn, sleep_fn=sleep_fn, logger=logger)
    items = summarizer.summarize(candidates, config.min_items, config.max_items)
    if not config.min_items <= len(items) <= config.max_items:
        raise PipelineError("模型返回条数不符合要求，保留原有 latest.json")

    date_text = moment.astimezone(BEIJING).date().isoformat()
    payload: dict[str, Any] = {
        "schema_version": SCHEMA_VERSION,
        "date": date_text,
        "generated_at": beijing_iso(moment),
        "timezone": "Asia/Shanghai",
        "model": config.llm.model,
        "items": items,
        "meta": {
            "candidate_count": len(candidates),
            "selected_count": len(items),
            "sources_ok": sum(1 for entry in health if entry.ok),
            "sources_failed": sum(1 for entry in health if not entry.ok),
            "sources": [entry.to_dict() for entry in health],
        },
    }
    errors = validate_latest(payload, config.min_items, config.max_items)
    if errors:
        raise DataValidationError("新简报未通过结构校验：" + "；".join(errors[:8]))
    archive_dir = data_path / "archive"
    dates = sorted(set(_archive_dates(data_path)) | {date_text}, reverse=True)
    index_payload: dict[str, Any] = {
        "schema_version": SCHEMA_VERSION,
        "latest": date_text,
        "dates": dates,
        "updated_at": beijing_iso(moment),
    }
    index_errors = validate_index(index_payload)
    if index_errors:
        raise DataValidationError("索引未通过结构校验：" + "；".join(index_errors[:8]))

    # 全部校验通过后才落盘；先归档，再 latest，最后索引。
    atomic_write_json(archive_dir / f"{date_text}.json", payload)
    atomic_write_json(data_path / "latest.json", payload)
    atomic_write_json(data_path / "index.json", index_payload)
    logger.info("已写入 %s（%d 条；归档日期 %s）", data_path / "latest.json", len(items), ", ".join(dates[:5]))
    return payload
