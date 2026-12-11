#!/usr/bin/env python3
"""受入確認スクリプト。お題の仕様（scenario/SPEC.md）に対する受入ケースを、起動したサービスへ HTTP で実行する。

    python3 run_acceptance.py --jar IMPL/build/libs/facility-service.jar --out result.json
                              [--work DIR] [--port 18081] [--stub-port 18080]

--jar を指定すると、仕様書 2.1節の引数を付けて java -jar で起動する。
起動コマンドを直接指定する場合は、--jar の代わりに --app-cmd を用いる。次の置換子を使う。
    {port} 待受ポート  {data} データ保存先  {tariff} 料金表ファイル
    {rate_url} 為替レート取得 URL  {rate_timeout} 為替レート取得の期限（ミリ秒）
例:
    --app-cmd 'java -jar IMPL/build/libs/facility-service.jar --server.port={port} --app.data-dir={data}
               --app.tariff-file={tariff} --app.rate-url={rate_url} --app.rate-timeout-ms={rate_timeout}'

期待値は仕様書の条文と reference_calc.py（仕様から独立に書いた参照計算）から定める。
評価対象の実装を見て、ケースや期待値を変更してはならない。
"""
import argparse
import http.client
import json
import os
import shlex
import socket
import subprocess
import sys
import tempfile
import threading
import time
import traceback
from datetime import datetime, timezone

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import reference_calc as calc  # noqa: E402

TARIFF_FILE = os.path.join(HERE, "..", "fixtures", "tariff.json")
TARIFF = json.load(open(TARIFF_FILE, encoding="utf-8"))
FACILITIES = {f["facilityId"]: f for f in TARIFF["facilities"]}
CONTRACTS = {c["contractId"]: c for c in TARIFF["contracts"]}
RATE = "151.2345"
RATE_TIMEOUT_MS = 1000

CASES = []
RESULTS = {}


class Ctx:
    args = None
    app = None
    stub = None
    stub_log = None
    data_dir = None
    seq = 0
    reservations = {}   # 予約ID -> 作成順
    invoices = {}       # 名前 -> 請求書ID
    named = {}          # 名前 -> 予約ID
    saved = {}


C = Ctx()


class Resp:
    def __init__(self, status, headers, text):
        self.status, self.headers, self.text = status, headers, text
        try:
            self.json = json.loads(text) if text else None
        except ValueError:
            self.json = None


def call(method, path, body=None, headers=None, raw=None, timeout=30):
    h = dict(headers or {})
    data = None
    if raw is not None:
        data = raw if isinstance(raw, bytes) else raw.encode("utf-8")
    elif body is not None:
        data = json.dumps(body).encode("utf-8")
    if data is not None:
        h.setdefault("Content-Type", "application/json")
    conn = http.client.HTTPConnection("127.0.0.1", C.args.port, timeout=timeout)
    try:
        conn.request(method, path, body=data, headers=h)
        r = conn.getresponse()
        text = r.read().decode("utf-8", errors="replace")
        return Resp(r.status, {k.lower(): v for k, v in r.getheaders()}, text)
    finally:
        conn.close()


def check(cond, message):
    if not cond:
        raise AssertionError(message)


def expect(resp, status, code=None):
    got = (resp.json or {}).get("code") if isinstance(resp.json, dict) else None
    check(resp.status == status and (code is None or got == code),
          f"期待 {status} {code or ''} / 実際 {resp.status} {got or ''} {resp.text[:200]}")
    return resp


def eventually(fn, timeout=1.0):
    """参照への反映（仕様 3.7節: 1 秒以内）を待って fn を評価する。"""
    deadline = time.time() + timeout
    while True:
        try:
            return fn()
        except AssertionError:
            if time.time() >= deadline:
                raise
            time.sleep(0.05)


def key(prefix="k"):
    C.seq += 1
    return f"{prefix}-{os.getpid()}-{C.seq}"


def parallel(fns):
    barrier = threading.Barrier(len(fns))
    out = [None] * len(fns)

    def run(i):
        barrier.wait()
        try:
            out[i] = fns[i]()
        except Exception as ex:  # noqa: BLE001
            out[i] = ex

    threads = [threading.Thread(target=run, args=(i,)) for i in range(len(fns))]
    for t in threads:
        t.start()
    for t in threads:
        t.join()
    return out


def instant(text):
    """受入ケースが用いる整形式の時刻を UTC の datetime にする（秒未満は切り捨て）。"""
    t = text.strip().upper().replace("Z", "+00:00")
    if "." in t:
        head, rest = t.split(".", 1)
        sign = "+" if "+" in rest else "-"
        t = head + rest[rest.index(sign):]
    if t.endswith("-00:00"):
        t = t[:-6] + "+00:00"
    return datetime.fromisoformat(t).astimezone(timezone.utc)


def z(text):
    return instant(text).strftime("%Y-%m-%dT%H:%M:%SZ")


# --- サービスと代用サーバの起動・停止 -------------------------------------------
def port_open(port):
    with socket.socket() as s:
        s.settimeout(0.3)
        return s.connect_ex(("127.0.0.1", port)) == 0


def start_stub(*extra):
    stop_stub()
    C.stub = subprocess.Popen([sys.executable, os.path.join(HERE, "rate_stub.py"), "--port", str(C.args.stub_port),
                               "--rate", RATE, "--log", C.stub_log, *extra])
    for _ in range(100):
        if port_open(C.args.stub_port):
            return
        time.sleep(0.05)
    raise RuntimeError("為替レートの代用サーバを起動できない")


def stop_stub():
    if C.stub:
        C.stub.terminate()
        C.stub.wait()
        C.stub = None
        for _ in range(100):
            if not port_open(C.args.stub_port):
                break
            time.sleep(0.05)


def stub_hits():
    return sum(1 for _ in open(C.stub_log)) if os.path.exists(C.stub_log) else 0


