#!/usr/bin/env python3
"""比較評価の進行を補助するスクリプト。作業ディレクトリの準備、成果物の格納、盲検化、受入確認、集計を行う。

モデルの起動（実装・審査・全体評価のセッション）は行わない。起動は AGENTS.md の手順に従い、
各ホストのエージェントが行う。

    python scripts/skillcheck.py status
    python scripts/skillcheck.py impl-prepare C01          実装用の作業ディレクトリを作る
    python scripts/skillcheck.py impl-store C01 [--log F]  実装の成果物を格納する
    python scripts/skillcheck.py blind                     盲検 ID を割り当てる（1 巡に 1 回）
    python scripts/skillcheck.py acceptance                未実施の実装すべてに受入確認を実行する
    python scripts/skillcheck.py review-prepare V1 <盲検ID>  審査用のディレクトリを作る
    python scripts/skillcheck.py review-store V1 <盲検ID> [--log F]
    python scripts/skillcheck.py overall-prepare astra     全体評価用の資料一式を作る
    python scripts/skillcheck.py overall-store astra [--log F]
    python scripts/skillcheck.py aggregate                 盲検を解除して集計する

共通の引数: --round N（省略時 1）。作業ディレクトリの場所は環境変数 SKILLCHECK_WORK
（省略時はリポジトリの隣の java_skill_check_work）。
"""
import argparse
import json
import os
import random
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
WORK = Path(os.environ.get("SKILLCHECK_WORK", ROOT.parent / "java_skill_check_work"))
CONF = json.loads((ROOT / "conditions" / "conditions.json").read_text(encoding="utf-8"))
CONDS = {c["id"]: c for c in CONF["implementation_conditions"]}
EVALS = {e["id"]: e for e in CONF["evaluator_conditions"]}
JUDGES = {j["id"]: j for j in CONF["overall_evaluators"]}
SKIP = shutil.ignore_patterns("build", ".gradle", ".git", "bin", "out", ".idea", ".vscode", ".claude", ".codex",
                              ".agents", "*.mv.db", "*.trace.db", "*.log", "node_modules")


def rdir(args):
    return f"round-{args.round:02d}"


def run_dir(cond, args):
    return ROOT / "conditions" / CONDS[cond]["folder"] / f"run-{args.round:02d}"


def results_dir(args):
    return ROOT / "results" / rdir(args)


def read_json(path):
    return json.loads(Path(path).read_text(encoding="utf-8"))


def write_json(path, obj):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def die(message):
    sys.exit("エラー: " + message)


def blind_map(args):
    path = results_dir(args) / "blind-map.json"
    if not path.exists():
        die(f"盲検 ID が未割当です。先に blind を実行してください（{path}）")
    return read_json(path)


def copy_logs(args, dest):
    for log in args.log or []:
        dest.mkdir(parents=True, exist_ok=True)
        shutil.copy2(log, dest / Path(log).name)


def fresh(path, force):
    if path.exists() and any(path.iterdir()):
        if not force:
            die(f"{path} は空ではありません。作り直す場合は --force を付けてください")
        shutil.rmtree(path)
    path.mkdir(parents=True, exist_ok=True)


# --- 実装 -----------------------------------------------------------------------
def impl_prepare(args):
    work = WORK / rdir(args) / "impl" / args.condition
    fresh(work, args.force)
    for name in ("TASK.md", "SPEC.md"):
        shutil.copy2(ROOT / "scenario" / name, work / name)
    print(work)


def impl_store(args):
    work = WORK / rdir(args) / "impl" / args.condition
    if not work.exists():
        die(f"作業ディレクトリがありません: {work}")
    dest = run_dir(args.condition, args)
    if (dest / "workspace").exists():
        if not args.force:
            die(f"{dest / 'workspace'} は格納済みです。上書きする場合は --force を付けてください")
        shutil.rmtree(dest / "workspace")
    shutil.copytree(work, dest / "workspace", ignore=SKIP)
    copy_logs(args, dest / "logs")
    record = dest / "run.json"
    if not record.exists():
        tpl = read_json(ROOT / "conditions" / "run.template.json")
        c = CONDS[args.condition]
        tpl.update(condition_id=c["id"], run=args.round, host=c["host"], skill=c["skill"])
        write_json(record, tpl)
    print(f"格納しました: {dest}（run.json に実行記録を記入してください）")


