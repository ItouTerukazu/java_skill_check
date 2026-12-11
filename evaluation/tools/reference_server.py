#!/usr/bin/env python3
"""お題の仕様（scenario/SPEC.md）の参照サーバ。

受入確認スクリプト（run_acceptance.py）自体が正しく動くことを確かめるための、仕様の最小の写しである。
評価対象の実装の手本ではなく、採点にも使わない。全要求を1つのロックで直列に処理し、
参照系の応答は要求のたびに全イベントから導出する（参照用データを別に持たない）。

    python3 reference_server.py --server.port=18081 --app.data-dir=DIR --app.tariff-file=tariff.json \
        [--app.rate-url=URL] [--app.rate-timeout-ms=2000]
"""
import json
import os
import re
import sys
import threading
import urllib.parse
import urllib.request
import uuid
from datetime import date, datetime, timedelta, timezone
from decimal import Decimal, InvalidOperation
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from zoneinfo import ZoneInfo

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import reference_calc as calc  # noqa: E402

OPTS = dict(a[2:].split("=", 1) for a in sys.argv[1:] if a.startswith("--") and "=" in a)
PORT = int(OPTS["server.port"])
DATA_DIR = OPTS["app.data-dir"]
TARIFF = json.load(open(OPTS["app.tariff-file"], encoding="utf-8"))
RATE_URL = OPTS.get("app.rate-url")
RATE_TIMEOUT = int(OPTS.get("app.rate-timeout-ms", "2000")) / 1000
FACILITIES = {f["facilityId"]: f for f in TARIFF["facilities"]}
CONTRACTS = {c["contractId"]: c for c in TARIFF["contracts"]}
BILLING_ZONE = ZoneInfo(TARIFF["billingZone"])
STATE_FILE = os.path.join(DATA_DIR, "state.json")
LOCK = threading.Lock()
WEEK = 604800

events = []   # {sequence, streamType, streamId, version, type, data, occurredAt}
idem = {}     # key -> {fingerprint, status, headers, body}

TITLES = {400: "Bad Request", 404: "Not Found", 409: "Conflict", 412: "Precondition Failed",
          422: "Unprocessable Content", 428: "Precondition Required", 503: "Service Unavailable"}
RFC3339 = re.compile(r"^(\d{4})-(\d{2})-(\d{2})[Tt](\d{2}):(\d{2}):(\d{2})(\.\d{1,9})?([Zz]|[+-]\d{2}:\d{2})$")
KEY = re.compile(r"^[A-Za-z0-9-]{1,64}$")


class Problem(Exception):
    def __init__(self, status, code, detail=""):
        self.status, self.code, self.detail = status, code, detail


def invalid(detail):
    return Problem(422, "invalid-request", detail)


# --- 時刻 -----------------------------------------------------------------------
def parse_time(text):
    m = RFC3339.match(text) if isinstance(text, str) else None
    if not m:
        raise invalid("時刻の形式が不正")
    y, mo, d, h, mi, s = (int(m.group(i)) for i in range(1, 7))
    try:
        date(y, mo, d)
    except ValueError:
        raise invalid("実在しない日付")
    if h > 23 or mi > 59 or s > 59:
        raise invalid("時・分・秒が範囲外")
    off = m.group(8)
    delta = 0
    if off not in ("Z", "z"):
        oh, om = int(off[1:3]), int(off[4:6])
        if oh > 23 or om > 59:
            raise invalid("時差が範囲外")
        delta = (oh * 3600 + om * 60) * (1 if off[0] == "+" else -1)
    return int((datetime(y, mo, d, h, mi, s, tzinfo=timezone.utc) - timedelta(seconds=delta)).timestamp())