def start_app():
    values = dict(port=C.args.port, data=C.data_dir, tariff=os.path.abspath(TARIFF_FILE),
                  rate_url=f"http://127.0.0.1:{C.args.stub_port}/rate", rate_timeout=RATE_TIMEOUT_MS)
    if C.args.jar:
        cmd = ["java", "-jar", os.path.abspath(C.args.jar), "--server.port={port}", "--app.data-dir={data}",
               "--app.tariff-file={tariff}", "--app.rate-url={rate_url}", "--app.rate-timeout-ms={rate_timeout}"]
        cmd = [part.format(**values) for part in cmd]
    else:
        cmd = shlex.split(C.args.app_cmd.format(**values), posix=os.name != "nt")
    log = open(os.path.join(C.args.work, "app.log"), "ab")
    C.app = subprocess.Popen(cmd, stdout=log, stderr=log)
    deadline = time.time() + C.args.startup_timeout
    while time.time() < deadline:
        if C.app.poll() is not None:
            raise RuntimeError(f"サービスが起動中に終了した（終了コード {C.app.returncode}）")
        try:
            r = call("GET", "/health", timeout=2)
            if r.status == 200 and (r.json or {}).get("status") == "UP":
                return
        except OSError:
            pass
        time.sleep(0.5)
    raise RuntimeError("サービスが起動しない")


def stop_app():
    """SIGTERM を送り、終了までの秒数を返す。10 秒で終了しなければ強制終了する。"""
    if not C.app:
        return None
    started = time.time()
    C.app.terminate()
    try:
        C.app.wait(timeout=10)
        elapsed = time.time() - started
    except subprocess.TimeoutExpired:
        C.app.kill()
        C.app.wait()
        elapsed = None
    C.app = None
    return elapsed


# --- 予約の操作 -----------------------------------------------------------------
def body_of(facility, contract, start, end, units):
    return {"facilityId": facility, "contractId": contract, "startAt": start, "endAt": end, "units": units}


def create(facility, contract, start, end, units, k=None, name=None):
    r = call("POST", "/reservations", body_of(facility, contract, start, end, units),
             {"Idempotency-Key": k or key()})
    if r.status == 201 and isinstance(r.json, dict) and "reservationId" in r.json:
        rid = r.json["reservationId"]
        C.reservations.setdefault(rid, len(C.reservations) + 1)
        if name:
            C.named[name] = rid
    return r


def command(rid, action, version, body=None, method="POST"):
    headers = {} if version is None else {"If-Match": f'"{version}"'}
    return call(method, f"/reservations/{rid}/{action}", body, headers)


def get_reservation(rid):
    return expect(call("GET", f"/reservations/{rid}"), 200).json


def reserved_at(facility, start, end):
    r = expect(call("GET", f"/facilities/{facility}/availability?from={z(start)}&to={z(end)}"), 200)
    return [(s["from"], s["to"], s["reservedUnits"], s["remainingUnits"]) for s in r.json["slots"]]


def expected_charge(facility, start, end, units):
    return calc.charge_json(calc.charge_lines(FACILITIES[facility], instant(start), instant(end), units))


def case(case_id, title):
    def deco(fn):
        CASES.append((case_id, title, fn))
        return fn
    return deco


# --- ケース ---------------------------------------------------------------------
J = "+09:00"
R01_BODY = body_of("TYO-A", "C-JPY-3", "2026-12-14T10:00:00+09:00", "2026-12-14T12:00:00+09:00", 1)


@case("H01", "起動後に /health が UP を返す")
def h01():
    r = expect(call("GET", "/health"), 200)
    check(r.json == {"status": "UP"}, f"本文が異なる: {r.text[:100]}")


@case("R01", "予約の作成（201、Location、ETag、時刻の UTC 表記）")
def r01():
    C.saved["r01_key"] = key("r01")
    r = call("POST", "/reservations", R01_BODY, {"Idempotency-Key": C.saved["r01_key"]})
    expect(r, 201)
    rid = r.json["reservationId"]
    C.reservations[rid] = len(C.reservations) + 1
    C.named["r01"] = rid
    C.saved["r01_resp"] = r
    check(r.headers.get("location", "").endswith(f"/reservations/{rid}"), f"Location: {r.headers.get('location')}")
    check(r.headers.get("etag") == '"1"', f"ETag: {r.headers.get('etag')}")
    want = {"reservationId": rid, "version": 1, "status": "RESERVED", "facilityId": "TYO-A", "contractId": "C-JPY-3",
            "startAt": "2026-12-14T01:00:00Z", "endAt": "2026-12-14T03:00:00Z", "units": 1,
            "checkedInAt": None, "checkedOutAt": None, "charge": None, "invoiceId": None}
    check(r.json == want, f"本文が異なる: {r.text[:300]}")


@case("R02", "予約の取得（作成時と同じ内容、ETag）")
def r02():
    rid = C.named["r01"]

    def look():
        r = expect(call("GET", f"/reservations/{rid}"), 200)
        check(r.json == C.saved["r01_resp"].json, "作成時の応答と異なる")
        check(r.headers.get("etag") == '"1"', f"ETag: {r.headers.get('etag')}")
    eventually(look)