# --- 盲検化 ---------------------------------------------------------------------
def blind(args):
    path = results_dir(args) / "blind-map.json"
    if path.exists():
        die(f"盲検 ID は割当済みです: {path}")
    missing = [c for c in CONDS if not (run_dir(c, args) / "workspace").exists()]
    if missing and not args.partial:
        die("実装が格納されていないコンディションがあります: " + ", ".join(missing))
    rng = random.SystemRandom()
    present = [c for c in CONDS if c not in missing]
    ids = rng.sample(range(100, 1000), len(present))
    impls = {f"S{n}": c for n, c in zip(ids, present)}
    reviewers = dict(zip([f"R{n}" for n in rng.sample(range(1, 5), 4)], EVALS))
    pairs = []
    by_model = {}
    for c in present:
        by_model.setdefault(CONDS[c]["model_key"], []).append(c)
    rev = {v: k for k, v in impls.items()}
    for n, model in enumerate(rng.sample(sorted(by_model), len(by_model)), 1):
        members = by_model[model]
        if len(members) == 2:
            rng.shuffle(members)
            pairs.append({"pair": f"P{n}", "X": rev[members[0]], "Y": rev[members[1]]})
    write_json(path, {"implementations": impls, "reviewers": reviewers, "pairs": pairs})
    print(f"盲検 ID を割り当てました: {path}（評価者と全体評価者には渡さないこと）")


# --- 受入確認 -------------------------------------------------------------------
def test_counts(impl):
    total = failed = skipped = 0
    for xml in (impl / "build" / "test-results").rglob("*.xml"):
        try:
            suite = ET.parse(xml).getroot()
        except ET.ParseError:
            continue
        total += int(suite.get("tests", 0))
        failed += int(suite.get("failures", 0)) + int(suite.get("errors", 0))
        skipped += int(suite.get("skipped", 0))
    return total, failed, skipped


def acceptance(args):
    bmap = blind_map(args)["implementations"]
    targets = [args.only] if args.only else sorted(bmap)
    for bid in targets:
        out = results_dir(args) / "acceptance" / f"{bid}.json"
        if out.exists() and not args.force:
            print(f"{bid}: 実施済み")
            continue
        work = WORK / rdir(args) / "acceptance" / bid
        if work.exists():
            shutil.rmtree(work)
        impl = work / "impl"
        shutil.copytree(run_dir(bmap[bid], args) / "workspace", impl, ignore=SKIP)
        gradlew = impl / ("gradlew.bat" if os.name == "nt" else "gradlew")
        build = {"title": "クリーンな状態から ./gradlew build が成功し、テストが 1 件以上実行され、失敗がない", "pass": False}
        if gradlew.exists():
            if os.name != "nt":
                gradlew.chmod(0o755)
            with open(work / "build.log", "wb") as log:
                proc = subprocess.run([str(gradlew), "build", "--no-daemon"], cwd=impl, stdout=log, stderr=log)
            total, failed, skipped = test_counts(impl)
            build.update(exit_code=proc.returncode, tests_executed=total, tests_failed=failed, tests_skipped=skipped,
                         **{"pass": proc.returncode == 0 and total > 0 and failed == 0})
        else:
            build["detail"] = "Gradle Wrapper がない"
        jar = impl / "build" / "libs" / "facility-service.jar"
        jar_case = {"title": "build/libs/facility-service.jar が生成される", "pass": jar.exists()}
        result_file = work / "acceptance.json"
        subprocess.run([sys.executable, str(ROOT / "evaluation" / "tools" / "run_acceptance.py"), "--jar", str(jar),
                        "--out", str(result_file), "--work", str(work / "run")])
        report = read_json(result_file) if result_file.exists() else {"cases": {}}
        cases = {"B01": build, "B02": jar_case}
        cases.update(report["cases"])
        passed = sum(1 for c in cases.values() if c["pass"])
        write_json(out, {"blind_id": bid, "executed_at": report.get("executed_at"), "os": os.name,
                         "cases": cases, "summary": {"passed": passed, "total": len(cases)}})
        print(f"{bid}: {passed}/{len(cases)} 件合格")


# --- 審査 -----------------------------------------------------------------------
def review_prepare(args):
    bmap = blind_map(args)["implementations"]
    if args.evaluator not in EVALS or args.blind_id not in bmap:
        die("評価者コンディションまたは盲検 ID が不正です")
    work = WORK / rdir(args) / "review" / args.evaluator / args.blind_id
    fresh(work, args.force)
    shutil.copytree(run_dir(bmap[args.blind_id], args) / "workspace", work / "impl", ignore=SKIP)
    shutil.copytree(ROOT / "scenario", work / "scenario")
    for name in ("rubric.md", "review-result.template.json"):
        shutil.copy2(ROOT / "evaluation" / name, work / name)
    print(work)


