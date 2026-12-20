#!/usr/bin/env python3
"""Достаёт строки «Для сотрудников» одной версии из CHANGELOG.md в JSON для release-staff-apk.sh --changes-file.

    python3 scripts/changes-from-changelog.py 1.1.0 > /private/tmp/staff-changes-1.1.0.json
    python3 scripts/changes-from-changelog.py unreleased   # проверить черновик раздела «Готовится к выпуску»
"""
import json
import pathlib
import re
import sys

MAX_LINES, MAX_LEN = 30, 300  # те же пределы, что проверяет release-staff-apk.sh
PLAIN_LEN = 100  # «Что нового» читают с телефона: строка длиннее — значит, в ней подробности, а не суть


def section(text: str, version: str) -> list[str]:
    head = re.compile(r"^## Готовится к выпуску\s*$" if version == "unreleased" else rf"^## {re.escape(version)}(\s|$)")
    lines, inside, staff = [], False, False
    for line in text.splitlines():
        if line.startswith("## "):
            if inside:
                break
            inside = bool(head.match(line))
            continue
        if not inside:
            continue
        if line.startswith("### "):
            staff = line.strip() == "### Для сотрудников"
            continue
        if staff and line.startswith("- "):
            lines.append(line[2:].strip())
    if not inside and not lines:
        raise SystemExit(f"В CHANGELOG.md нет раздела версии {version}")
    return lines


def main() -> None:
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    root = pathlib.Path(__file__).resolve().parent.parent
    changes = section((root / "CHANGELOG.md").read_text(encoding="utf-8"), sys.argv[1])
    if not changes:
        raise SystemExit("В разделе нет строк «Для сотрудников»: описание версии на сайте было бы пустым")
    if len(changes) > MAX_LINES or any(len(item) > MAX_LEN for item in changes):
        raise SystemExit(f"Не больше {MAX_LINES} строк и до {MAX_LEN} знаков в строке")
    long = [item for item in changes if len(item) > PLAIN_LEN]
    if long:
        raise SystemExit(f"Слишком длинно для «Что нового» (больше {PLAIN_LEN} знаков), скажите проще:\n" + "\n".join(f"- {item}" for item in long))
    json.dump(changes, sys.stdout, ensure_ascii=False, indent=2)
    sys.stdout.write("\n")


if __name__ == "__main__":
    main()
