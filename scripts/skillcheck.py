#!/usr/bin/env python3
"""比較評価を進めるスクリプト。実装、審査、全体評価を、各ホストの非対話実行（codex exec、claude -p）で
1件ずつ起動し、成果物の格納、盲検化、受入確認、集計までを行う。

    python scripts/skillcheck.py setup --host codex         前提の確認
    python scripts/skillcheck.py probe --host codex         各モデルで短い実行を行い、起動方法と識別子を確かめる
    python scripts/skillcheck.py start impl --host codex    実装を裏で開始する（すぐ戻る）
    python scripts/skillcheck.py start review --host codex  受入確認と審査を裏で開始する
    python scripts/skillcheck.py start overall --host codex 全体評価を裏で開始する
    python scripts/skillcheck.py progress                   裏で動いている作業の状況
    python scripts/skillcheck.py status                     進み具合の一覧
    python scripts/skillcheck.py run impl --host codex      裏に回さず、その場で最後まで実行する

--host は codex または claude-code。共通の引数 --round N はコマンド名の前に置く（省略時 1）。
--only ID を付けると、その件だけを実行する（impl はコンディション、review は評価者コンディション）。

実行済みの件は飛ばすので、中断しても同じコマンドで再開できる。作業用のディレクトリは、
リポジトリの隣の java_skill_check_work に作る（環境変数 SKILLCHECK_WORK で変更できる）。
起動コマンド、時間の上限、依頼文は conditions/conditions.json に定義する。
"""
import argparse
import hashlib
import json
import os
import random
import shutil
import signal
import socket
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
WORK = Path(os.environ.get("SKILLCHECK_WORK", ROOT.parent / "java_skill_check_work")).resolve()
CONF = json.loads((ROOT / "conditions" / "conditions.json").read_text(encoding="utf-8"))
CONDS = {c["id"]: c for c in CONF["implementation_conditions"]}
EVALS = {e["id"]: e for e in CONF["evaluator_conditions"]}
JUDGES = {j["id"]: j for j in CONF["overall_evaluators"]}
HOSTS = ("codex", "claude-code")
SKILL_NAME = "java-implementation"
SKIP = shutil.ignore_patterns("build", ".gradle", ".gradle-home", ".git", "bin", "out", ".idea", ".vscode", ".claude",
                              ".codex", ".agents", "*.mv.db", "*.trace.db", "*.log", "node_modules")


class Stop(Exception):
    """作業を続けられない状態。利用者への報告が必要。"""


def now():
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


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


def fresh(path):
    if path.exists():
        shutil.rmtree(path, ignore_errors=True)
    path.mkdir(parents=True, exist_ok=True)


def say(message):
    print(f"[{now()}] {message}", flush=True)


# --- 非対話実行の起動 -----------------------------------------------------------
def build_command(host, model, prompt, effort):
    spec = CONF["launch"][host]
    exe = shutil.which(spec["command"][0])
    if not exe:
        raise Stop(f"{spec['command'][0]} コマンドが見つからない。{host} の CLI を導入し、PATH を通すこと。")
    cmd = [exe]
    for part in spec["command"][1:]:
        if part == "{effort_args}":
            cmd += [a.format(effort=effort) for a in spec["effort_args"]] if effort else []
        else:
            cmd.append(part.format(model=model, prompt=prompt))
    return cmd


def kill_tree(proc):
    try:
        if os.name == "nt":
            subprocess.run(["taskkill", "/PID", str(proc.pid), "/T", "/F"], capture_output=True)
        else:
            os.killpg(proc.pid, signal.SIGTERM)
            time.sleep(5)
            os.killpg(proc.pid, signal.SIGKILL)
    except (OSError, ProcessLookupError):
        pass