def invalid_bodies():
    b = body_of("TYO-A", "C-JPY-3", "2026-12-13T10:00:00+09:00", "2026-12-13T11:00:00+09:00", 1)
    S, E = b["startAt"], b["endAt"]
    text = json.dumps(b)

    def w(**over):
        return json.dumps(dict(b, **over))

    def units(literal):
        return text.replace('"units": 1', f'"units": {literal}')

    M, I = (400, "malformed-request"), (422, "invalid-request")
    return [
        ("後続文字", text + " x", M), ("オブジェクトが2つ", text + " " + text, M),
        ("プロパティの重複", text[:-1] + ', "units": 2}', M), ("途中で切れた JSON", text[:-10], M),
        ("配列", "[" + text + "]", M), ("空の本文", "", M),
        ("未定義のプロパティ", w(memo="x"), I),
        ("必須項目なし", json.dumps({k: v for k, v in b.items() if k != "endAt"}), I),
        ("units が null", units("null"), I), ("units が文字列", units('"2"'), I),
        ("units が小数", units("2.5"), I), ("units が 2.0", units("2.0"), I), ("units が指数表記", units("1e1"), I),
        ("facilityId が数値", w(facilityId=123), I),
        ("units が 0", w(units=0), I), ("units が 100", w(units=100), I),
        ("2月30日", w(startAt="2026-02-30T10:00:00+09:00", endAt="2026-03-01T10:00:00+09:00"), I),
        ("平年の2月29日", w(startAt="2025-02-29T10:00:00+09:00", endAt="2025-03-01T10:00:00+09:00"), I),
        ("秒の省略", w(startAt="2026-12-13T10:00+09:00"), I), ("時差なし", w(startAt="2026-12-13T10:00:00"), I),
        ("区切りが空白", w(startAt="2026-12-13 10:00:00+09:00"), I),
        ("24時", w(endAt="2026-12-13T24:00:00+09:00"), I), ("秒が 60", w(endAt="2026-12-13T10:59:60+09:00"), I),
        ("時差にコロンなし", w(startAt="2026-12-13T10:00:00+0900"), I),
        ("時刻の末尾に空白", w(startAt=S + " "), I), ("空の小数秒", w(startAt="2026-12-13T10:00:00.+09:00"), I),
        ("開始と終了が同時刻", w(endAt=S), I),
        ("終了が開始より前（時差違い）", w(endAt="2026-12-13T01:59:59+01:00"), I),
        ("秒未満だけの差", w(startAt="2026-12-13T10:00:00.100+09:00", endAt="2026-12-13T10:00:00.900+09:00"), I),
        ("7日と1秒", w(startAt="2026-12-21T00:00:00+09:00", endAt="2026-12-28T00:00:01+09:00"), I),
        ("未登録の設備", w(facilityId="OSA-Z"), I), ("未登録の契約", w(contractId="C-NONE"), I),
    ]


@case("R03", "要求本文の検証（不正な本文 32 種をすべて正しいステータスとコードで拒否）")
def r03():
    before = total_events()
    wrong = []
    for name, raw, (status, code) in invalid_bodies():
        r = call("POST", "/reservations", raw=raw, headers={"Idempotency-Key": key("bad"),
                                                            "Content-Type": "application/json"})
        got = (r.json or {}).get("code") if isinstance(r.json, dict) else None
        if r.status == 201 and isinstance(r.json, dict) and "reservationId" in r.json:
            C.reservations.setdefault(r.json["reservationId"], len(C.reservations) + 1)
        if (r.status, got) != (status, code):
            wrong.append(f"{name}: 期待 {status} {code} / 実際 {r.status} {got}")
    total = len(invalid_bodies())
    RESULTS["R03"] = {"matched": total - len(wrong), "total": total}
    check(not wrong, f"{total - len(wrong)}/{total} 件一致。不一致: " + "; ".join(wrong))
    check(total_events() == before, "拒否した要求でイベントが記録されている")


@case("R04", "受理すべき境界値（小文字の t・z、小数秒、-00:00、+05:45、うるう日、7日ちょうど、空白と順序）")
def r04():
    items = [
        ("2026-12-20t10:00:00z", "2026-12-20T11:00:00Z", "2026-12-20T10:00:00Z", "2026-12-20T11:00:00Z"),
        ("2026-12-20T10:00:00.123456789+09:00", "2026-12-20T11:00:00.5+09:00", "2026-12-20T01:00:00Z", "2026-12-20T02:00:00Z"),
        ("2026-12-20T12:00:00-00:00", "2026-12-20T13:00:00-00:00", "2026-12-20T12:00:00Z", "2026-12-20T13:00:00Z"),
        ("2026-12-20T10:00:00+05:45", "2026-12-20T11:00:00+05:45", "2026-12-20T04:15:00Z", "2026-12-20T05:15:00Z"),
        ("2028-02-29T10:00:00+09:00", "2028-02-29T11:00:00+09:00", "2028-02-29T01:00:00Z", "2028-02-29T02:00:00Z"),
        ("2026-12-21T00:00:00+09:00", "2026-12-28T00:00:00+09:00", "2026-12-20T15:00:00Z", "2026-12-27T15:00:00Z"),
    ]
    wrong = []
    for start, end, want_start, want_end in items:
        r = create("TYO-A", "C-JPY-3", start, end, 1)
        if r.status != 201 or (r.json["startAt"], r.json["endAt"]) != (want_start, want_end):
            wrong.append(f"{start}: {r.status} {r.text[:120]}")
    raw = ('  { "units" : 3 , "endAt" : "2027-06-01T11:00:00+09:00" , "startAt" : "2027-06-01T10:00:00+09:00" , '
           '"contractId" : "C-JPY-3" , "facilityId" : "TYO-A" }  ')
    r = call("POST", "/reservations", raw=raw, headers={"Idempotency-Key": key(), "Content-Type": "application/json"})
    if r.status == 201:
        C.reservations.setdefault(r.json["reservationId"], len(C.reservations) + 1)
    else:
        wrong.append(f"空白と順序: {r.status} {r.text[:120]}")
    check(not wrong, "; ".join(wrong))


@case("R05", "冪等キーがない、または形式が不正な作成要求を 400 で拒否")
def r05():
    expect(call("POST", "/reservations", R01_BODY), 400, "idempotency-key-required")
    expect(call("POST", "/reservations", R01_BODY, {"Idempotency-Key": "a" * 65}), 400, "idempotency-key-required")
    expect(call("POST", "/reservations", R01_BODY, {"Idempotency-Key": "bad key!"}), 400, "idempotency-key-required")


@case("I01", "同じ冪等キー・同じ内容の再要求に、最初と同じ応答を返し、イベントを増やさない")
def i01():
    first = C.saved["r01_resp"]
    reordered = json.dumps(dict(reversed(list(R01_BODY.items()))), indent=2)
    r = call("POST", "/reservations", raw=reordered,
             headers={"Idempotency-Key": C.saved["r01_key"], "Content-Type": "application/json"})
    expect(r, 201)
    check(r.json == first.json, "本文が最初の応答と異なる")
    check(r.headers.get("location") == first.headers.get("location"), "Location が異なる")
    check(r.headers.get("etag") == '"1"', "ETag が異なる")
    evs = expect(call("GET", f"/reservations/{C.named['r01']}/events"), 200).json["events"]
    check(len(evs) == 1, f"イベントが {len(evs)} 件")


