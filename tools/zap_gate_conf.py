#!/usr/bin/env python3
"""ZAP baseline 규칙 파일을 관문용으로 바꾼다.

- WARN은 모두 FAIL로 바꾼다 (경고가 나오면 실패).
- 예외 파일에서 만료일이 오늘 이후인 규칙만 IGNORE로 바꾼다.
- 만료된 예외는 무시하고 FAIL로 둔다.
- 사유가 없거나 만료일이 90일보다 먼 예외는 거부한다.
"""
import datetime
import sys

MAX_DAYS = 90

base_path, exc_path, out_path = sys.argv[1:4]
today = datetime.date.today()
ignore = set()

for line in open(exc_path, encoding="utf-8"):
    line = line.rstrip("\n")
    if not line or line.startswith("#"):
        continue
    rule, expires, owner, reason = line.split("\t", 3)
    exp = datetime.date.fromisoformat(expires)
    if not reason.strip() or not owner.strip():
        sys.exit(f"REJECT {rule}: owner와 reason이 필요하다")
    if (exp - today).days > MAX_DAYS:
        sys.exit(f"REJECT {rule}: 만료일 {expires}가 {MAX_DAYS}일보다 멀다")
    if exp >= today:
        ignore.add(rule)
        print(f"EXCEPTION {rule} until {expires} ({owner}): {reason}")
    else:
        print(f"EXPIRED   {rule} expired {expires} ({owner}): {reason} -> FAIL")

out = []
for line in open(base_path, encoding="utf-8"):
    if line.startswith("#") or not line.strip():
        out.append(line)
        continue
    parts = line.rstrip("\n").split("\t")
    if parts[0] in ignore:
        parts[1] = "IGNORE"
    elif parts[1] == "WARN":
        parts[1] = "FAIL"
    out.append("\t".join(parts) + "\n")

open(out_path, "w", encoding="utf-8").write("".join(out))
print(f"wrote {out_path}")