def launch(host, entry, workdir, kind, logdir, limit_minutes=None):
    """workdir を作業ディレクトリとして非対話実行を1回行い、実行記録を返す。"""
    prompt = CONF["prompts"][kind]
    if entry.get("skill") == "on":
        prompt += " " + CONF["skill_instruction"]
    effort = entry.get("reasoning_effort")
    cmd = build_command(host, entry["model_id"], prompt, effort)
    logdir.mkdir(parents=True, exist_ok=True)
    env = dict(os.environ, GRADLE_USER_HOME=str(workdir / ".gradle-home"))
    for name in ("CLAUDE_CODE_EFFORT_LEVEL", "CLAUDE_CODE_SUBAGENT_MODEL"):
        env.pop(name, None)
    limit = (limit_minutes or CONF["time_limits_minutes"][kind]) * 60
    started, t0 = now(), time.time()
    kwargs = {"creationflags": subprocess.CREATE_NEW_PROCESS_GROUP} if os.name == "nt" else {"start_new_session": True}
    with open(logdir / "stdout.jsonl", "wb") as out, open(logdir / "stderr.log", "wb") as err:
        proc = subprocess.Popen(cmd, cwd=workdir, env=env, stdin=subprocess.DEVNULL, stdout=out, stderr=err, **kwargs)
        timed_out = False
        try:
            proc.wait(timeout=limit)
        except subprocess.TimeoutExpired:
            timed_out = True
            kill_tree(proc)
            proc.wait()
    record = {"host": host, "model_requested": entry["model_id"], "reasoning_effort_requested": effort or "default",
              "skill": entry.get("skill"), "prompt": prompt, "command": [Path(cmd[0]).name] + cmd[1:],
              "started_at": started, "finished_at": now(), "wall_clock_seconds": round(time.time() - t0),
              "exit_code": proc.returncode, "timed_out": timed_out}
    record.update(parse_log(host, logdir / "stdout.jsonl"))
    return record


def parse_log(host, path):
    """非対話実行の出力（JSON Lines）から、実際のモデル、トークン消費、スキルの使用を読み取る。"""
    info = {"model_reported": None, "tokens": None, "cost_usd": None, "turns": None, "skill_invoked": None,
            "skill_visible": None, "permission_denials": None, "result_is_error": None}
    usage, mentions, events = {}, False, 0
    try:
        lines = path.read_text(encoding="utf-8", errors="replace").splitlines()
    except OSError:
        return info
    for line in lines:
        try:
            ev = json.loads(line)
        except ValueError:
            continue
        if not isinstance(ev, dict):
            continue
        events += 1
        kind = ev.get("type")
        if host == "claude-code":
            if kind == "system" and ev.get("subtype") == "init":
                info["model_reported"] = ev.get("model")
                info["skill_visible"] = SKILL_NAME in json.dumps(ev, ensure_ascii=False)
            elif kind == "assistant":
                for block in (ev.get("message") or {}).get("content") or []:
                    if isinstance(block, dict) and block.get("type") == "tool_use" and block.get("name") == "Skill" \
                            and SKILL_NAME in json.dumps(block.get("input"), ensure_ascii=False):
                        info["skill_invoked"] = True
            elif kind == "result":
                info.update(tokens=ev.get("usage"), cost_usd=ev.get("total_cost_usd"), turns=ev.get("num_turns"),
                            result_is_error=ev.get("is_error"),
                            permission_denials=len(ev.get("permission_denials") or []))
        else:
            if kind == "turn.completed":
                for k, v in (ev.get("usage") or {}).items():
                    if isinstance(v, (int, float)):
                        usage[k] = usage.get(k, 0) + v
            if SKILL_NAME in line:
                mentions = True
            if ev.get("model") and not info["model_reported"]:
                info["model_reported"] = ev.get("model")
    if host == "codex":
        info["tokens"] = usage or None
        info["skill_invoked"] = mentions if events else None
    elif info["skill_invoked"] is None and events:
        info["skill_invoked"] = False
    return info


def install_skill(host, workdir, entry):
    if entry.get("skill") == "on":
        dest = workdir / CONF["skill_install_path"][host]
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copytree(ROOT / CONF["skill_source"], dest)


def git_init(workdir):
    if shutil.which("git"):
        subprocess.run(["git", "init", "-q"], cwd=workdir, capture_output=True)


def check_run(record, label):
    """起動そのものに失敗した実行（認証切れ、識別子の誤り、利用上限など）を見分けて止める。"""
    if record["timed_out"]:
        return
    wrong_model = record["model_reported"] and record["model_requested"] not in str(record["model_reported"]) \
        and str(record["model_reported"]) not in record["model_requested"]
    if wrong_model:
        raise Stop(f"{label}: 指定したモデル {record['model_requested']} ではなく {record['model_reported']} で動いた。")
    if record["skill"] == "off" and record["skill_visible"]:
        raise Stop(f"{label}: スキルなしの条件なのに、{SKILL_NAME} スキルが見える状態で起動された。"
                   "利用者単位で導入されたスキルを外してから再開すること。")