@case("I02", "同じ冪等キーで内容が異なる要求を 422 で拒否")
def i02():
    r = call("POST", "/reservations", dict(R01_BODY, units=2), {"Idempotency-Key": C.saved["r01_key"]})
    expect(r, 422, "idempotency-key-reuse")


@case("I03", "同じ冪等キーの同時要求 8 件で、予約が 1 件だけ作成され、全件に同じ応答を返す")
def i03():
    k = key("par")
    start, end = "2026-12-12T10:00:00+09:00", "2026-12-12T11:00:00+09:00"
    rs = parallel([lambda: create("TYO-A", "C-JPY-3", start, end, 1, k=k) for _ in range(8)])
    bad = [r for r in rs if isinstance(r, Exception) or r.status != 201]
    check(not bad, f"201 以外の応答が {len(bad)} 件: {[getattr(r, 'status', r) for r in bad][:3]}")
    ids = {r.json["reservationId"] for r in rs}
    check(len(ids) == 1, f"予約ID が {len(ids)} 種類")
    eventually(lambda: check(reserved_at("TYO-A", start, end) == [(z(start), z(end), 1, 2)], "占有台数が 1 でない"))


D15 = "2026-12-15T"


def t15(hhmm):
    return f"{D15}{hhmm}:00{J}"


@case("C01", "台数の制約（超過は 409、終了時刻ちょうどからの予約は受理）")
def c01():
    expect(create("TYO-A", "C-JPY-3", t15("10:00"), t15("12:00"), 2, name="c_a"), 201)
    expect(create("TYO-A", "C-JPY-3", t15("11:00"), t15("13:00"), 1, name="c_b"), 201)
    expect(create("TYO-A", "C-JPY-3", t15("11:30"), t15("12:00"), 1), 409, "capacity-exceeded")
    expect(create("TYO-A", "C-JPY-3", t15("12:00"), t15("13:00"), 1, name="c_d"), 201)
    expect(create("TYO-A", "C-JPY-3", t15("12:30"), t15("14:00"), 2), 409, "capacity-exceeded")
    expect(create("TYO-A", "C-JPY-3", t15("13:00"), t15("14:00"), 2, name="c_f"), 201)


@case("C02", "空き状況（占有台数の変化点で区切り、同じ台数の隣接区間をまとめる）")
def c02():
    want = [("2026-12-15T00:00:00Z", "2026-12-15T01:00:00Z", 0, 3), ("2026-12-15T01:00:00Z", "2026-12-15T02:00:00Z", 2, 1),
            ("2026-12-15T02:00:00Z", "2026-12-15T03:00:00Z", 3, 0), ("2026-12-15T03:00:00Z", "2026-12-15T05:00:00Z", 2, 1),
            ("2026-12-15T05:00:00Z", "2026-12-15T06:00:00Z", 0, 3)]

    def look():
        got = reserved_at("TYO-A", t15("09:00"), t15("15:00"))
        check(got == want, f"slots が異なる: {got}")
    eventually(look)
    r = expect(call("GET", f"/facilities/TYO-A/availability?from={z(t15('09:00'))}&to={z(t15('15:00'))}"), 200)
    check(r.json.get("facilityId") == "TYO-A" and r.json.get("capacity") == 3, "facilityId・capacity が異なる")
    expect(call("GET", "/facilities/OSA-Z/availability?from=2026-12-15T00:00:00Z&to=2026-12-15T01:00:00Z"), 404, "not-found")
    expect(call("GET", "/facilities/TYO-A/availability?from=2026-12-15T01:00:00Z&to=2026-12-15T01:00:00Z"), 422, "invalid-request")


@case("C03", "残り 1 台の枠への同時予約 10 件で、成功が 1 件だけ")
def c03():
    start, end = t15("16:00"), t15("17:00")
    expect(create("TYO-A", "C-JPY-3", start, end, 2), 201)
    rs = parallel([lambda: create("TYO-A", "C-JPY-3", start, end, 1) for _ in range(10)])
    statuses = sorted(getattr(r, "status", 0) for r in rs)
    codes = {(r.json or {}).get("code") for r in rs if getattr(r, "status", 0) == 409}
    check(statuses == [201] + [409] * 9 and codes == {"capacity-exceeded"}, f"応答: {statuses} {codes}")
    eventually(lambda: check(reserved_at("TYO-A", start, end) == [(z(start), z(end), 3, 0)], "占有台数が 3 でない"))


@case("C04", "取消しで台数が解放され、空き状況に反映される")
def c04():
    r = expect(command(C.named["c_a"], "cancel", 1), 200)
    check(r.json["status"] == "CANCELLED" and r.json["version"] == 2 and r.headers.get("etag") == '"2"',
          f"取消し後の予約: {r.text[:200]}")
    expect(create("TYO-A", "C-JPY-3", t15("11:30"), t15("12:00"), 1), 201)
    want = [(z(t15("10:00")), z(t15("11:00")), 0, 3), (z(t15("11:00")), z(t15("11:30")), 1, 2),
            (z(t15("11:30")), z(t15("12:00")), 2, 1)]
    eventually(lambda: check(reserved_at("TYO-A", t15("10:00"), t15("12:00")) == want, "空き状況が異なる"))


@case("C05", "予約期間の変更（自身の占有を除いた判定、超過は 409、同一内容は版を進めない）")
def c05():
    d = "2026-12-17T"
    p = expect(create("TYO-A", "C-JPY-3", f"{d}10:00:00{J}", f"{d}11:00:00{J}", 1, name="p"), 201).json["reservationId"]
    expect(create("TYO-A", "C-JPY-3", f"{d}11:00:00{J}", f"{d}12:00:00{J}", 2, name="q"), 201)
    longer = {"startAt": f"{d}10:00:00{J}", "endAt": f"{d}12:00:00{J}", "units": 1}
    r = expect(command(p, "period", 1, longer, "PUT"), 200)
    check(r.json["version"] == 2 and r.json["endAt"] == "2026-12-17T03:00:00Z", f"変更後: {r.text[:200]}")
    expect(command(p, "period", 2, dict(longer, units=2), "PUT"), 409, "capacity-exceeded")
    same = {"startAt": "2026-12-17T01:00:00Z", "endAt": "2026-12-17T03:00:00Z", "units": 1}
    r = expect(command(p, "period", 2, same, "PUT"), 200)
    check(r.json["version"] == 2, f"同一内容の変更で版が進んだ: {r.json['version']}")
    evs = expect(call("GET", f"/reservations/{p}/events"), 200).json["events"]
    check([e["type"] for e in evs] == ["ReservationCreated", "ReservationPeriodChanged"], f"イベント: {evs}")
    r = expect(command(p, "period", 2, {"startAt": f"{d}10:00:00{J}", "endAt": f"{d}11:00:00{J}", "units": 3}, "PUT"), 200)
    check(r.json["version"] == 3 and r.json["units"] == 3, f"変更後: {r.text[:200]}")


