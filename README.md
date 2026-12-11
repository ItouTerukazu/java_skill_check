# java_skill_check

`automationjp/agentic-plugins` の java-implementation スキルが、Java 実装の補助として有効かどうかを、スキルの有無による比較で確認するためのリポジトリである。計画、比較条件、お題、評価資料、および各コンディションの実装と評価結果を格納する。

全体の計画は [docs/test-plan.md](docs/test-plan.md)、Codex と Claude Code の進行手順は [docs/runbook.md](docs/runbook.md) を参照する。

## 比較の概要

| 項目 | 内容 |
| --- | --- |
| お題 | 共用設備の予約・精算サービスの新規実装（REST API、CQRS、イベントソーシング。Java 25、Spring Boot 4、Gradle 9、H2） |
| 実装 | 6 モデル（Codex: Astra、Sol、Terra。Claude Code: Fable、Opus、Sonnet）× スキルの有無 = 12 コンディション |
| 受入確認 | 受入ケース 37 件をスクリプトで実行する。評価者に依存しない共通の基準 |
| 審査 | 2 モデル（Sol 超高、Opus 超高）× スキルの有無 = 4 コンディション。それぞれが実装 12 件すべてを審査する |
| 全体評価 | Astra と Fable が、同一モデルの対（スキルあり・なし）の比較と、審査の検証を行い、全体の所見をまとめる |

## 進め方

1. このリポジトリを PC に取得する。JDK 25 と Python 3.9 以上が必要である。
2. Codex と Claude Code のそれぞれで、このリポジトリを開く。権限の確認で止まらずにファイルの書込みとコマンドの実行を行える設定で起動する。
3. 次の依頼を順に与える。各ホストは `docs/runbook.md` に従い、自分の担当分をサブエージェントに実施させて、成果物を格納する。

| 順 | 依頼 | 前提 |
| --- | --- | --- |
| 1 | 「各実装を実施してください」 | なし（最初に準備が自動で行われる） |
| 2 | 「各評価を実施してください」 | 両ホストの実装 12 件が格納されていること |
| 3 | 「全体評価を実施してください」 | 受入確認 12 件と審査 48 件が格納されていること |

依頼は途中で中断しても、同じ依頼を再度与えれば、未実施の件から再開する。進み具合は `python scripts/skillcheck.py status` で確認できる。本実施の前に、「0 巡目として C03 だけ実装してください」（Claude Code では C06）のように1件だけ試行することを推奨する。

## 格納物

| ファイル | 内容 |
| --- | --- |
| `AGENTS.md`、`CLAUDE.md` | 3つの依頼を受けたセッションを `docs/runbook.md` へ導く、最小限の作業規約 |
| `docs/runbook.md` | 進行手順（依頼と作業の対応、ホストごとの担当、共通の規則、依頼ごとの手順） |
| `docs/test-plan.md` | テスト計画 |
| `conditions/conditions.json` | 実装コンディション 12 件、評価者コンディション 4 件、全体評価者 2 件の定義 |
| `conditions/<コンディション>/condition.json` | コンディションごとの定義。実装の成果物は同じフォルダの `run-<巡の番号>/` に格納する |
| `conditions/run.template.json` | 実行記録の様式 |
| `scenario/TASK.md` | 実装者への依頼文 |
| `scenario/SPEC.md` | お題の仕様書 |
| `prompts/REVIEW.md` | 審査の依頼文（評価用ディレクトリへ複製される） |
| `prompts/JUDGE.md` | 全体評価の依頼文（盲検の状態での判定） |
| `prompts/REPORT-TASK.md` | 全体評価の依頼文（盲検を解除した後の所見） |
| `.claude/agents/` | Claude Code のサブエージェントの定義（実装 6、審査 2、全体評価 1） |
| `.codex/config.toml` | Codex のプロジェクト設定。Codex のサブエージェントの定義（`.codex/agents/`）は準備のコマンドが生成する |
| `.claude/skills/java-implementation/`、`.agents/skills/java-implementation/` | 評価対象のスキル（`automationjp/agentic-plugins` のコミット `64d0950` の写し） |
| `evaluation/rubric.md` | 審査基準（採点 10 項目、重大事項、指摘の記録） |
| `evaluation/review-result.template.json` | 審査の記録様式 |
| `evaluation/overall-result.template.json` | 全体評価者の判定の記録様式 |
| `evaluation/acceptance-cases.md` | 受入ケース 37 件の説明と、スクリプトの検証状況 |
| `evaluation/tools/run_acceptance.py` | 受入確認のスクリプト（サービスを起動し、HTTP で 35 件を確認する） |
| `evaluation/tools/reference_calc.py` | 利用料と請求書の期待値を、仕様書から独立に算出する参照計算 |
| `evaluation/tools/reference_server.py` | 受入確認のスクリプトを検証するための、仕様の参照サーバ |
| `evaluation/tools/rate_stub.py` | 為替レート取得先の代用サーバ |
| `evaluation/fixtures/tariff.json` | 受入確認に用いる料金表 |
| `scripts/skillcheck.py` | 進行を補助するスクリプト（準備、作業用ディレクトリと依頼文の用意、格納、盲検化、受入確認、集計、進み具合の表示） |
| `scripts/agent-texts.json` | サブエージェントの定義に用いる文面 |
| `results/` | 盲検 ID の対応表、受入確認・審査・全体評価の結果、集計の格納先 |

## 取扱い上の注意

- 実装のサブエージェントに渡すのは `scenario/` の2ファイルだけである。審査のサブエージェントには、受入確認の結果と盲検 ID の対応表を伝えない。
- サブエージェントの作業は `.work/`（Git の管理対象外）の中で行われ、終了後に成果物が `conditions/` と `results/` へ格納される。
- 全体の計画は `docs/test-plan.md`、前提と未確認の事項は同 11章を参照する。
- このリポジトリは非公開とする。