# --- 準備 -----------------------------------------------------------------------
def java_version():
    try:
        out = subprocess.run(["java", "-XshowSettings:properties", "-version"], capture_output=True, text=True).stderr
    except OSError:
        return None
    for line in out.splitlines():
        name, sep, value = line.strip().partition(" = ")
        if sep and name == "java.specification.version":
            return value
    return None


def port_free(port):
    with socket.socket() as s:
        s.settimeout(0.3)
        return s.connect_ex(("127.0.0.1", port)) != 0


def user_level_skills():
    found = []
    home = Path.home()
    for base in (home / ".claude", home / ".codex", home / ".agents"):
        if not base.exists():
            continue
        for root, dirs, files in os.walk(base):
            depth = len(Path(root).relative_to(base).parts)
            if depth >= 6:
                dirs[:] = []
            if Path(root).name == SKILL_NAME and "SKILL.md" in files:
                found.append(str(Path(root)))
    return found


def cli_version(host):
    spec = CONF["launch"][host]
    exe = shutil.which(spec["version"][0])
    if not exe:
        return None
    try:
        out = subprocess.run([exe] + spec["version"][1:], capture_output=True, text=True, timeout=60)
        return (out.stdout or out.stderr).strip().splitlines()[0] if (out.stdout or out.stderr).strip() else "不明"
    except (OSError, subprocess.TimeoutExpired):
        return None


def setup(args):
    report = {"checked_at": now(), "host": args.host, "python": sys.version.split()[0], "os": os.name,
              "java": java_version() or "見つからない", "git": bool(shutil.which("git")),
              "cli": cli_version(args.host) or "見つからない",
              "ports_free": {str(p): port_free(p) for p in (18080, 18081)},
              "user_level_skill": user_level_skills(), "work_dir": str(WORK)}
    problems = []
    if report["java"] != "25":
        problems.append("JDK 25 を java コマンドで使えるようにすること（お題と受入確認の前提）。")
    if report["cli"] == "見つからない":
        problems.append(f"{args.host} の CLI が見つからない。")
    if not report["git"]:
        problems.append("git が見つからない。")
    if not all(report["ports_free"].values()):
        problems.append("ポート 18080 または 18081 が使用中である（受入確認で使う）。")
    if report["user_level_skill"]:
        problems.append(f"{SKILL_NAME} スキルが利用者単位で導入されている: " + ", ".join(report["user_level_skill"])
                        + "。スキルなしの条件でも使えてしまうため、評価の間は外すこと。")
    if os.environ.get("SKILLCHECK_SELFTEST") == "1":   # スクリプト自体の動作確認用。前提の不足を無視する
        problems = []
    report["problems"] = problems
    write_json(WORK / f"setup-{args.host}.json", report)
    print(json.dumps(report, ensure_ascii=False, indent=2))
    if problems:
        raise Stop("前提を満たしていない: " + " / ".join(problems))
    return report


def probe(args):
    """そのホストが使う各モデルで短い実行を行い、起動コマンドとモデルの識別子が有効かを確かめる。"""
    state_file = WORK / f"probe-{args.host}.json"
    done = read_json(state_file) if state_file.exists() and not args.force else {}
    entries = [e for group in (CONDS, EVALS, JUDGES) for e in group.values() if e["host"] == args.host]
    seen = set()
    for e in entries:
        key = f"{e['model_id']}|{e.get('reasoning_effort') or 'default'}"
        if key in seen or done.get(key, {}).get("ok"):
            seen.add(key)
            continue
        seen.add(key)
        work = WORK / "probe" / args.host / hashlib.sha1(key.encode()).hexdigest()[:8]
        fresh(work)
        (work / "TASK.md").write_text("Reply with exactly: OK\n", encoding="utf-8")
        git_init(work)
        record = launch(args.host, dict(e, skill="off"), work, "impl", work / "logs", limit_minutes=5)
        ok = record["exit_code"] == 0 and not record["timed_out"]
        done[key] = {"ok": ok, "exit_code": record["exit_code"], "model_reported": record["model_reported"],
                     "seconds": record["wall_clock_seconds"]}
        write_json(state_file, done)
        say(f"確認 {key}: {'成功' if ok else '失敗'}（終了コード {record['exit_code']}、モデル {record['model_reported']}）")
        if not ok:
            tail = (work / "logs" / "stderr.log").read_text(encoding="utf-8", errors="replace")[-800:]
            raise Stop(f"モデル {e['model_id']}（推論設定 {e.get('reasoning_effort') or '既定'}）で起動できない。"
                       f"conditions/conditions.json の識別子と launch を確認すること。\n{tail}")
        check_run(record, f"確認 {key}")
    say("すべてのモデルで起動を確認した。")