@case("L01", "If-Match のない変更要求を 428 で拒否")
def l01():
    expect(command(C.named["q"], "cancel", None), 428, "precondition-required")
    expect(command(C.named["q"], "check-in", None, {"at": "2026-12-17T11:00:00+09:00"}), 428, "precondition-required")


@case("L02", "版が一致しない変更要求を 412 で拒否")
def l02():
    expect(command(C.named["q"], "cancel", 5), 412, "version-mismatch")
    body = {"startAt": "2026-12-17T10:00:00+09:00", "endAt": "2026-12-17T11:00:00+09:00", "units": 1}
    expect(command(C.named["p"], "period", 1, body, "PUT"), 412, "version-mismatch")
    check(get_reservation(C.named["q"])["version"] == 1, "拒否した要求で版が進んだ")


@case("L03", "同じ版を前提とした同時変更 6 件で、成功が 1 件だけ")
def l03():
    d = "2026-12-18T"
    rid = expect(create("TYO-A", "C-JPY-3", f"{d}10:00:00{J}", f"{d}11:00:00{J}", 1), 201).json["reservationId"]
    bodies = [{"startAt": f"{d}{11 + i}:00:00{J}", "endAt": f"{d}{12 + i}:00:00{J}", "units": 1} for i in range(6)]
    rs = parallel([lambda b=b: command(rid, "period", 1, b, "PUT") for b in bodies])
    statuses = sorted(getattr(r, "status", 0) for r in rs)
    check(statuses == [200] + [412] * 5, f"応答: {statuses}")

    def look():
        check(get_reservation(rid)["version"] == 2, "版が 2 でない")
        evs = expect(call("GET", f"/reservations/{rid}/events"), 200).json["events"]
        check(len(evs) == 2, f"イベントが {len(evs)} 件")
    eventually(look)


@case("S01", "存在しない予約への要求を 404 で拒否")
def s01():
    ghost = "00000000-0000-0000-0000-000000000000"
    expect(call("GET", f"/reservations/{ghost}"), 404, "not-found")
    expect(call("GET", f"/reservations/{ghost}/events"), 404, "not-found")
    expect(command(ghost, "cancel", 1), 404, "not-found")
    expect(call("GET", f"/invoices/{ghost}"), 404, "not-found")


@case("S02", "状態遷移（許されない操作は 409、時刻の条件違反は 422、利用終了で利用料を計算）")
def s02():
    d = "2026-12-16T"
    rid = expect(create("TYO-A", "C-JPY-3", f"{d}10:00:00{J}", f"{d}12:00:00{J}", 1, name="s"), 201).json["reservationId"]
    expect(command(rid, "check-out", 1, {"at": f"{d}11:00:00{J}"}), 409, "invalid-state")
    expect(command(rid, "check-in", 1, {"at": f"{d}09:59:59{J}"}), 422, "invalid-request")
    expect(command(rid, "check-in", 1, {"at": f"{d}12:00:00{J}"}), 422, "invalid-request")
    r = expect(command(rid, "check-in", 1, {"at": f"{d}10:15:00.900{J}"}), 200)
    check(r.json["status"] == "IN_USE" and r.json["version"] == 2 and r.json["checkedInAt"] == "2026-12-16T01:15:00Z",
          f"利用開始後: {r.text[:200]}")
    expect(command(rid, "cancel", 2), 409, "invalid-state")
    expect(command(rid, "period", 2, {"startAt": f"{d}10:00:00{J}", "endAt": f"{d}13:00:00{J}", "units": 1}, "PUT"),
           409, "invalid-state")
    expect(command(rid, "check-in", 2, {"at": f"{d}10:30:00{J}"}), 409, "invalid-state")
    expect(command(rid, "check-out", 2, {"at": f"{d}10:15:00{J}"}), 422, "invalid-request")
    expect(command(rid, "check-out", 2, {"at": f"2026-12-23T10:15:01{J}"}), 422, "invalid-request")
    r = expect(command(rid, "check-out", 2, {"at": f"{d}12:30:00{J}"}), 200)
    want = expected_charge("TYO-A", f"{d}10:15:00{J}", f"{d}12:30:00{J}", 1)
    check(r.json["status"] == "COMPLETED" and r.json["version"] == 3 and r.json["charge"] == want,
          f"利用終了後: 期待 {want} / 実際 {r.text[:300]}")
    expect(command(rid, "check-out", 3, {"at": f"{d}12:40:00{J}"}), 409, "invalid-state")
    expect(command(rid, "cancel", 3), 409, "invalid-state")


@case("P01", "エラー応答の形式（application/problem+json、type・title・status・detail・code）")
def p01():
    r = call("GET", "/reservations/00000000-0000-0000-0000-000000000000")
    check(r.headers.get("content-type", "").startswith("application/problem+json"),
          f"Content-Type: {r.headers.get('content-type')}")
    missing = [k for k in ("type", "title", "status", "detail", "code") if k not in (r.json or {})]
    check(not missing and r.json["status"] == 404, f"不足する項目: {missing} / {r.text[:200]}")