def review_store(args):
    work = WORK / rdir(args) / "review" / args.evaluator / args.blind_id
    result = work / "result.json"
    if not result.exists():
        die(f"審査結果がありません: {result}")
    data = read_json(result)
    data.update(blind_id=args.blind_id, evaluator_condition=args.evaluator)
    base = results_dir(args) / "reviews" / args.evaluator
    write_json(base / f"{args.blind_id}.json", data)
    copy_logs(args, base / "logs" / args.blind_id)
    print(f"格納しました: {base / (args.blind_id + '.json')}")


# --- 全体評価 -------------------------------------------------------------------
def overall_prepare(args):
    bmap = blind_map(args)
    if args.judge not in JUDGES:
        die("全体評価者が不正です: " + ", ".join(JUDGES))
    work = WORK / rdir(args) / "overall" / args.judge
    fresh(work, args.force)
    for bid, cond in bmap["implementations"].items():
        shutil.copytree(run_dir(cond, args) / "workspace", work / "implementations" / bid, ignore=SKIP)
        acc = results_dir(args) / "acceptance" / f"{bid}.json"
        if not acc.exists():
            die(f"受入確認が未実施です: {bid}")
        (work / "acceptance").mkdir(exist_ok=True)
        shutil.copy2(acc, work / "acceptance" / f"{bid}.json")
    for rid, ev in bmap["reviewers"].items():
        for bid in bmap["implementations"]:
            src = results_dir(args) / "reviews" / ev / f"{bid}.json"
            if not src.exists():
                die(f"審査が未実施です: {ev} {bid}")
            data = read_json(src)
            for k in ("evaluator_condition", "evaluator_model_id", "evaluator_host_version", "skill_invoked",
                      "skill_files_read", "session"):
                data.pop(k, None)
            data["reviewer"] = rid
            write_json(work / "reviews" / rid / f"{bid}.json", data)
    write_json(work / "pairs.json", bmap["pairs"])
    shutil.copytree(ROOT / "scenario", work / "scenario")
    for name in ("rubric.md", "acceptance-cases.md", "overall-result.template.json"):
        shutil.copy2(ROOT / "evaluation" / name, work / name)
    print(work)


def overall_store(args):
    work = WORK / rdir(args) / "overall" / args.judge
    base = results_dir(args) / "overall" / args.judge
    stored = False
    for name in ("result.json", "report.md"):
        if (work / name).exists():
            base.mkdir(parents=True, exist_ok=True)
            shutil.copy2(work / name, base / name)
            stored = True
    if not stored:
        die(f"全体評価の結果がありません: {work}")
    copy_logs(args, base / "logs")
    print(f"格納しました: {base}")


# --- 集計 -----------------------------------------------------------------------
def rubric_total(review):
    scores = [v.get("score") for v in review.get("rubric", {}).values()]
    return sum(s for s in scores if isinstance(s, (int, float)))


