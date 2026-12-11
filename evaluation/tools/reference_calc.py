#!/usr/bin/env python3
"""受入ケースの期待値を、お題の仕様（scenario/SPEC.md）から独立に算出する参照計算。

Java 実装とは無関係に、仕様の計算規則だけを Python の Decimal と zoneinfo で書き下したもの。
評価対象の実装を見て期待値を調整してはならない。

使い方:
    python3 reference_calc.py TARIFF.json USAGE.jsonl RATE > expected.json

入力の利用実績は検証済み（全行が受理対象）であることを前提とする。入力検証は行わない。
"""
import json
import sys
from datetime import datetime, timedelta, time, timezone
from decimal import Decimal, ROUND_HALF_UP, ROUND_FLOOR
from zoneinfo import ZoneInfo

BOUNDARY_HOURS = (0, 8, 18, 22)


def parse_instant(text):
    t = text.strip().upper().replace("Z", "+00:00")
    if "." in t:
        head, rest = t.split(".", 1)
        sign = "+" if "+" in rest else "-"
        offset = rest[rest.index(sign):]
        t = head + offset  # 秒未満は切り捨て
    if t.endswith("-00:00"):
        t = t[:-6] + "+00:00"
    return datetime.fromisoformat(t).astimezone(timezone.utc)


def band_of(local_dt):
    h = local_dt.hour
    if 8 <= h < 18:
        return "DAY"
    if 18 <= h < 22:
        return "EVENING"
    return "NIGHT"


def segments(start, end, zone):
    """[start, end) を現地暦日と時間帯の境界で分割する。"""
    cuts = set()
    day = start.astimezone(zone).date() - timedelta(days=1)
    last = end.astimezone(zone).date() + timedelta(days=1)
    while day <= last:
        for h in BOUNDARY_HOURS:
            instant = datetime.combine(day, time(h), tzinfo=zone).astimezone(timezone.utc)
            if start < instant < end:
                cuts.add(instant)
        day += timedelta(days=1)
    points = [start] + sorted(cuts) + [end]
    for a, b in zip(points, points[1:]):
        local = a.astimezone(zone)
        yield a, b, local.date(), band_of(local)


def yen(value, mode):
    return value.quantize(Decimal("1"), rounding=mode)


def main():
    tariff = json.load(open(sys.argv[1], encoding="utf-8"))
    usage = [json.loads(line) for line in open(sys.argv[2], encoding="utf-8") if line.strip()]
    rate = Decimal(sys.argv[3])
    facilities = {f["facilityId"]: f for f in tariff["facilities"]}
    contracts = {c["contractId"]: c for c in tariff["contracts"]}
    tax_rate = Decimal(tariff["taxRate"])

    per_contract = {}
    for rec in usage:
        fac = facilities[rec["facilityId"]]
        zone = ZoneInfo(fac["zone"])
        units = Decimal(rec["units"])
        start, end = parse_instant(rec["startedAt"]), parse_instant(rec["endedAt"])
        lines = []
        for a, b, date, band in segments(start, end, zone):
            secs = Decimal(int((b - a).total_seconds()))
            amount = yen(Decimal(fac["rates"][band]) * units * secs / Decimal(3600), ROUND_HALF_UP)
            lines.append({"start": a, "recordId": rec["recordId"], "usageDate": date, "band": band, "amount": amount})
        # 日額上限: 同一レコード・同一現地暦日の合計が 上限額×台数 を超えた分を、開始の遅い明細から減額
        cap = Decimal(fac["dailyCap"]) * units
        for date in {l["usageDate"] for l in lines}:
            day_lines = sorted((l for l in lines if l["usageDate"] == date), key=lambda l: l["start"], reverse=True)
            excess = sum(l["amount"] for l in day_lines) - cap
            for l in day_lines:
                if excess <= 0:
                    break
                cut = min(l["amount"], excess)
                l["amount"] -= cut
                excess -= cut
        per_contract.setdefault(rec["contractId"], []).extend(lines)

    invoices = []
    for contract_id in sorted(per_contract):
        lines = sorted(per_contract[contract_id], key=lambda l: (l["start"], l["recordId"]))
        subtotal = sum(l["amount"] for l in lines)
        discount = min(Decimal(contracts[contract_id]["discount"]), subtotal)
        # 割引の按分: 切り捨て後、端数の大きい順（同値は明細順）に 1 円ずつ配分
        shares, fractions = [], []
        for l in lines:
            exact = discount * l["amount"] / subtotal if subtotal > 0 else Decimal(0)
            floor = yen(exact, ROUND_FLOOR)
            shares.append(floor)
            fractions.append(exact - floor)
        rest = int(discount - sum(shares))
        order = sorted(range(len(lines)), key=lambda i: (-fractions[i], i))
        for i in order[:rest]:
            shares[i] += 1
        tax = yen((subtotal - discount) * tax_rate, ROUND_FLOOR)
        total = subtotal - discount + tax
        currency = contracts[contract_id]["billedCurrency"]
        if currency == "JPY":
            billed = str(total)
        else:
            billed = str((total / rate).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP))
        invoices.append({
            "contractId": contract_id,
            "subtotal": str(subtotal), "discount": str(discount), "tax": str(tax), "total": str(total),
            "billedCurrency": currency, "billedTotal": billed,
            "lines": [{"lineNo": n + 1, "recordId": l["recordId"], "usageDate": l["usageDate"].isoformat(),
                       "band": l["band"], "amount": str(l["amount"]), "discount": str(shares[n])}
                      for n, l in enumerate(lines)],
        })
    json.dump({"invoices": invoices}, sys.stdout, ensure_ascii=False, indent=2)
    print()


if __name__ == "__main__":
    main()