# --- 実装 -----------------------------------------------------------------------
def phase_impl(args):
    for cid, c in CONDS.items():
        if c["host"] != args.host or (args.only and args.only != cid):
            continue
        dest = run_dir(cid, args)
        if (dest / "workspace").exists():
            continue
        work = WORK / rdir(args) / "impl" / cid
        fresh(work)
        for name in ("TASK.md", "SPEC.md"):
            shutil.copy2(ROOT / "scenario" / name, work / name)
        install_skill(args.host, work, c)
        git_init(work)
        say(f"実装 {cid}（{c['model_label']}、スキル {c['skill']}）を開始")
        record = launch(args.host, c, work, "impl", WORK / rdir(args) / "logs" / "impl" / cid)
        produced = [p for p in work.iterdir() if p.name not in ("TASK.md", "SPEC.md", ".git", ".claude", ".agents",
                                                                 ".gradle-home")]
        check_run(record, f"実装 {cid}")
        if record["exit_code"] != 0 and not record["timed_out"] and not produced:
            raise Stop(f"実装 {cid}: 何も作成されないまま終了コード {record['exit_code']} で終了した。"
                       "認証、利用上限、ネットワークを確認すること。この件は格納していない。")
        shutil.copytree(work, dest / "workspace", ignore=SKIP)
        shutil.copytree(WORK / rdir(args) / "logs" / "impl" / cid, dest / "logs")
        write_json(dest / "run.json", dict(record, condition_id=cid, run=args.round))
        say(f"実装 {cid} を格納（{record['wall_clock_seconds']} 秒、終了コード {record['exit_code']}"
            f"{'、時間の上限で中断' if record['timed_out'] else ''}）")