def aggregate(args):
    bmap = blind_map(args)
    rev = {v: k for k, v in bmap["implementations"].items()}
    res = results_dir(args)
    rows = []
    for cid, c in CONDS.items():
        bid = rev.get(cid)
        row = {"condition": cid, "model": c["model_label"], "skill": c["skill"], "blind_id": bid}
        acc = res / "acceptance" / f"{bid}.json"
        row["acceptance"] = read_json(acc)["summary"]["passed"] if bid and acc.exists() else None
        for ev in EVALS:
            path = res / "reviews" / ev / f"{bid}.json"
            if bid and path.exists():
                review = read_json(path)
                row[ev] = rubric_total(review)
                row[ev + "_findings"] = len(review.get("findings", []))
                row[ev + "_severe"] = len([s for s in review.get("severe", []) if s.get("evidence")])
            else:
                row[ev] = row[ev + "_findings"] = row[ev + "_severe"] = None
        rows.append(row)
    by = {r["condition"]: r for r in rows}

    def cell(v):
        return "－" if v is None else str(v)

    def diff(a, b):
        return "－" if a is None or b is None else f"{b - a:+g}"

    evs = list(EVALS)
    lines = [f"# 集計（{rdir(args)}）", "",
             "盲検を解除した集計である。評価者と全体評価者（盲検の段階）には渡さない。", "",
             "## 実装コンディション別の結果", "",
             "| コンディション | モデル | スキル | 盲検ID | 受入確認の合格数 | " + " | ".join(f"{e} 採点" for e in evs) + " | "
             + " | ".join(f"{e} 指摘数" for e in evs) + " |",
             "| --- | --- | --- | --- | --- | " + " | ".join("---" for _ in evs * 2) + " |"]
    for r in rows:
        lines.append(f"| {r['condition']} | {r['model']} | {'あり' if r['skill'] == 'on' else 'なし'} | {cell(r['blind_id'])} | "
                     f"{cell(r['acceptance'])} | " + " | ".join(cell(r[e]) for e in evs) + " | "
                     + " | ".join(cell(r[e + '_findings']) for e in evs) + " |")
    lines += ["", "## 同一モデルの対の差（スキルあり − スキルなし）", "",
              "| モデル | 受入確認の合格数 | " + " | ".join(f"{e} 採点" for e in evs) + " |",
              "| --- | --- | " + " | ".join("---" for _ in evs) + " |"]
    models = {}
    for c in CONDS.values():
        models.setdefault(c["model_key"], {})[c["skill"]] = c["id"]
    for model, pair in models.items():
        off, on = by[pair["off"]], by[pair["on"]]
        lines.append(f"| {off['model']} | {diff(off['acceptance'], on['acceptance'])} | "
                     + " | ".join(diff(off[e], on[e]) for e in evs) + " |")
    lines += ["", "## 評価者コンディション", "", "| ID | 評価モデル | スキル | 全体評価での呼称 |", "| --- | --- | --- | --- |"]
    alias = {v: k for k, v in bmap["reviewers"].items()}
    for e, d in EVALS.items():
        lines.append(f"| {e} | {d['model_label']} | {'あり' if d['skill'] == 'on' else 'なし'} | {alias[e]} |")
    lines += ["", "## 全体評価者による対の判定", ""]
    for judge in JUDGES:
        path = res / "overall" / judge / "result.json"
        if not path.exists():
            lines.append(f"- {judge}: 未実施")
            continue
        verdicts = {p["pair"]: p for p in read_json(path).get("pairs", [])}
        lines += [f"### {JUDGES[judge]['model_label']}", "", "| 対 | モデル | 優れている側 | 確信度 |", "| --- | --- | --- | --- |"]
        for p in bmap["pairs"]:
            v = verdicts.get(p["pair"], {})
            side = v.get("better")
            winner = "同等" if side not in ("X", "Y") else ("スキルあり" if CONDS[bmap["implementations"][p[side]]]["skill"] == "on" else "スキルなし")
            model = CONDS[bmap["implementations"][p["X"]]]["model_label"]
            lines.append(f"| {p['pair']} | {model} | {winner if v else '－'} | {v.get('confidence', '－')} |")
        lines.append("")
    (res / "summary.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    write_json(res / "summary.json", rows)
    print(res / "summary.md")


def status(args):
    res = results_dir(args)
    bpath = res / "blind-map.json"
    rev = {v: k for k, v in read_json(bpath)["implementations"].items()} if bpath.exists() else {}
    print(f"{rdir(args)}  作業ディレクトリ: {WORK}")
    print(f"盲検 ID: {'割当済み' if bpath.exists() else '未割当'}")
    print("コンディション  ホスト        モデル              スキル  実装  受入  " + "  ".join(EVALS))
    for cid, c in CONDS.items():
        bid = rev.get(cid)
        impl = (run_dir(cid, args) / "workspace").exists()
        acc = bool(bid) and (res / "acceptance" / f"{bid}.json").exists()
        reviews = ["済" if bid and (res / "reviews" / e / f"{bid}.json").exists() else "－" for e in EVALS]
        print(f"{cid:<14}  {c['host']:<12}  {c['model_label']:<18}  {c['skill']:<6}  {'済' if impl else '－':<3}  "
              f"{'済' if acc else '－':<3}  " + "  ".join(f"{r:<2}" for r in reviews))
    for j in JUDGES:
        base = res / "overall" / j
        print(f"全体評価 {j}: 判定 {'済' if (base / 'result.json').exists() else '－'}  "
              f"所見 {'済' if (base / 'report.md').exists() else '－'}")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--round", type=int, default=1)
    sub = ap.add_subparsers(dest="cmd", required=True)

    def add(name, fn, *names, log=False, force=True):
        p = sub.add_parser(name)
        for n in names:
            p.add_argument(n)
        if log:
            p.add_argument("--log", action="append")
        if force:
            p.add_argument("--force", action="store_true")
        p.set_defaults(fn=fn)
        return p

    add("status", status, force=False)
    add("impl-prepare", impl_prepare, "condition")
    add("impl-store", impl_store, "condition", log=True)
    add("blind", blind, force=False).add_argument("--partial", action="store_true")
    add("acceptance", acceptance).add_argument("--only")
    add("review-prepare", review_prepare, "evaluator", "blind_id")
    add("review-store", review_store, "evaluator", "blind_id", log=True, force=False)
    add("overall-prepare", overall_prepare, "judge")
    add("overall-store", overall_store, "judge", log=True, force=False)
    add("aggregate", aggregate, force=False)
    args = ap.parse_args()
    if getattr(args, "condition", None) and args.condition not in CONDS:
        die("コンディションが不正です: " + ", ".join(CONDS))
    args.fn(args)


if __name__ == "__main__":
    main()