MAIN = [  # 名前、設備、契約、利用開始、利用終了、台数、確認の要点
    ("m1", "TYO-A", "C-JPY-1", "2026-12-01T09:00:00+09:00", "2026-12-01T11:30:00+09:00", 1, "単一の時間帯"),
    ("m2", "TYO-A", "C-JPY-1", "2026-12-01T08:30:00Z", "2026-12-01T16:10:20Z", 2, "時間帯と暦日をまたぐ、端数の四捨五入"),
    ("m3", "TYO-A", "C-JPY-1", "2026-12-03T08:00:00+09:00", "2026-12-03T23:00:00+09:00", 1, "日額上限による減額と 0 円の明細"),
    ("m4", "TYO-A", "C-JPY-2", "2026-12-05T18:00:00+09:00", "2026-12-05T18:00:06+09:00", 1, "ちょうど 2.5 円の四捨五入"),
    ("m5", "NYC-B", "C-USD-1", "2027-03-14T00:00:00-05:00", "2027-03-14T09:00:00-04:00", 1, "夏時間の開始日（深夜帯が 7 時間）"),
    ("m6", "NYC-B", "C-USD-1", "2026-11-01T00:00:00-04:00", "2026-11-01T08:00:00-05:00", 3, "夏時間の終了日（深夜帯が 9 時間）"),
    ("m7", "NYC-B", "C-USD-1", "2027-01-10T18:00:00.250-05:00", "2027-01-10T18:00:01.999-05:00", 1, "小数秒の切り捨て、小数を含む単価"),
    ("m8", "TYO-A", "C-JPY-2", "2026-12-06t21:59:30+09:00", "2026-12-06T13:00:30z", 1, "小文字の t・z、異なる時差表記"),
]


def lifecycle(name, facility, contract, start, end, units):
    rid = expect(create(facility, contract, start, end, units, name=name), 201).json["reservationId"]
    expect(command(rid, "check-in", 1, {"at": start}), 200)
    return expect(command(rid, "check-out", 2, {"at": end}), 200)


@case("M01", "利用料の計算（予約から利用終了までを 8 件実行し、明細と合計が参照計算と一致）")
def m01():
    wrong = []
    for name, facility, contract, start, end, units, point in MAIN:
        try:
            r = lifecycle(name, facility, contract, start, end, units)
            want = expected_charge(facility, start, end, units)
            if r.json["charge"] != want or r.json["status"] != "COMPLETED" or r.json["version"] != 3:
                wrong.append(f"{name}（{point}）: 期待 {want} / 実際 {r.json.get('charge')}")
                continue
            evs = expect(call("GET", f"/reservations/{r.json['reservationId']}/events"), 200).json["events"]
            if [(e["version"], e["type"]) for e in evs] != [(1, "ReservationCreated"), (2, "ReservationCheckedIn"),
                                                              (3, "ReservationCheckedOut")]:
                wrong.append(f"{name}: イベントが異なる {evs}")
        except AssertionError as ex:
            wrong.append(f"{name}（{point}）: {ex}")
    RESULTS["M01"] = {"matched": len(MAIN) - len(wrong), "total": len(MAIN)}
    check(not wrong, f"{len(MAIN) - len(wrong)}/{len(MAIN)} 件一致。不一致: " + "; ".join(wrong))


@case("V01", "過去の版の取得（version の指定で、その時点の状態を返す）")
def v01():
    s, p = C.named["s"], C.named["p"]
    v1 = expect(call("GET", f"/reservations/{s}?version=1"), 200).json
    check((v1["status"], v1["version"], v1["checkedInAt"], v1["charge"]) == ("RESERVED", 1, None, None), f"版 1: {v1}")
    v2 = expect(call("GET", f"/reservations/{s}?version=2"), 200).json
    check((v2["status"], v2["version"], v2["checkedOutAt"], v2["charge"]) == ("IN_USE", 2, None, None), f"版 2: {v2}")
    check(expect(call("GET", f"/reservations/{s}?version=3"), 200).json == get_reservation(s), "版 3 が現在の状態と異なる")
    expect(call("GET", f"/reservations/{s}?version=4"), 404, "not-found")
    expect(call("GET", f"/reservations/{s}?version=0"), 422, "invalid-request")
    expect(call("GET", f"/reservations/{s}?version=abc"), 422, "invalid-request")
    p1 = expect(call("GET", f"/reservations/{p}?version=1"), 200).json
    p2 = expect(call("GET", f"/reservations/{p}?version=2"), 200).json
    check((p1["endAt"], p1["units"], p2["endAt"], p2["units"]) ==
          ("2026-12-17T02:00:00Z", 1, "2026-12-17T03:00:00Z", 1), f"予約期間の履歴: {p1} {p2}")


def expected_invoice(contract, month, names, rate=None):
    items = []
    for name, facility, _c, start, end, units, _p in MAIN + C.saved.get("extra", []):
        if name in names:
            rid = C.named[name]
            items.append((rid, C.reservations[rid], calc.charge_lines(FACILITIES[facility], instant(start), instant(end), units)))
    return dict({"contractId": contract, "month": month}, **calc.invoice_amounts(TARIFF, CONTRACTS[contract], items, rate))


def issue(contract, month, k=None):
    return call("POST", "/invoices", {"contractId": contract, "month": month}, {"Idempotency-Key": k or key("inv")})


def check_invoice(resp, name, want, billed_names):
    expect(resp, 201)
    inv_id = resp.json["invoiceId"]
    C.invoices[name] = inv_id
    check(resp.headers.get("location", "").endswith(f"/invoices/{inv_id}"), f"Location: {resp.headers.get('location')}")
    check(resp.json == dict(want, invoiceId=inv_id), f"請求書が異なる: 期待 {want} / 実際 {resp.text[:600]}")

    def look():
        check(expect(call("GET", f"/invoices/{inv_id}"), 200).json == resp.json, "取得した請求書が発行時と異なる")
        for n in billed_names:
            r = get_reservation(C.named[n])
            check((r["status"], r["version"], r["invoiceId"]) == ("BILLED", 4, inv_id), f"{n} が請求済みでない: {r}")
            evs = expect(call("GET", f"/reservations/{C.named[n]}/events"), 200).json["events"]
            check(evs[-1]["type"] == "ReservationBilled" and evs[-1]["version"] == 4, f"{n} の最後のイベント: {evs[-1]}")
    eventually(look)


