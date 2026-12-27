"""读取并校验 config/sources.json。"""

from __future__ import annotations

import json
import os
import re
from pathlib import Path
from typing import Any, Mapping

from . import CATEGORIES, SCHEMA_VERSION
from .models import AppConfig, ConfigError, LLMConfig, SourceConfig

SOURCE_TYPES = {"feed", "html_links", "github_trending", "hf_models", "hf_papers"}
ID_RE = re.compile(r"^[a-z0-9_]+$")
ENV_HF_ENDPOINT = "https://huggingface.co"


def _is_int(value: Any) -> bool:
    return isinstance(value, int) and not isinstance(value, bool)


def _require_int(obj: dict[str, Any], key: str, low: int, high: int, where: str) -> int:
    value = obj.get(key)
    if not _is_int(value) or not low <= value <= high:
        raise ConfigError(f"{where}.{key} 必须是 {low}~{high} 的整数")
    return value


def _require_str(obj: dict[str, Any], key: str, where: str, allow_empty: bool = False) -> str:
    value = obj.get(key)
    if not isinstance(value, str) or (not allow_empty and not value.strip()):
        raise ConfigError(f"{where}.{key} 必须是非空字符串")
    return value.strip()


def _check_keys(obj: dict[str, Any], allowed: set[str], required: set[str], where: str) -> None:
    missing = required - set(obj)
    if missing:
        raise ConfigError(f"{where} 缺少字段: {', '.join(sorted(missing))}")
    unknown = set(obj) - allowed
    if unknown:
        raise ConfigError(f"{where} 含未知字段: {', '.join(sorted(unknown))}")


def _validate_api_base(value: str, where: str) -> str:
    base = value.rstrip("/")
    if base.startswith("https://") and len(base) > len("https://"):
        return base
    if base.startswith("http://127.0.0.1") or base.startswith("http://localhost"):
        return base
    raise ConfigError(f"{where} 必须是 https:// 开头的地址（本机调试可用 http://127.0.0.1 或 http://localhost）")


def load_config(path: str | Path, environ: Mapping[str, str] | None = None) -> AppConfig:
    env = os.environ if environ is None else environ
    config_path = Path(path)
    try:
        raw = json.loads(config_path.read_text(encoding="utf-8"))
    except FileNotFoundError as exc:
        raise ConfigError(f"找不到配置文件: {config_path}") from exc
    except (OSError, json.JSONDecodeError) as exc:
        raise ConfigError(f"无法读取配置文件 {config_path}: {exc}") from exc
    if not isinstance(raw, dict):
        raise ConfigError("config/sources.json 顶层必须是对象")
    where = "config"
    _check_keys(
        raw,
        {"schema_version", "lookback_days", "candidate_limit", "min_items", "max_items", "llm", "sources"},
        {"schema_version", "lookback_days", "candidate_limit", "min_items", "max_items", "llm", "sources"},
        where,
    )
    if raw["schema_version"] != SCHEMA_VERSION:
        raise ConfigError(f"schema_version 必须为 {SCHEMA_VERSION}")
    lookback_days = _require_int(raw, "lookback_days", 1, 30, where)
    candidate_limit = _require_int(raw, "candidate_limit", 20, 200, where)
    min_items = _require_int(raw, "min_items", 1, 10, where)
    max_items = _require_int(raw, "max_items", 1, 10, where)
    if min_items > max_items:
        raise ConfigError("min_items 不能大于 max_items")

    llm_raw = raw["llm"]
    if not isinstance(llm_raw, dict):
        raise ConfigError("config.llm 必须是对象")
    _check_keys(
        llm_raw,
        {"model", "api_base", "max_retries", "max_tokens", "timeout_seconds"},
        {"model", "api_base", "max_retries", "max_tokens", "timeout_seconds"},
        "config.llm",
    )
    model = _require_str(llm_raw, "model", "config.llm")
    env_model = env.get("DEEPSEEK_MODEL", "").strip()
    if env_model:
        model = env_model
    if model == "deepseek-chat":
        raise ConfigError("deepseek-chat 已停用，请使用 deepseek-flash 或其他可用模型")
    api_base = _validate_api_base(_require_str(llm_raw, "api_base", "config.llm"), "config.llm.api_base")
    env_api_base = env.get("DEEPSEEK_API_BASE", "").strip()
    if env_api_base:
        api_base = _validate_api_base(env_api_base, "DEEPSEEK_API_BASE")
    llm = LLMConfig(
        model=model,
        api_base=api_base,
        max_retries=_require_int(llm_raw, "max_retries", 1, 5, "config.llm"),
        max_tokens=_require_int(llm_raw, "max_tokens", 1024, 32768, "config.llm"),
        timeout_seconds=_require_int(llm_raw, "timeout_seconds", 10, 600, "config.llm"),
    )

    sources_raw = raw["sources"]
    if not isinstance(sources_raw, list) or not sources_raw:
        raise ConfigError("config.sources 必须是非空数组")
    hf_base = env.get("HF_ENDPOINT", ENV_HF_ENDPOINT).strip().rstrip("/") or ENV_HF_ENDPOINT
    if not hf_base.startswith(("https://", "http://")):
        raise ConfigError("HF_ENDPOINT 必须是 http(s) 地址")
    sources: list[SourceConfig] = []
    seen_ids: set[str] = set()
    for index, source_raw in enumerate(sources_raw):
        sw = f"config.sources[{index}]"
        if not isinstance(source_raw, dict):
            raise ConfigError(f"{sw} 必须是对象")
        _check_keys(
            source_raw,
            {"id", "name", "type", "url", "category_hint", "enabled", "max_items"},
            {"id", "name", "type", "url", "enabled", "max_items"},
            sw,
        )
        source_id = _require_str(source_raw, "id", sw)
        if not ID_RE.match(source_id) or len(source_id) > 60:
            raise ConfigError(f"{sw}.id 只能包含小写字母、数字、下划线且不超过 60 字符")
        if source_id in seen_ids:
            raise ConfigError(f"来源 id 重复: {source_id}")
        seen_ids.add(source_id)
        name = _require_str(source_raw, "name", sw)
        if len(name) > 80:
            raise ConfigError(f"{sw}.name 不能超过 80 字符")
        source_type = _require_str(source_raw, "type", sw)
        if source_type not in SOURCE_TYPES:
            raise ConfigError(f"{sw}.type 必须是 {'/'.join(sorted(SOURCE_TYPES))}")
        url_template = _require_str(source_raw, "url", sw)
        url = url_template.replace("{hf_base}", hf_base)
        if not re.match(r"^https?://[^\s]+$", url):
            raise ConfigError(f"{sw}.url 必须是 http(s) 地址")
        hint = source_raw.get("category_hint")
        if hint is not None and hint not in CATEGORIES:
            raise ConfigError(f"{sw}.category_hint 必须是 {'/'.join(CATEGORIES)} 之一")
        enabled = source_raw["enabled"]
        if not isinstance(enabled, bool):
            raise ConfigError(f"{sw}.enabled 必须是布尔值")
        max_items = _require_int(source_raw, "max_items", 1, 30, sw)
        sources.append(
            SourceConfig(
                id=source_id,
                name=name,
                type=source_type,
                url=url,
                enabled=enabled,
                max_items=max_items,
                category_hint=hint,
            )
        )
    if not any(source.enabled for source in sources):
        raise ConfigError("至少需要启用一个来源")
    return AppConfig(
        lookback_days=lookback_days,
        candidate_limit=candidate_limit,
        min_items=min_items,
        max_items=max_items,
        llm=llm,
        sources=tuple(sources),
    )
