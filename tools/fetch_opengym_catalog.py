#!/usr/bin/env python3
"""Fetch DuarteSantos8/openGym exercise catalog and Simplified Chinese translations,
producing app/src/main/assets/opengym_exercises.json.
"""

from __future__ import annotations

import json
import os
import re
import urllib.request

EXERCISES_URL = "https://raw.githubusercontent.com/DuarteSantos8/openGym/main/frontend/src/lib/exercises-data.js"
ZH_LOCALE_URL = "https://raw.githubusercontent.com/DuarteSantos8/openGym/main/frontend/src/locales/zh.js"

# Common gym exercise Chinese fallbacks in case zh.js only translates UI or partial names
COMMON_ZH_FALLBACKS = {
    "barbell bench press": "杠铃卧推",
    "incline barbell bench press": "上斜杠铃卧推",
    "dumbbell bench press": "哑铃卧推",
    "incline dumbbell press": "上斜哑铃卧推",
    "dumbbell fly": "哑铃飞鸟",
    "cable crossover": "龙门架夹胸",
    "push-up": "俯卧撑",
    "barbell squat": "杠铃深蹲",
    "barbell full squat": "杠铃全蹲",
    "front squat": "颈前深蹲",
    "leg press": "腿举（倒蹬）",
    "romanian deadlift": "罗马尼亚硬拉",
    "barbell deadlift": "杠铃硬拉",
    "conventional deadlift": "传统硬拉",
    "sumo deadlift": "相扑硬拉",
    "pull-up": "引体向上",
    "chin-up": "反手引体向上",
    "lat pulldown": "高位下拉",
    "barbell bent over row": "杠铃俯身划船",
    "seated cable row": "坐姿绳索划船",
    "dumbbell one arm row": "单臂哑铃划船",
    "barbell overhead press": "杠铃推举",
    "seated dumbbell shoulder press": "坐姿哑铃推举",
    "dumbbell lateral raise": "哑铃侧平举",
    "cable lateral raise": "绳索侧平举",
    "face pull": "面拉",
    "barbell curl": "杠铃弯举",
    "dumbbell bicep curl": "哑铃二头弯举",
    "hammer curl": "锤式弯举",
    "triceps pushdown": "绳索三头下压",
    "cable tricep pushdown": "绳索三头下压",
    "skullcrusher": "仰卧臂屈伸",
    "leg extension": "坐姿腿屈伸",
    "lying leg curl": "俯卧腿弯举",
    "seated leg curl": "坐姿腿弯举",
    "standing calf raise": "站姿提踵",
    "plank": "平板支撑",
    "crunch": "卷腹",
    "hanging leg raise": "悬垂举腿",
    "dip": "双杠臂屈伸",
    "chest dip": "双杠臂屈伸（练胸）",
    "treadmill running": "跑步机跑步",
    "stationary bike": "固定单车",
}


def fetch_text(url: str) -> str:
    req = urllib.request.Request(url, headers={"User-Agent": "OpenGymHealthBridge/1.0"})
    with urllib.request.urlopen(req, timeout=30) as resp:
        return resp.read().decode("utf-8")


def parse_exercises_js(js_text: str):
    # First JSON.parse('...') is EXDB, second (if present) is aliases
    matches = re.findall(r"JSON\.parse\('((?:\\.|[^'\\])*)'\)", js_text, flags=re.DOTALL)
    if not matches:
        raise RuntimeError("Could not find JSON.parse('...') payload in exercises-data.js")
    exdb_raw = matches[0].encode("utf-8").decode("unicode_escape") if "\\u" in matches[0] else matches[0]
    # Better: evaluate JS single-quoted string escapes carefully
    exdb_json_str = re.sub(r"\\'", "'", matches[0]).replace("\\\\", "\\")
    try:
        exdb = json.loads(exdb_json_str)
    except json.JSONDecodeError:
        # Fallback: wrap in double quotes or decode via ast/json
        exdb = json.loads(bytes(matches[0], "utf-8").decode("unicode_escape"))

    aliases = {}
    if len(matches) > 1:
        alias_str = re.sub(r"\\'", "'", matches[1]).replace("\\\\", "\\")
        try:
            aliases = json.loads(alias_str)
        except json.JSONDecodeError:
            aliases = {}
    return exdb, aliases


def parse_zh_locale(zh_text: str) -> dict[str, str]:
    zh_map: dict[str, str] = {}
    # Match "English key": "中文值",
    for line in zh_text.splitlines():
        m = re.match(r'^\s*"((?:\\.|[^"\\])+)"\s*:\s*"((?:\\.|[^"\\])*)"\s*,?\s*$', line)
        if not m:
            continue
        k = json.loads(f'"{m.group(1)}"')
        v = json.loads(f'"{m.group(2)}"')
        zh_map[k.strip().lower()] = v.strip()
    return zh_map


def main() -> None:
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    tools_dir = os.path.join(root, "tools")
    out_path = os.path.join(root, "app", "src", "main", "assets", "opengym_exercises.json")
    os.makedirs(os.path.dirname(out_path), exist_ok=True)

    local_ex = os.path.join(tools_dir, "_exercises-data.js")
    local_zh = os.path.join(tools_dir, "_zh.js")

    if os.path.exists(local_ex):
        print(f"Reading cached {local_ex}...")
        with open(local_ex, "r", encoding="utf-8") as f:
            ex_js = f.read()
    else:
        print("Downloading exercises-data.js...")
        ex_js = fetch_text(EXERCISES_URL)
    exdb, aliases = parse_exercises_js(ex_js)
    print(f"Parsed {len(exdb)} exercises and {len(aliases)} aliases")

    if os.path.exists(local_zh):
        print(f"Reading cached {local_zh}...")
        with open(local_zh, "r", encoding="utf-8") as f:
            zh_js = f.read()
    else:
        print("Downloading zh.js...")
        zh_js = fetch_text(ZH_LOCALE_URL)
    zh_map = parse_zh_locale(zh_js)
    print(f"Parsed {len(zh_map)} zh locale entries")

    exercises_out = {}
    zh_hits = 0
    for item in exdb:
        ex_id = str(item.get("id", "")).strip()
        en = str(item.get("n", "")).strip()
        bp = str(item.get("bp", "")).strip()
        tg = str(item.get("tg", "")).strip()
        if not ex_id or not en:
            continue
        key_lower = en.lower()
        zh = zh_map.get(key_lower) or COMMON_ZH_FALLBACKS.get(key_lower) or ""
        if zh:
            zh_hits += 1
        # Compact tuple: [enName, zhName, bodyPart, targetMuscle]
        exercises_out[ex_id] = [en, zh, bp, tg]

    payload = {
        "exercises": exercises_out,
        "aliases": {str(k): str(v) for k, v in aliases.items()},
    }
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(payload, f, ensure_ascii=False, separators=(",", ":"))

    size_kb = os.path.getsize(out_path) / 1024.0
    print(f"Wrote {out_path} ({size_kb:.1f} KB), zh hits: {zh_hits}/{len(exercises_out)}")
    assert "0025" in exercises_out, "Expected exercise 0025 (Barbell Bench Press) missing"
    print("Sample 0025:", exercises_out["0025"])


if __name__ == "__main__":
    main()
