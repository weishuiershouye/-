#!/usr/bin/env python3
"""抓取、生成并写入 AI 每日简报。失败时退出非零并保留原有 data/latest.json。"""

from __future__ import annotations

import argparse
import logging
import os
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT / "scripts") not in sys.path:
    sys.path.insert(0, str(ROOT / "scripts"))

from daily_brief.config import load_config  # noqa: E402
from daily_brief.pipeline import PipelineError, generate_brief  # noqa: E402
from daily_brief.models import ConfigError, DataValidationError, SummarizerError  # noqa: E402


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="生成 AI 每日简报（data/latest.json 与归档）")
    parser.add_argument("--config", default=str(ROOT / "config" / "sources.json"), help="来源与模型配置文件")
    parser.add_argument("--data-dir", default=str(ROOT / "data"), help="数据输出目录")
    args = parser.parse_args(argv)
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
    log = logging.getLogger("fetch_news")
    try:
        config = load_config(args.config)
    except ConfigError as exc:
        log.error("配置不合法，未抓取也未修改数据：%s", exc)
        return 1
    api_key = os.environ.get("DEEPSEEK_API_KEY", "").strip()
    if not api_key:
        log.error("缺少 DEEPSEEK_API_KEY（请配置在 GitHub Secrets 或本地环境变量），未修改数据")
        return 2
    try:
        payload = generate_brief(args.data_dir, config, api_key)
    except (PipelineError, SummarizerError, DataValidationError) as exc:
        log.error("本次生成失败，已保留原有数据：%s", exc)
        return 1
    except Exception as exc:  # 不打印请求头或环境变量
        log.error("未预期错误，已保留原有数据：%s: %s", type(exc).__name__, exc)
        return 1
    log.info("生成成功：日期 %s，模型 %s，共 %d 条", payload["date"], payload["model"], len(payload["items"]))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
