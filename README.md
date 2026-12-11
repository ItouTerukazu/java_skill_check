# java_skill_check

`automationjp/agentic-plugins` の java-implementation スキルが、Java 実装の補助として有効かどうかを、スキルの有無による比較で確認するためのリポジトリである。計画、比較条件、お題、評価資料、および各コンディションの実装と評価結果を格納する。

全体の計画は [docs/test-plan.md](docs/test-plan.md) を参照する。

## 比較の概要

| 項目 | 内容 |
| --- | --- |
| 実装 | 6 モデル（Codex: Astra、Sol、Terra。Claude Code: Fable、Opus、Sonnet）× スキルの有無 = 12 コンディション |
| 評価 | 2 モデル（Claude Fable 5.2、Astra）× スキルの有無 = 4 コンディション。それぞれが実装 12 件すべてを審査する |
| お題 | 共用設備利用料の精算バッチの新規実装（Java 21、Gradle、H2） |
| 進め方 | スキルなしの実装、スキルありの実装、受入確認、スキルなしの評価、スキルありの評価の順 |

## 格納物

| ファイル | 内容 |
| --- | --- |
| `docs/test-plan.md` | テスト計画 |
| `conditions/conditions.json` | 実装コンディション 12 件と評価者コンディション 4 件の定義 |
| `conditions/<コンディション>/condition.json` | コンディションごとの定義。実装の成果物は同じフォルダの `run-<巡の番号>/` に格納する |
| `conditions/run.template.json` | 実行記録の様式 |
| `scenario/TASK.md` | 実装者への依頼文 |
| `scenario/SPEC.md` | お題の仕様書 |
| `prompts/implementer.md` | 実装セッションへの入力と、実行中の応答の規則 |
| `prompts/evaluator.md` | 審査セッションへの依頼文 |
| `prompts/acceptance.md` | 受入確認の依頼文 |
| `evaluation/rubric.md` | 審査基準（採点 10 項目、重大事項、指摘の記録） |
| `evaluation/acceptance-cases.md` | 受入ケース 17 件の手順と合格条件 |
| `evaluation/fixtures/` | 受入ケースの入力ファイルと期待値。`usage-rejects.jsonl` だけは格納せず、`make_fixtures.py` で生成する |
| `evaluation/tools/reference_calc.py` | 金額計算の期待値を仕様書から独立に算出する参照計算 |
| `evaluation/tools/make_fixtures.py` | 入力ファイルの生成（同一内容を再生成できる） |
| `evaluation/tools/rate_stub.py` | 為替レート取得先の代用サーバ |
| `evaluation/acceptance-result.template.json` | 受入確認の記録様式 |
| `evaluation/review-result.template.json` | 審査の記録様式 |
| `results/` | 盲検 ID の対応表、受入確認と審査の結果、集計の格納先 |

## 取扱い上の注意

- 実装者に渡すのは `scenario/` の2ファイルだけである。`evaluation/`、`results/`、`conditions/`、`docs/` は実装者に見せない。
- 審査を行う評価者に、受入ケースの資料と結果を渡さない。
- 実装と審査は、このリポジトリの外に作った作業ディレクトリで行い、終了後に成果物を格納する。
