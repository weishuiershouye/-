#!/usr/bin/env python3
"""校验 data/latest.json、data/index.json 与全部历史归档。"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT / "scripts") not in sys.path:
    sys.path.insert(0, str(ROOT / "scripts"))

from daily_brief.validator import validate_files  # noqa: E402


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="校验简报 JSON 数据")
    parser.add_argument("--root", default=str(ROOT), help="包含 data/ 的仓库根目录")
    args = parser.parse_args(argv)
    errors = validate_files(args.root)
    if errors:
        for error in errors:
            print(f"ERROR: {error}", file=sys.stderr)
        print(f"数据校验失败：{len(errors)} 个问题", file=sys.stderr)
        return 1
    print(f"数据校验通过：{Path(args.root).resolve() / 'data'}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