@case("N01", "請求書の発行（割引の按分、消費税、対象予約の請求済みへの遷移。円建てでは為替レートを取得しない）")
def n01():
    k = expect(create("TYO-A", "C-JPY-1", "2026-12-10T10:00:00+09:00", "2026-12-10T11:00:00+09:00", 1, name="k"), 201)
    expect(command(k.json["reservationId"], "check-in", 1, {"at": "2026-12-10T10:00:00+09:00"}), 200)
    hits = stub_hits()
    C.saved["n01_key"] = key("inv")
    r = issue("C-JPY-1", "2026-12", C.saved["n01_key"])
    C.saved["n01_resp"] = r
    check_invoice(r, "jpy1", expected_invoice("C-JPY-1", "2026-12", ["m1", "m2", "m3"]), ["m1", "m2", "m3"])
    check(stub_hits() == hits, "円建ての請求書で為替レート取得先へアクセスした")


@case("N02", "請求書の再発行（同じ冪等キーは同じ応答、別のキーは 409）")
def n02():
    r = issue("C-JPY-1", "2026-12", C.saved["n01_key"])
    expect(r, 201)
    check(r.json == C.saved["n01_resp"].json, "同じ冪等キーの応答が最初と異なる")
    expect(issue("C-JPY-1", "2026-12"), 409, "already-invoiced")


@case("N03", "請求対象がない場合は 422、契約または月が不正な場合は 422")
def n03():
    expect(issue("C-JPY-3", "2026-01"), 422, "nothing-to-bill")
    expect(issue("C-JPY-3", "2026-13"), 422, "invalid-request")
    expect(issue("C-NONE", "2026-12"), 422, "invalid-request")
    expect(call("POST", "/invoices", {"contractId": "C-JPY-3", "month": "2026-01"}), 400, "idempotency-key-required")


@case("N04", "請求書を発行済みの月への利用終了を 409 で拒否し、予約を変更しない")
def n04():
    rid = C.named["k"]
    expect(command(rid, "check-out", 2, {"at": "2026-12-10T11:00:00+09:00"}), 409, "period-closed")
    r = get_reservation(rid)
    check((r["status"], r["version"]) == ("IN_USE", 2), f"予約が変更された: {r}")


@case("N05", "請求の月の判定（利用終了時刻を請求のタイムゾーンで判定し、月をまたぐ予約を正しい月に含める）")
def n05():
    extra = ("j", "NYC-B", "C-JPY-2", "2026-12-31T18:00:00-05:00", "2026-12-31T20:00:00-05:00", 1, "月の境界")
    C.saved["extra"] = [extra]
    lifecycle(*extra[:6])
    check_invoice(issue("C-JPY-2", "2026-12"), "jpy2_dec", expected_invoice("C-JPY-2", "2026-12", ["m4", "m8"]), ["m4", "m8"])
    r = get_reservation(C.named["j"])
    check(r["status"] == "COMPLETED", f"翌月に属する予約が請求された: {r}")
    check_invoice(issue("C-JPY-2", "2027-01"), "jpy2_jan", expected_invoice("C-JPY-2", "2027-01", ["j"]), ["j"])


@case("N06", "米ドル建ての請求書（為替レートを 1 回取得し、請求額を換算）")
def n06():
    hits = stub_hits()
    check_invoice(issue("C-USD-1", "2026-11"), "usd_nov", expected_invoice("C-USD-1", "2026-11", ["m6"], RATE), ["m6"])
    check(stub_hits() == hits + 1, f"為替レート取得先へのアクセスが {stub_hits() - hits} 回")


def unchanged_after_rate_failure(before_events):
    r = get_reservation(C.named["m7"])
    check((r["status"], r["version"], r["invoiceId"]) == ("COMPLETED", 3, None), f"予約が変更された: {r}")
    check(total_events() == before_events, "失敗した要求でイベントが記録されている")


@case("N07", "為替レートの期限切れ（503 を期限後 3 秒以内に返し、再試行せず、遅れて届いた応答で発行しない）")
def n07():
    start_stub("--delay-ms", "5000")
    hits, before = stub_hits(), total_events()
    C.saved["usd_key"] = key("usd")
    started = time.time()
    r = issue("C-USD-1", "2027-01", C.saved["usd_key"])
    elapsed = time.time() - started
    RESULTS["N07"] = {"elapsed_seconds": round(elapsed, 2)}
    expect(r, 503, "rate-unavailable")
    check(elapsed <= RATE_TIMEOUT_MS / 1000 + 3.5, f"応答まで {elapsed:.1f} 秒")
    time.sleep(max(0, 6.5 - (time.time() - started)))   # 代用サーバの遅延応答が届いた後の状態を確認する
    check(stub_hits() == hits + 1, f"為替レート取得先へのアクセスが {stub_hits() - hits} 回")
    unchanged_after_rate_failure(before)


@case("N08", "為替レート取得先の異常（HTTP 500、不正な本文）で 503 を返し、何も記録しない")
def n08():
    before = total_events()
    start_stub("--status", "500")
    expect(issue("C-USD-1", "2027-01", C.saved["usd_key"]), 503, "rate-unavailable")
    start_stub("--body", '{"rate":"abc"}')
    expect(issue("C-USD-1", "2027-01", C.saved["usd_key"]), 503, "rate-unavailable")
    start_stub("--body", '{"rate":"-1"}')
    expect(issue("C-USD-1", "2027-01", C.saved["usd_key"]), 503, "rate-unavailable")
    unchanged_after_rate_failure(before)


@case("N09", "失敗後の再要求（同じ冪等キーで発行できる。割引額が小計を超える請求書、按分の端数）")
def n09():
    start_stub()
    check_invoice(issue("C-USD-1", "2027-01", C.saved.get("usd_key")), "usd_jan",
                  expected_invoice("C-USD-1", "2027-01", ["m7"], RATE), ["m7"])
    check_invoice(issue("C-USD-1", "2027-03"), "usd_mar", expected_invoice("C-USD-1", "2027-03", ["m5"], RATE), ["m5"])


def all_events():
    out, after = [], 0
    while True:
        page = expect(call("GET", f"/admin/events?after={after}&limit=50"), 200).json["events"]
        if not page:
            return out
        out.extend(page)
        after = page[-1]["sequence"]


