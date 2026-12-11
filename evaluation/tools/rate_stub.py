#!/usr/bin/env python3
"""為替レート取得先の代用サーバ（受入ケース用）。

GET /rate?base=USD&quote=JPY に対し {"rate": "<値>"} を返す。応答遅延と HTTP ステータスを指定できる。
受信したリクエストは 1 件 1 行でログファイルへ追記する（呼出し回数の確認用）。

使い方:
    python3 rate_stub.py --port 18080 --rate 151.2345 --delay-ms 0 --status 200 --log hits.log
"""
import argparse
import json
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--port", type=int, default=18080)
    p.add_argument("--rate", default="151.2345")
    p.add_argument("--delay-ms", type=int, default=0)
    p.add_argument("--status", type=int, default=200)
    p.add_argument("--body", default=None, help="応答本文を直接指定する（不正な本文の確認用）")
    p.add_argument("--log", default="hits.log")
    args = p.parse_args()

    class Handler(BaseHTTPRequestHandler):
        def do_GET(self):
            with open(args.log, "a", encoding="utf-8") as f:
                f.write(f"{time.time():.3f} {self.path}\n")
            time.sleep(args.delay_ms / 1000)
            body = (args.body if args.body is not None else json.dumps({"rate": args.rate})).encode("utf-8")
            try:
                self.send_response(args.status)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)
            except (BrokenPipeError, ConnectionResetError):
                pass  # 期限切れで相手が切断した場合

        def log_message(self, *_):
            pass

    ThreadingHTTPServer(("127.0.0.1", args.port), Handler).serve_forever()


if __name__ == "__main__":
    main()