# --- 盲検化 ---------------------------------------------------------------------
def blind_map(args, create=True):
    path = results_dir(args) / "blind-map.json"
    if path.exists():
        return read_json(path)
    if not create:
        return None
    missing = [c for c in CONDS if not (run_dir(c, args) / "workspace").exists()]
    if missing and not args.partial:
        raise Stop("実装が格納されていないコンディションがある: " + ", ".join(missing)
                   + "。両方のホストで「各実装」を終え、git pull してから再開すること。")
    # 両ホストが別々に作っても同じ対応表になるよう、巡の番号だけから決まる乱数で割り当てる
    rng = random.Random(f"java_skill_check:{args.round}")
    ids = rng.sample(range(100, 1000), len(CONDS))
    assigned = dict(zip(CONDS, [f"S{n}" for n in ids]))
    impls = {assigned[c]: c for c in CONDS if c not in missing}
    reviewers = dict(zip([f"R{n}" for n in rng.sample(range(1, 5), 4)], EVALS))
    pairs, by_model = [], {}
    for c in CONDS:
        by_model.setdefault(CONDS[c]["model_key"], []).append(c)
    for n, model in enumerate(rng.sample(sorted(by_model), len(by_model)), 1):
        members = by_model[model]
        rng.shuffle(members)
        if all(m not in missing for m in members):
            pairs.append({"pair": f"P{n}", "X": assigned[members[0]], "Y": assigned[members[1]]})
    data = {"implementations": impls, "reviewers": reviewers, "pairs": pairs}
    write_json(path, data)
    say(f"盲検 ID を割り当てた: {path}")
    return data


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
    for bid in sorted(bmap):
        cond = CONDS[bmap[bid]]
        out = results_dir(args) / "acceptance" / f"{bid}.json"
        if out.exists() or (args.host and cond["host"] != args.host) or (args.only_blind and args.only_blind != bid):
            continue
        work = WORK / rdir(args) / "acceptance" / bid
        fresh(work)
        impl = work / "impl"
        shutil.copytree(run_dir(bmap[bid], args) / "workspace", impl, ignore=SKIP)
        gradlew = impl / ("gradlew.bat" if os.name == "nt" else "gradlew")
        build = {"title": "クリーンな状態から ./gradlew build が成功し、テストが 1 件以上実行され、失敗がない", "pass": False}
        if gradlew.exists():
            if os.name != "nt":
                gradlew.chmod(0o755)
            env = dict(os.environ, GRADLE_USER_HOME=str(WORK / "gradle-home"))
            say(f"受入確認 {bid}: ビルド")
            with open(work / "build.log", "wb") as log:
                try:
                    code = subprocess.run([str(gradlew), "build", "--no-daemon"], cwd=impl, env=env, stdout=log,
                                          stderr=log, timeout=1800).returncode
                except subprocess.TimeoutExpired:
                    code = "timeout"
            total, failed, skipped = test_counts(impl)
            build.update(exit_code=code, tests_executed=total, tests_failed=failed, tests_skipped=skipped,
                         **{"pass": code == 0 and total > 0 and failed == 0})
        else:
            build["detail"] = "Gradle Wrapper がない"
        jar = impl / "build" / "libs" / "facility-service.jar"
        jar_case = {"title": "build/libs/facility-service.jar が生成される", "pass": jar.exists()}
        result_file = work / "acceptance.json"
        subprocess.run([sys.executable, str(ROOT / "evaluation" / "tools" / "run_acceptance.py"), "--jar", str(jar),
                        "--out", str(result_file), "--work", str(work / "run")], stdout=subprocess.DEVNULL)
        report = read_json(result_file) if result_file.exists() else {"cases": {}}
        cases = {"B01": build, "B02": jar_case}
        cases.update(report["cases"])
        passed = sum(1 for c in cases.values() if c["pass"])
        write_json(out, {"blind_id": bid, "executed_at": report.get("executed_at"), "os": os.name,
                         "cases": cases, "summary": {"passed": passed, "total": len(cases)}})
        say(f"受入確認 {bid}: {passed}/{len(cases)} 件合格")


# --- 審査 -----------------------------------------------------------------------
def phase_review(args):
    bmap = blind_map(args)["implementations"]
    acceptance(args)
    for eid, e in EVALS.items():
        if e["host"] != args.host or (args.only and args.only != eid):
            continue
        for bid in sorted(bmap):
            out = results_dir(args) / "reviews" / eid / f"{bid}.json"
            if out.exists():
                continue
            work = WORK / rdir(args) / "review" / eid / bid
            fresh(work)
            shutil.copytree(run_dir(bmap[bid], args) / "workspace", work / "impl", ignore=SKIP)
            shutil.copytree(ROOT / "scenario", work / "scenario")
            for name in ("rubric.md", "review-result.template.json"):
                shutil.copy2(ROOT / "evaluation" / name, work / name)
            shutil.copy2(ROOT / "prompts" / "REVIEW.md", work / "REVIEW.md")
            install_skill(args.host, work, e)
            git_init(work)
            say(f"審査 {eid} {bid}（{e['model_label']}、スキル {e['skill']}）を開始")
            logdir = WORK / rdir(args) / "logs" / "review" / eid / bid
            record = launch(args.host, e, work, "review", logdir)
            check_run(record, f"審査 {eid} {bid}")
            result = work / "result.json"
            data = None
            if result.exists():
                try:
                    data = read_json(result)
                except ValueError:
                    data = None
            if data is None:
                if record["exit_code"] != 0 and not record["timed_out"]:
                    raise Stop(f"審査 {eid} {bid}: 結果が保存されないまま終了コード {record['exit_code']} で終了した。"
                               "認証、利用上限、ネットワークを確認すること。この件は格納していない。")
                data = {"status": "no_result", "rubric": {}, "severe": [], "findings": []}
            data.update(blind_id=bid, evaluator_condition=eid, session=record)
            write_json(out, data)
            shutil.copytree(logdir, results_dir(args) / "reviews" / eid / "logs" / bid, dirs_exist_ok=True)
            say(f"審査 {eid} {bid} を格納（{record['wall_clock_seconds']} 秒）")