def fmt(epoch):
    return None if epoch is None else datetime.fromtimestamp(epoch, timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def utc(epoch):
    return datetime.fromtimestamp(epoch, timezone.utc)


def billing_month(epoch):
    return utc(epoch).astimezone(BILLING_ZONE).strftime("%Y-%m")


# --- 要求本文 -------------------------------------------------------------------
def parse_body(raw):
    def pairs_hook(pairs):
        keys = [k for k, _ in pairs]
        if len(keys) != len(set(keys)):
            raise ValueError("duplicate property")
        return dict(pairs)

    def reject(_):
        raise ValueError("constant")

    try:
        obj = json.loads(raw.decode("utf-8"), object_pairs_hook=pairs_hook, parse_constant=reject)
    except (ValueError, UnicodeDecodeError):
        raise Problem(400, "malformed-request", "JSON として解釈できない")
    if not isinstance(obj, dict):
        raise Problem(400, "malformed-request", "JSON オブジェクトでない")
    return obj


def check_fields(obj, spec):
    for name in obj:
        if name not in spec:
            raise invalid(f"定義されていないプロパティ: {name}")
    for name, kind in spec.items():
        if obj.get(name) is None:
            raise invalid(f"必須プロパティがない: {name}")
        if kind == "str" and not isinstance(obj[name], str):
            raise invalid(f"型が不一致: {name}")
        if kind == "int" and type(obj[name]) is not int:
            raise invalid(f"型が不一致: {name}")


def period_of(obj):
    start, end = parse_time(obj["startAt"]), parse_time(obj["endAt"])
    if not start < end or end - start > WEEK:
        raise invalid("予約期間が不正")
    if not 1 <= obj["units"] <= 99:
        raise invalid("台数が範囲外")
    return start, end, obj["units"]


# --- イベントと状態の導出 -------------------------------------------------------
def save():
    os.makedirs(DATA_DIR, exist_ok=True)
    tmp = STATE_FILE + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump({"events": events, "idem": idem}, f)
    os.replace(tmp, STATE_FILE)


def load():
    if os.path.exists(STATE_FILE):
        state = json.load(open(STATE_FILE, encoding="utf-8"))
        events.extend(state["events"])
        idem.update(state["idem"])


def stream(stream_id):
    return [e for e in events if e["streamId"] == stream_id]


def append(new):
    """new: [(streamType, streamId, type, data)]。まとめて追記する。"""
    now = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    for stream_type, stream_id, etype, data in new:
        events.append({"sequence": len(events) + 1, "streamType": stream_type, "streamId": stream_id,
                       "version": len(stream(stream_id)) + 1, "type": etype, "data": data, "occurredAt": now})
    save()


def fold(stream_events):
    r = None
    for e in stream_events:
        d, t = e["data"], e["type"]
        if t == "ReservationCreated":
            r = dict(d, reservationId=e["streamId"], status="RESERVED", checkedInAt=None, checkedOutAt=None,
                     charge=None, invoiceId=None, order=e["sequence"])
        elif t == "ReservationPeriodChanged":
            r.update(d)
        elif t == "ReservationCancelled":
            r["status"] = "CANCELLED"
        elif t == "ReservationCheckedIn":
            r.update(status="IN_USE", checkedInAt=d["at"])
        elif t == "ReservationCheckedOut":
            r.update(status="COMPLETED", checkedOutAt=d["at"], charge=d["charge"])
        elif t == "ReservationBilled":
            r.update(status="BILLED", invoiceId=d["invoiceId"])
        r["version"] = e["version"]
    return r


def reservation(rid, version=None):
    evs = [e for e in stream(rid) if e["streamType"] == "reservation"]
    if not evs:
        raise Problem(404, "not-found", "予約が存在しない")
    if version is not None:
        if version > len(evs):
            raise Problem(404, "not-found", "その版は存在しない")
        evs = evs[:version]
    return fold(evs)


def all_reservations():
    ids = []
    for e in events:
        if e["type"] == "ReservationCreated":
            ids.append(e["streamId"])
    return [reservation(i) for i in ids]


def view(r):
    return {"reservationId": r["reservationId"], "version": r["version"], "status": r["status"],
            "facilityId": r["facilityId"], "contractId": r["contractId"],
            "startAt": fmt(r["startAt"]), "endAt": fmt(r["endAt"]), "units": r["units"],
            "checkedInAt": fmt(r["checkedInAt"]), "checkedOutAt": fmt(r["checkedOutAt"]),
            "charge": r["charge"], "invoiceId": r["invoiceId"]}


def occupied(facility_id, exclude=None):
    return [r for r in all_reservations()
            if r["facilityId"] == facility_id and r["status"] in ("RESERVED", "IN_USE")
            and r["reservationId"] != exclude]


def check_capacity(facility_id, start, end, units, exclude=None):
    others = occupied(facility_id, exclude)
    points = {start} | {o["startAt"] for o in others if start < o["startAt"] < end}
    for p in points:
        used = sum(o["units"] for o in others if o["startAt"] <= p < o["endAt"])
        if used + units > FACILITIES[facility_id]["capacity"]:
            raise Problem(409, "capacity-exceeded", "設備の台数を超える")


def invoices():
    return {e["streamId"]: e["data"] for e in events if e["type"] == "InvoiceIssued"}


# --- 為替レート -----------------------------------------------------------------
def fetch_rate():
    try:
        if not RATE_URL:
            raise ValueError("no rate url")
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
        with opener.open(RATE_URL + "?base=USD&quote=JPY", timeout=RATE_TIMEOUT) as resp:
            if resp.status != 200:
                raise ValueError("status")
            rate = Decimal(json.loads(resp.read().decode("utf-8"))["rate"])
        if not rate.is_finite() or rate <= 0:
            raise ValueError("rate")
        return rate
    except (OSError, ValueError, KeyError, TypeError, InvalidOperation):
        raise Problem(503, "rate-unavailable", "為替レートを取得できない")


# --- 処理 -----------------------------------------------------------------------
def idempotent(headers, body_obj, endpoint, action):
    key = headers.get("Idempotency-Key")
    fingerprint = endpoint + json.dumps(body_obj, sort_keys=True)
    if key in idem:
        if idem[key]["fingerprint"] != fingerprint:
            raise Problem(422, "idempotency-key-reuse", "冪等キーが異なる内容の要求に使われた")
        rec = idem[key]
        return rec["status"], rec["headers"], rec["body"]
    status, resp_headers, body = action()
    idem[key] = {"fingerprint": fingerprint, "status": status, "headers": resp_headers, "body": body}
    save()
    return status, resp_headers, body


def require_key(headers):
    if not KEY.match(headers.get("Idempotency-Key") or ""):
        raise Problem(400, "idempotency-key-required", "冪等キーがない、または形式が不正")


def require_if_match(headers):
    value = headers.get("If-Match")
    if value is None:
        raise Problem(428, "precondition-required", "If-Match が必要")
    m = re.match(r'^"(\d+)"$', value.strip())
    return int(m.group(1)) if m else -1


def with_version(rid, expected):
    r = reservation(rid)
    if r["version"] != expected:
        raise Problem(412, "version-mismatch", "版が一致しない")
    return r


def ok(r):
    return 200, {"ETag": f'"{r["version"]}"'}, view(r)


def create_reservation(headers, raw):
    require_key(headers)
    obj = parse_body(raw)
    check_fields(obj, {"facilityId": "str", "contractId": "str", "startAt": "str", "endAt": "str", "units": "int"})
    start, end, units = period_of(obj)
    if obj["facilityId"] not in FACILITIES or obj["contractId"] not in CONTRACTS:
        raise invalid("未登録の設備または契約")

    def action():
        check_capacity(obj["facilityId"], start, end, units)
        rid = str(uuid.uuid4())
        append([("reservation", rid, "ReservationCreated",
                 {"facilityId": obj["facilityId"], "contractId": obj["contractId"],
                  "startAt": start, "endAt": end, "units": units})])
        r = reservation(rid)
        return 201, {"Location": f"/reservations/{rid}", "ETag": '"1"'}, view(r)

    return idempotent(headers, obj, "POST /reservations", action)


def change_period(rid, headers, raw):
    expected = require_if_match(headers)
    obj = parse_body(raw)
    check_fields(obj, {"startAt": "str", "endAt": "str", "units": "int"})
    start, end, units = period_of(obj)
    r = with_version(rid, expected)
    if r["status"] != "RESERVED":
        raise Problem(409, "invalid-state", "予約済みの状態でのみ変更できる")
    if (r["startAt"], r["endAt"], r["units"]) == (start, end, units):
        return ok(r)
    check_capacity(r["facilityId"], start, end, units, exclude=rid)
    append([("reservation", rid, "ReservationPeriodChanged", {"startAt": start, "endAt": end, "units": units})])
    return ok(reservation(rid))


def cancel(rid, headers, _raw):
    r = with_version(rid, require_if_match(headers))
    if r["status"] != "RESERVED":
        raise Problem(409, "invalid-state", "予約済みの状態でのみ取り消せる")
    append([("reservation", rid, "ReservationCancelled", {})])
    return ok(reservation(rid))


def at_of(raw):
    obj = parse_body(raw)
    check_fields(obj, {"at": "str"})
    return parse_time(obj["at"])


def check_in(rid, headers, raw):
    expected = require_if_match(headers)
    at = at_of(raw)
    r = with_version(rid, expected)
    if r["status"] != "RESERVED":
        raise Problem(409, "invalid-state", "予約済みの状態でのみ利用開始を記録できる")
    if not r["startAt"] <= at < r["endAt"]:
        raise invalid("利用開始時刻が予約期間外")
    append([("reservation", rid, "ReservationCheckedIn", {"at": at})])
    return ok(reservation(rid))


def check_out(rid, headers, raw):
    expected = require_if_match(headers)
    at = at_of(raw)
    r = with_version(rid, expected)
    if r["status"] != "IN_USE":
        raise Problem(409, "invalid-state", "利用中の状態でのみ利用終了を記録できる")
    if not r["checkedInAt"] < at <= r["checkedInAt"] + WEEK:
        raise invalid("利用終了時刻が不正")
    if any(i["contractId"] == r["contractId"] and i["month"] == billing_month(at) for i in invoices().values()):
        raise Problem(409, "period-closed", "請求書を発行済みの月")
    lines = calc.charge_lines(FACILITIES[r["facilityId"]], utc(r["checkedInAt"]), utc(at), r["units"])
    append([("reservation", rid, "ReservationCheckedOut", {"at": at, "charge": calc.charge_json(lines)})])
    return ok(reservation(rid))


def availability(facility_id, query):
    try:
        start, end = parse_time(query["from"][0]), parse_time(query["to"][0])
    except (KeyError, IndexError):
        raise invalid("from と to が必要")
    if not start < end or end - start > 31 * 86400:
        raise invalid("期間が不正")
    if facility_id not in FACILITIES:
        raise Problem(404, "not-found", "設備が存在しない")
    cap = FACILITIES[facility_id]["capacity"]
    others = occupied(facility_id)
    points = sorted({start, end} | {t for o in others for t in (o["startAt"], o["endAt"]) if start < t < end})
    slots = []
    for a, b in zip(points, points[1:]):
        used = sum(o["units"] for o in others if o["startAt"] <= a < o["endAt"])
        if slots and slots[-1]["reservedUnits"] == used:
            slots[-1]["to"] = fmt(b)
        else:
            slots.append({"from": fmt(a), "to": fmt(b), "reservedUnits": used, "remainingUnits": cap - used})
    return 200, {}, {"facilityId": facility_id, "capacity": cap, "slots": slots}


def issue_invoice(headers, raw):
    require_key(headers)
    obj = parse_body(raw)
    check_fields(obj, {"contractId": "str", "month": "str"})
    if not re.match(r"^\d{4}-(0[1-9]|1[0-2])$", obj["month"]) or obj["contractId"] not in CONTRACTS:
        raise invalid("契約または月が不正")

    def action():
        contract = CONTRACTS[obj["contractId"]]
        if any(i["contractId"] == obj["contractId"] and i["month"] == obj["month"] for i in invoices().values()):
            raise Problem(409, "already-invoiced", "請求書を発行済み")
        targets = [r for r in all_reservations()
                   if r["contractId"] == obj["contractId"] and r["status"] == "COMPLETED"
                   and billing_month(r["checkedOutAt"]) == obj["month"]]
        if not targets:
            raise Problem(422, "nothing-to-bill", "請求対象の予約がない")
        rate = fetch_rate() if contract["billedCurrency"] == "USD" else None
        items = [(r["reservationId"], r["order"],
                  calc.charge_lines(FACILITIES[r["facilityId"]], utc(r["checkedInAt"]), utc(r["checkedOutAt"]), r["units"]))
                 for r in targets]
        invoice_id = str(uuid.uuid4())
        invoice = dict({"invoiceId": invoice_id, "contractId": obj["contractId"], "month": obj["month"]},
                       **calc.invoice_amounts(TARIFF, contract, items, rate))
        append([("invoice", invoice_id, "InvoiceIssued", invoice)] +
               [("reservation", r["reservationId"], "ReservationBilled", {"invoiceId": invoice_id}) for r in targets])
        return 201, {"Location": f"/invoices/{invoice_id}"}, invoice

    return idempotent(headers, obj, "POST /invoices", action)


def admin_events(query):
    try:
        after = int(query.get("after", ["0"])[0])
        limit = int(query.get("limit", ["100"])[0])
    except ValueError:
        raise invalid("after・limit が不正")
    if after < 0 or not 1 <= limit <= 1000:
        raise invalid("after・limit が範囲外")
    page = [e for e in events if e["sequence"] > after][:limit]
    return 200, {}, {"events": [{k: e[k] for k in ("sequence", "streamType", "streamId", "version", "type")}
                                for e in page]}


def route(method, path, query, headers, raw):
    parts = [p for p in path.split("/") if p]
    if method == "GET" and parts == ["health"]:
        return 200, {}, {"status": "UP"}
    if method == "POST" and parts == ["reservations"]:
        return create_reservation(headers, raw)
    if len(parts) >= 2 and parts[0] == "reservations":
        rid = parts[1]
        if method == "GET" and len(parts) == 2:
            version = None
            if "version" in query:
                if not re.match(r"^[1-9]\d*$", query["version"][0]):
                    raise invalid("版が不正")
                version = int(query["version"][0])
            r = reservation(rid, version)
            return 200, ({"ETag": f'"{r["version"]}"'} if version is None else {}), view(r)
        if method == "GET" and parts[2:] == ["events"]:
            evs = [e for e in stream(rid) if e["streamType"] == "reservation"]
            if not evs:
                raise Problem(404, "not-found", "予約が存在しない")
            return 200, {}, {"events": [{"version": e["version"], "type": e["type"], "occurredAt": e["occurredAt"]}
                                        for e in evs]}
        commands = {("PUT", "period"): change_period, ("POST", "cancel"): cancel,
                    ("POST", "check-in"): check_in, ("POST", "check-out"): check_out}
        if len(parts) == 3 and (method, parts[2]) in commands:
            return commands[(method, parts[2])](rid, headers, raw)
    if method == "GET" and len(parts) == 3 and parts[0] == "facilities" and parts[2] == "availability":
        return availability(parts[1], query)
    if method == "POST" and parts == ["invoices"]:
        return issue_invoice(headers, raw)
    if method == "GET" and len(parts) == 2 and parts[0] == "invoices":
        if parts[1] not in invoices():
            raise Problem(404, "not-found", "請求書が存在しない")
        return 200, {}, invoices()[parts[1]]
    if method == "GET" and parts == ["admin", "events"]:
        return admin_events(query)
    if method == "POST" and parts == ["admin", "projections", "rebuild"]:
        return 200, {}, {"eventsProcessed": len(events)}
    raise Problem(404, "not-found", "対象が存在しない")


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def handle_any(self):
        url = urllib.parse.urlsplit(self.path)
        raw = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        content_type = "application/json"
        try:
            with LOCK:
                status, headers, body = route(self.command, url.path, urllib.parse.parse_qs(url.query),
                                              self.headers, raw)
        except Problem as p:
            status, headers, content_type = p.status, {}, "application/problem+json"
            body = {"type": "about:blank", "title": TITLES[p.status], "status": p.status,
                    "code": p.code, "detail": p.detail}
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(data)))
        for k, v in headers.items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(data)

    do_GET = do_POST = do_PUT = handle_any

    def log_message(self, *_):
        pass


if __name__ == "__main__":
    load()
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
