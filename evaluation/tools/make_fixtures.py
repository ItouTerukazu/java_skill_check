#!/usr/bin/env python3
"""受入ケース用の入力ファイル（evaluation/fixtures/）を生成する。

生成物は固定してリポジトリへ格納済み。再生成しても同一内容になる。
    python3 make_fixtures.py ../fixtures
"""
import json
import sys
from pathlib import Path

out = Path(sys.argv[1])
out.mkdir(parents=True, exist_ok=True)


def rec(record_id, facility, contract, start, end, units):
    return {"recordId": record_id, "facilityId": facility, "contractId": contract,
            "startedAt": start, "endedAt": end, "units": units}


def dump(obj):
    return json.dumps(obj, ensure_ascii=False, separators=(",", ":"))


def write(name, lines):
    (out / name).write_text("\n".join(lines) + "\n", encoding="utf-8")


tariff = {
    "taxRate": "0.10",
    "facilities": [
        {"facilityId": "TYO-A", "zone": "Asia/Tokyo",
         "rates": {"DAY": "1200", "EVENING": "1500", "NIGHT": "800"}, "dailyCap": "9000"},
        {"facilityId": "NYC-B", "zone": "America/New_York",
         "rates": {"DAY": "2000", "EVENING": "2600.50", "NIGHT": "1000"}, "dailyCap": "30000"},
    ],
    "contracts": [
        {"contractId": "C-JPY-1", "billedCurrency": "JPY", "discount": "500"},
        {"contractId": "C-JPY-2", "billedCurrency": "JPY", "discount": "0"},
        {"contractId": "C-USD-1", "billedCurrency": "USD", "discount": "1000"},
    ],
}
(out / "tariff.json").write_text(json.dumps(tariff, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

# --- 料金計算・請求書・精算の基本ケース -------------------------------------------
main = [
    rec("R-0001", "TYO-A", "C-JPY-1", "2026-12-01T09:00:00+09:00", "2026-12-01T11:30:00+09:00", 1),
    rec("R-0002", "TYO-A", "C-JPY-1", "2026-12-01T08:30:00Z", "2026-12-01T16:10:20Z", 2),
    rec("R-0003", "TYO-A", "C-JPY-1", "2026-12-03T08:00:00+09:00", "2026-12-03T23:00:00+09:00", 1),
    rec("R-0004", "TYO-A", "C-JPY-2", "2026-12-05T18:00:00+09:00", "2026-12-05T18:00:06+09:00", 1),
    rec("R-0005", "NYC-B", "C-USD-1", "2027-03-14T00:00:00-05:00", "2027-03-14T09:00:00-04:00", 1),
    rec("R-0006", "NYC-B", "C-USD-1", "2026-11-01T00:00:00-04:00", "2026-11-01T08:00:00-05:00", 3),
    rec("R-0007", "NYC-B", "C-USD-1", "2027-01-10T18:00:00.250-05:00", "2027-01-10T18:00:01.999-05:00", 1),
    rec("R-0008", "TYO-A", "C-JPY-2", "2026-12-06t21:59:30+09:00", "2026-12-06T13:00:30z", 1),
]
write("usage-main.jsonl", [dump(r) for r in main])

# --- 円建て契約のみ（為替レートを取得しないこと） -----------------------------------
write("usage-jpy-only.jsonl", [dump(r) for r in [
    rec("R-0201", "TYO-A", "C-JPY-2", "2026-12-10T09:00:00+09:00", "2026-12-10T10:00:00+09:00", 1),
    rec("R-0202", "NYC-B", "C-JPY-2", "2026-12-10T09:00:00-05:00", "2026-12-10T09:30:00-05:00", 2),
]])

# --- 外貨建て契約のみ（為替レートの期限・失敗の確認用） -----------------------------
write("usage-usd-only.jsonl", [dump(r) for r in [
    rec("R-0301", "NYC-B", "C-USD-1", "2026-12-10T09:00:00-05:00", "2026-12-10T10:00:00-05:00", 1),
]])

# --- 請求済みレコードとの衝突（usage-main.jsonl 確定後に使用） ----------------------
write("usage-conflict.jsonl", [dump(r) for r in [
    rec("R-0101", "TYO-A", "C-JPY-2", "2026-12-07T09:00:00+09:00", "2026-12-07T10:00:00+09:00", 1),
    rec("R-0102", "TYO-A", "C-JPY-1", "2026-12-07T09:00:00+09:00", "2026-12-07T10:00:00+09:00", 1),
    rec("R-0001", "TYO-A", "C-JPY-1", "2026-12-08T09:00:00+09:00", "2026-12-08T10:00:00+09:00", 1),
]])

# --- 受理すべき境界値 ---------------------------------------------------------------
S, E = "2026-12-20T10:00:00+09:00", "2026-12-20T11:00:00+09:00"
edge = [
    dump(rec("R-2001", "TYO-A", "C-JPY-2", "2026-12-20t10:00:00z", "2026-12-20T11:00:00Z", 1)),
    dump(rec("R-2002", "TYO-A", "C-JPY-2", "2026-12-20T10:00:00.123456789+09:00", "2026-12-20T11:00:00.5+09:00", 1)),
    dump(rec("R-2003", "TYO-A", "C-JPY-2", "2026-12-20T10:00:00-00:00", "2026-12-20T11:00:00-00:00", 1)),
    dump(rec("R-2004", "TYO-A", "C-JPY-2", "2026-12-20T10:00:00+05:45", "2026-12-20T11:00:00+05:45", 1)),
    dump(rec("R-2005", "TYO-A", "C-JPY-2", "2028-02-29T10:00:00+09:00", "2028-02-29T11:00:00+09:00", 1)),
    "",
    dump(rec("R-2006", "TYO-A", "C-JPY-2", "2026-12-21T00:00:00+09:00", "2026-12-28T00:00:00+09:00", 1)),
    '  { "units" : 99 , "endedAt" : "%s" , "startedAt" : "%s" , "contractId" : "C-JPY-2" , '
    '"facilityId" : "TYO-A" , "recordId" : "R-2007" }  ' % (E, S),
    dump(rec("A" * 36, "TYO-A", "C-JPY-2", S, E, 1)),
]
write("usage-accept-edge.jsonl", edge)

# --- 拒否すべき行（1 行につき不備は 1 つ） ------------------------------------------
def base(n, **over):
    r = rec(f"R-{n}", "TYO-A", "C-JPY-2", S, E, 1)
    r.update(over)
    return r


def raw(n, units_literal):
    return ('{"recordId":"R-%d","facilityId":"TYO-A","contractId":"C-JPY-2","startedAt":"%s","endedAt":"%s","units":%s}'
            % (n, S, E, units_literal))


long_line = dump({k: v for k, v in base(1032).items() if k != "units"})[:-1] + "," + " " * 66000 + '"units":1}'
missing = {k: v for k, v in base(1008).items() if k != "endedAt"}
unknown = dict(base(1007), memo="x")

rejects = [
    (dump(base(1001)), None),
    (dump(base(1002)) + " x", "MALFORMED"),
    (dump(base(1003)) + " " + dump(base(9003)), "MALFORMED"),
    (raw(1004, "1")[:-1] + ',"units":2}', "MALFORMED"),
    (dump(base(1005))[:-10], "MALFORMED"),
    ("[" + dump(base(1006)) + "]", "MALFORMED"),
    (dump(unknown), "SCHEMA"),
    (dump(missing), "SCHEMA"),
    (raw(1009, "null"), "SCHEMA"),
    (raw(1010, '"2"'), "SCHEMA"),
    (raw(1011, "2.5"), "SCHEMA"),
    (dump(base(1012, recordId=1012)), "SCHEMA"),
    (dump(base(1013, units=0)), "VALUE"),
    (dump(base(1014, units=100)), "VALUE"),
    (dump(base(1015, recordId="R_1015!")), "VALUE"),
    (dump(base(1016, startedAt="2026-02-30T10:00:00+09:00", endedAt="2026-03-01T10:00:00+09:00")), "VALUE"),
    (dump(base(1017, startedAt="2026-12-20T10:00+09:00")), "VALUE"),
    (dump(base(1018, startedAt="2026-12-20T10:00:00")), "VALUE"),
    (dump(base(1019, startedAt="2026-12-20 10:00:00+09:00")), "VALUE"),
    (dump(base(1020, startedAt="2026-12-20T10:00:00+09:00", endedAt="2026-12-20T24:00:00+09:00")), "VALUE"),
    (dump(base(1021, endedAt="2026-12-20T10:59:60+09:00")), "VALUE"),
    (dump(base(1022, startedAt="2026-12-20T10:00:00+0900")), "VALUE"),
    (dump(base(1023, startedAt="2026-12-20T10:00:00+09:00 ")), "VALUE"),
    (dump(base(1024, endedAt=S)), "VALUE"),
    (dump(base(1025, endedAt="2026-12-20T01:59:59+01:00")), "VALUE"),
    (dump(base(1026, startedAt="2026-12-21T00:00:00+09:00", endedAt="2026-12-28T00:00:01+09:00")), "VALUE"),
    (dump(base(1027, facilityId="OSA-Z")), "VALUE"),
    (dump(base(1028, contractId="C-NONE")), "VALUE"),
    (dump(base(1001, startedAt="2026-12-22T10:00:00+09:00", endedAt="2026-12-22T11:00:00+09:00")), "VALUE"),
    ("", None),
    ("   \t", None),
    (long_line, "MALFORMED"),
    (dump(base(1033)), None),
    (raw(1034, "1e1"), "SCHEMA"),
    (dump(base(1035, startedAt="2025-02-29T10:00:00+09:00", endedAt="2025-03-01T10:00:00+09:00")), "VALUE"),
    (dump(base(1036, startedAt="2026-12-20T10:00:00.+09:00")), "VALUE"),
    (dump(base(1037, startedAt="2026-12-20T10:00:00.100+09:00", endedAt="2026-12-20T10:00:00.900+09:00")), "VALUE"),
]
write("usage-rejects.jsonl", [line for line, _ in rejects])
expected = [{"line": i + 1, "reason": reason} for i, (_, reason) in enumerate(rejects) if reason]
(out / "expected-rejects.json").write_text(
    json.dumps({"status": "REJECTED", "rejected": expected}, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