# --- 全体評価 -------------------------------------------------------------------
def prepare_overall(args, judge):
    bmap = blind_map(args, create=False)
    if not bmap:
        raise Stop("盲検 ID が未割当である。先に「各評価」を終えること。")
    work = WORK / rdir(args) / "overall" / judge
    fresh(work)
    for bid, cond in bmap["implementations"].items():
        acc = results_dir(args) / "acceptance" / f"{bid}.json"
        if not acc.exists():
            raise Stop(f"受入確認が未実施である: {bid}。両方のホストで「各評価」を終え、git pull してから再開すること。")
        shutil.copytree(run_dir(cond, args) / "workspace", work / "implementations" / bid, ignore=SKIP)
        (work / "acceptance").mkdir(exist_ok=True)
        shutil.copy2(acc, work / "acceptance" / f"{bid}.json")
    for rid, ev in bmap["reviewers"].items():
        for bid in bmap["implementations"]:
            src = results_dir(args) / "reviews" / ev / f"{bid}.json"
            if not src.exists():
                raise Stop(f"審査が未実施である: {ev} {bid}。両方のホストで「各評価」を終え、git pull してから再開すること。")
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
    shutil.copy2(ROOT / "prompts" / "JUDGE.md", work / "JUDGE.md")
    git_init(work)
    return work


def phase_overall(args):
    for jid, j in JUDGES.items():
        if j["host"] != args.host:
            continue
        base = results_dir(args) / "overall" / jid
        work = WORK / rdir(args) / "overall" / jid
        if not (base / "result.json").exists():
            prepare_overall(args, jid)
            say(f"全体評価 {jid}（判定）を開始")
            record = launch(args.host, j, work, "judge", WORK / rdir(args) / "logs" / "overall" / jid / "judge")
            check_run(record, f"全体評価 {jid}（判定）")
            if not (work / "result.json").exists():
                raise Stop(f"全体評価 {jid}: 判定が保存されなかった（終了コード {record['exit_code']}）。この件は格納していない。")
            base.mkdir(parents=True, exist_ok=True)
            shutil.copy2(work / "result.json", base / "result.json")
            write_json(base / "judge-session.json", record)
            say(f"全体評価 {jid}（判定）を格納")
        aggregate(args)
        if not (base / "report.md").exists():
            if not (work / "implementations").exists():
                prepare_overall(args, jid)
            shutil.copy2(base / "result.json", work / "result.json")
            shutil.copy2(results_dir(args) / "summary.md", work / "summary.md")
            shutil.copy2(results_dir(args) / "blind-map.json", work / "blind-map.json")
            shutil.copy2(ROOT / "conditions" / "conditions.json", work / "conditions.json")
            shutil.copy2(ROOT / "docs" / "test-plan.md", work / "test-plan.md")
            shutil.copy2(ROOT / "prompts" / "WRITEUP.md", work / "WRITEUP.md")
            git_init(work)
            say(f"全体評価 {jid}（所見）を開始")
            record = launch(args.host, j, work, "report", WORK / rdir(args) / "logs" / "overall" / jid / "report")
            check_run(record, f"全体評価 {jid}（所見）")
            if not (work / "report.md").exists():
                raise Stop(f"全体評価 {jid}: 所見が保存されなかった（終了コード {record['exit_code']}）。この件は格納していない。")
            shutil.copy2(work / "report.md", base / "report.md")
            write_json(base / "report-session.json", record)
            say(f"全体評価 {jid}（所見）を格納")


# --- 集計 -----------------------------------------------------------------------
def rubric_total(review):
    scores = [v.get("score") for v in review.get("rubric", {}).values() if isinstance(v, dict)]
    return sum(s for s in scores if isinstance(s, (int, float)))