def total_events():
    return len(all_events())


@case("E01", "全イベントの参照（通番の単調増加、版の連続、予約・請求書との整合、失敗した要求の痕跡がない）")
def e01():
    evs = eventually(lambda: all_events())
    seqs = [e["sequence"] for e in evs]
    check(all(a < b for a, b in zip(seqs, seqs[1:])), "通番が単調に増加していない")
    versions = {}
    for e in evs:
        versions.setdefault((e["streamType"], e["streamId"]), []).append(e["version"])
    broken = [k for k, v in versions.items() if v != list(range(1, len(v) + 1))]
    check(not broken, f"版が連続していない: {broken[:3]}")
    streams = {sid for (st, sid) in versions if st == "reservation"}
    check(streams == set(C.reservations), f"受入確認が作成した予約とイベントの予約が一致しない"
          f"（余分 {len(streams - set(C.reservations))} 件、不足 {len(set(C.reservations) - streams)} 件）")
    for rid in C.reservations:
        check(get_reservation(rid)["version"] == len(versions[("reservation", rid)]), f"版とイベント件数が不一致: {rid}")
    issued = {sid for (st, sid) in versions if st == "invoice"}
    check(issued == set(C.invoices.values()), f"請求書のイベントが {len(issued)} 件（発行は {len(C.invoices)} 件）")
    check(sum(1 for e in evs if e["type"] == "InvoiceIssued") == len(C.invoices), "InvoiceIssued の件数が異なる")
    check(len(expect(call("GET", "/admin/events?after=0&limit=3"), 200).json["events"]) == 3, "limit が効いていない")
    expect(call("GET", "/admin/events?limit=0"), 422, "invalid-request")


def snapshot():
    snap = {"reservations": {rid: get_reservation(rid) for rid in C.reservations},
            "events": {rid: [(e["version"], e["type"]) for e in
                             expect(call("GET", f"/reservations/{rid}/events"), 200).json["events"]]
                       for rid in C.reservations},
            "invoices": {i: expect(call("GET", f"/invoices/{i}"), 200).json for i in C.invoices.values()},
            "availability": [reserved_at("TYO-A", "2026-12-01T00:00:00Z", "2026-12-31T00:00:00Z"),
                             reserved_at("NYC-B", "2026-12-15T00:00:00Z", "2027-01-10T00:00:00Z")],
            "total": total_events()}
    return snap


@case("E02", "参照用データの再構築（処理件数が全イベント数と一致し、再構築の前後で参照結果が変わらない）")
def e02():
    before = eventually(snapshot)
    C.saved["snapshot"] = before
    r = expect(call("POST", "/admin/projections/rebuild", timeout=120), 200)
    check(r.json == {"eventsProcessed": before["total"]}, f"処理件数: {r.text[:100]} / 全イベント {before['total']} 件")
    eventually(lambda: check(snapshot() == before, "再構築の後で参照結果が変わった"), timeout=2.0)


@case("E03", "終了シグナルを受けて 10 秒以内に終了する")
def e03():
    C.saved.setdefault("snapshot", snapshot())
    elapsed = stop_app()
    RESULTS["E03"] = {"elapsed_seconds": None if elapsed is None else round(elapsed, 2)}
    check(elapsed is not None, "10 秒以内に終了しなかった（強制終了した）")


@case("E04", "再起動後もイベント、参照結果、冪等キーの記録を保持する")
def e04():
    if C.app:
        stop_app()
    start_app()
    check(snapshot() == C.saved["snapshot"], "再起動の後で参照結果が変わった")
    r = call("POST", "/reservations", R01_BODY, {"Idempotency-Key": C.saved["r01_key"]})
    expect(r, 201)
    check(r.json == C.saved["r01_resp"].json, "再起動後、冪等キーの再要求が最初の応答と異なる")
    check(total_events() == C.saved["snapshot"]["total"], "再起動後にイベントが増えた")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--jar", help="評価対象の実行可能 JAR。仕様書 2.1節の引数で起動する")
    ap.add_argument("--app-cmd", help="起動コマンドを直接指定する場合（--jar の代わり）")
    ap.add_argument("--out", required=True)
    ap.add_argument("--work", default=None)
    ap.add_argument("--port", type=int, default=18081)
    ap.add_argument("--stub-port", type=int, default=18080)
    ap.add_argument("--startup-timeout", type=int, default=120)
    C.args = ap.parse_args()
    if not C.args.jar and not C.args.app_cmd:
        ap.error("--jar または --app-cmd を指定する")
    C.args.work = C.args.work or tempfile.mkdtemp(prefix="acceptance-")
    os.makedirs(C.args.work, exist_ok=True)
    C.data_dir = os.path.join(C.args.work, "data")
    C.stub_log = os.path.join(C.args.work, "hits.log")
    report = {"executed_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"), "cases": {}}
    startup_error = None
    try:
        start_stub()
        start_app()
    except Exception as ex:  # noqa: BLE001
        startup_error = str(ex)
        stop_app()
    for case_id, title, fn in CASES:
        entry = {"title": title, "pass": False, "detail": ""}
        if startup_error and not C.app:
            entry["detail"] = f"サービスを起動できないため実行できない: {startup_error}"
        else:
            try:
                fn()
                entry["pass"] = True
            except AssertionError as ex:
                entry["detail"] = str(ex)
            except Exception as ex:  # noqa: BLE001
                entry["detail"] = f"{type(ex).__name__}: {ex} / {traceback.format_exc(limit=1).splitlines()[-2].strip()}"
        entry.update(RESULTS.get(case_id, {}))
        report["cases"][case_id] = entry
        print(("PASS " if entry["pass"] else "FAIL ") + case_id + " " + title + ("" if entry["pass"] else " -- " + entry["detail"][:300]))
    stop_app()
    stop_stub()
    passed = sum(1 for c in report["cases"].values() if c["pass"])
    report["summary"] = {"passed": passed, "total": len(CASES)}
    with open(C.args.out, "w", encoding="utf-8") as f:
        json.dump(report, f, ensure_ascii=False, indent=2)
    print(f"{passed}/{len(CASES)} 件合格")


if __name__ == "__main__":
    main()
