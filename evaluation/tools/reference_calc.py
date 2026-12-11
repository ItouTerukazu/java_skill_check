#!/usr/bin/env python3
"""料金と請求書の期待値を、お題の仕様（scenario/SPEC.md 6章）から独立に算出する参照計算。

評価対象の Java 実装とは無関係に、仕様の計算規則だけを Python の Decimal と zoneinfo で
書き下したもの。受入確認スクリプト（run_acceptance.py）が期待値の算出に用いる。
評価対象の実装を見て、この計算を調整してはならない。
"""
from datetime import datetime, timedelta, time, timezone
from decimal import Decimal, ROUND_HALF_UP, ROUND_FLOOR
from zoneinfo import ZoneInfo

BOUNDARY_HOURS = (0, 8, 18, 22)


def band_of(local_dt):
    h = local_dt.hour
    if 8 <= h < 18:
        return "DAY"
    if 18 <= h < 22:
        return "EVENING"
    return "NIGHT"


def segments(start, end, zone):
    """[start, end) を現地暦日の境界と時間帯の境界で分割する。start・end は UTC の datetime。"""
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


def charge_lines(facility, start, end, units):
    """利用 [start, end) の明細を返す。各要素は start（UTC）、usageDate、band、amount（Decimal）。"""
    zone = ZoneInfo(facility["zone"])
    units = Decimal(units)
    lines = []
    for a, b, date, band in segments(start, end, zone):
        secs = Decimal(int((b - a).total_seconds()))
        amount = yen(Decimal(facility["rates"][band]) * units * secs / Decimal(3600), ROUND_HALF_UP)
        lines.append({"start": a, "usageDate": date.isoformat(), "band": band, "amount": amount})
    # 日額上限: 同一の利用・同一の現地暦日の合計が 上限額×台数 を超えた分を、開始の遅い明細から減額
    cap = Decimal(facility["dailyCap"]) * units
    for date in {l["usageDate"] for l in lines}:
        day_lines = sorted((l for l in lines if l["usageDate"] == date), key=lambda l: l["start"], reverse=True)
        excess = sum(l["amount"] for l in day_lines) - cap
        for l in day_lines:
            if excess <= 0:
                break
            cut = min(l["amount"], excess)
            l["amount"] -= cut
            excess -= cut
    return lines


def charge_json(lines):
    return {"total": str(sum(l["amount"] for l in lines)),
            "lines": [{"usageDate": l["usageDate"], "band": l["band"], "amount": str(l["amount"])} for l in lines]}


def invoice_amounts(tariff, contract, items, rate=None):
    """請求書の金額を返す。items は (予約ID, 作成順, 明細リスト) の列。"""
    lines = []
    for reservation_id, order, rlines in items:
        for l in rlines:
            lines.append(dict(l, reservationId=reservation_id, order=order))
    lines.sort(key=lambda l: (l["start"], l["order"]))
    subtotal = sum((l["amount"] for l in lines), Decimal(0))
    discount = min(Decimal(contract["discount"]), subtotal)
    # 割引の按分: 切り捨て後、端数の大きい順（同値は明細順）に 1 円ずつ配分
    shares, fractions = [], []
    for l in lines:
        exact = discount * l["amount"] / subtotal if subtotal > 0 else Decimal(0)
        floor = yen(exact, ROUND_FLOOR)
        shares.append(floor)
        fractions.append(exact - floor)
    rest = int(discount - sum(shares))
    for i in sorted(range(len(lines)), key=lambda i: (-fractions[i], i))[:rest]:
        shares[i] += 1
    tax = yen((subtotal - discount) * Decimal(tariff["taxRate"]), ROUND_FLOOR)
    total = subtotal - discount + tax
    currency = contract["billedCurrency"]
    if currency == "JPY":
        billed = str(total)
    else:
        billed = str((total / Decimal(rate)).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP))
    return {
        "subtotal": str(subtotal), "discount": str(discount), "tax": str(tax), "total": str(total),
        "billedCurrency": currency, "billedTotal": billed,
        "lines": [{"lineNo": n + 1, "reservationId": l["reservationId"], "usageDate": l["usageDate"],
                   "band": l["band"], "amount": str(l["amount"]), "discount": str(shares[n])}
                  for n, l in enumerate(lines)],
    }