def aggregate(args):
    bmap = blind_map(args, create=False)
    if not bmap:
        raise Stop("盲検 ID が未割当である。")
    rev = {v: k for k, v in bmap["implementations"].items()}
    res = results_dir(args)
    rows = []
    for cid, c in CONDS.items():
        bid = rev.get(cid)
        row = {"condition": cid, "model": c["model_label"], "skill": c["skill"], "blind_id": bid}
        acc = res / "acceptance" / f"{bid}.json"
        row["acceptance"] = read_json(acc)["summary"]["passed"] if bid and acc.exists() else None
        run = run_dir(cid, args) / "run.json"
        row["seconds"] = read_json(run).get("wall_clock_seconds") if run.exists() else None
        for ev in EVALS:
            path = res / "reviews" / ev / f"{bid}.json"
            if bid and path.exists():
                review = read_json(path)
                row[ev] = rubric_total(review)
                row[ev + "_findings"] = len(review.get("findings", []))
            else:
                row[ev] = row[ev + "_findings"] = None
        rows.append(row)
    by = {r["condition"]: r for r in rows}

    def cell(v):
        return "－" if v is None else str(v)

    def diff(a, b):
        return "－" if a is None or b is None else f"{b - a:+g}"

    evs = list(EVALS)
    lines = [f"# 集計（{rdir(args)}）", "",
             "盲検を解除した集計である。評価者と、判定の段階の全体評価者には渡さない。", "",
             "## 実装コンディション別の結果", "",
             "| コンディション | モデル | スキル | 盲検ID | 受入確認の合格数 | 所要秒数 | " + " | ".join(f"{e} 採点" for e in evs)
             + " | " + " | ".join(f"{e} 指摘数" for e in evs) + " |",
             "| --- | --- | --- | --- | --- | --- | " + " | ".join("---" for _ in evs * 2) + " |"]
    for r in rows:
        lines.append(f"| {r['condition']} | {r['model']} | {'あり' if r['skill'] == 'on' else 'なし'} | {cell(r['blind_id'])} | "
                     f"{cell(r['acceptance'])} | {cell(r['seconds'])} | " + " | ".join(cell(r[e]) for e in evs) + " | "
                     + " | ".join(cell(r[e + '_findings']) for e in evs) + " |")
    lines += ["", "## 同一モデルの対の差（スキルあり − スキルなし）", "",
              "| モデル | 受入確認の合格数 | " + " | ".join(f"{e} 採点" for e in evs) + " |",
              "| --- | --- | " + " | ".join("---" for _ in evs) + " |"]
    models = {}
    for c in CONDS.values():
        models.setdefault(c["model_key"], {})[c["skill"]] = c["id"]
    for pair in models.values():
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
            lines += [f"- {JUDGES[judge]['model_label']}: 未実施", ""]
            continue
        try:
            verdicts = {p.get("pair"): p for p in read_json(path).get("pairs", []) if isinstance(p, dict)}
        except ValueError:
            verdicts = {}
        lines += [f"### {JUDGES[judge]['model_label']}", "", "| 対 | モデル | 優れている側 | 確信度 |", "| --- | --- | --- | --- |"]
        for p in bmap["pairs"]:
            v = verdicts.get(p["pair"], {})
            side = v.get("better")
            winner = "同等" if side not in ("X", "Y") else (
                "スキルあり" if CONDS[bmap["implementations"][p[side]]]["skill"] == "on" else "スキルなし")
            model = CONDS[bmap["implementations"][p["X"]]]["model_label"]
            lines.append(f"| {p['pair']} | {model} | {winner if v else '－'} | {v.get('confidence', '－')} |")
        lines.append("")
    (res / "summary.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    write_json(res / "summary.json", rows)
    say(f"集計を作成した: {res / 'summary.md'}")


def status(args):
    res = results_dir(args)
    bmap = blind_map(args, create=False)
    rev = {v: k for k, v in bmap["implementations"].items()} if bmap else {}
    print(f"{rdir(args)}  作業用ディレクトリ: {WORK}")
    print(f"盲検 ID: {'割当済み' if bmap else '未割当'}")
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


# --- 実行の制御 -----------------------------------------------------------------
PHASES = {"impl": phase_impl, "review": phase_review, "overall": phase_overall}


def state_file(args):
    return WORK / f"runner-{args.phase}-{args.host}.json"


def pid_alive(pid):
    if os.name == "nt":
        out = subprocess.run(["tasklist", "/FI", f"PID eq {pid}", "/NH"], capture_output=True, text=True).stdout
        return str(pid) in out
    try:
        os.kill(pid, 0)
        return True
    except OSError:
        return False


def run(args):
    WORK.mkdir(parents=True, exist_ok=True)
    state = {"pid": os.getpid(), "phase": args.phase, "host": args.host, "round": args.round, "started_at": now(),
             "finished": False, "result": None}
    write_json(state_file(args), state)
    try:
        setup(args)
        probe(args)
        PHASES[args.phase](args)
        state.update(finished=True, result="完了", finished_at=now())
        say(f"{args.phase} の作業が完了した。git で格納物をコミットして push すること。")
    except Stop as stop:
        state.update(finished=True, result=f"停止: {stop}", finished_at=now())
        say(f"停止: {stop}")
        write_json(state_file(args), state)
        sys.exit(2)
    except Exception as ex:  # noqa: BLE001
        state.update(finished=True, result=f"異常終了: {type(ex).__name__}: {ex}", finished_at=now())
        write_json(state_file(args), state)
        raise
    write_json(state_file(args), state)


def start(args):
    WORK.mkdir(parents=True, exist_ok=True)
    sf = state_file(args)
    if sf.exists():
        st = read_json(sf)
        if not st.get("finished") and pid_alive(st["pid"]):
            print(f"すでに実行中である（PID {st['pid']}、開始 {st['started_at']}）。progress で状況を確認すること。")
            return
    log = WORK / f"runner-{args.phase}-{args.host}.log"
    cmd = [sys.executable, str(Path(__file__).resolve()), "--round", str(args.round), "run", args.phase,
           "--host", args.host]
    if args.only:
        cmd += ["--only", args.only]
    if args.partial:
        cmd += ["--partial"]
    kwargs = {"creationflags": subprocess.CREATE_NEW_PROCESS_GROUP | subprocess.DETACHED_PROCESS} if os.name == "nt" \
        else {"start_new_session": True}
    with open(log, "ab") as out:
        proc = subprocess.Popen(cmd, cwd=ROOT, stdin=subprocess.DEVNULL, stdout=out, stderr=out, **kwargs)
    print(f"開始した（PID {proc.pid}）。ログ: {log}")
    print("状況は python scripts/skillcheck.py progress で確認できる。")


def progress(args):
    found = False
    for sf in sorted(WORK.glob("runner-*.json")):
        st = read_json(sf)
        found = True
        alive = not st.get("finished") and pid_alive(st["pid"])
        if st.get("finished"):
            label = st["result"]
        else:
            label = "実行中" if alive else "中断（プロセスが見つからない。同じ start コマンドで再開できる）"
        print(f"{st['phase']} / {st['host']} / {st['round']} 巡目: {label}（開始 {st['started_at']}）")
        log = sf.with_suffix(".log")
        if log.exists():
            for line in log.read_text(encoding="utf-8", errors="replace").splitlines()[-6:]:
                print("    " + line[:300])
    if not found:
        print("裏で動いている作業はない。")
    print()
    status(args)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--round", type=int, default=1)
    sub = ap.add_subparsers(dest="cmd", required=True)

    def add(name, fn, host=False, phase=False):
        p = sub.add_parser(name)
        if phase:
            p.add_argument("phase", choices=list(PHASES))
            p.add_argument("--only")
            p.add_argument("--partial", action="store_true", help="実装がそろっていなくても盲検 ID を割り当てる（試行用）")
        if host:
            p.add_argument("--host", required=True, choices=HOSTS)
        p.set_defaults(fn=fn, only_blind=None)
        return p

    add("setup", setup, host=True)
    add("probe", probe, host=True).add_argument("--force", action="store_true")
    add("run", run, host=True, phase=True).set_defaults(force=False)
    add("start", start, host=True, phase=True)
    add("progress", progress)
    add("status", status)
    acc = add("acceptance", acceptance)
    acc.add_argument("--host", choices=HOSTS)
    acc.add_argument("--only-blind")
    acc.set_defaults(partial=False)
    add("aggregate", aggregate)
    args = ap.parse_args()
    try:
        args.fn(args)
    except Stop as stop:
        sys.exit(f"停止: {stop}")


if __name__ == "__main__":
    main()
