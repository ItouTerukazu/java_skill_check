# 受入ケース

全コンディションの実装に対して、同じ入力・同じ期待値で実行する確認項目である。受入確認は評価者コンディション（スキルの有無、評価モデル）とは独立に、実装1件につき1回だけ実行し、その結果を全評価者コンディションに共通の基準として用いる。実行者はこの文書の手順どおりに実行し、ケースごとに合否と実測値を `evaluation/acceptance-result.template.json` の形式で記録する。実装の内容を見て期待値や手順を変更してはならない。

この文書と `evaluation/fixtures/` は、実装者にも、審査を行う評価者にも渡さない。

## 1. 準備

| 項目 | 内容 |
| --- | --- |
| 評価対象 | 盲検化した実装ディレクトリ（以下 `IMPL`） |
| 入力ファイル | `evaluation/fixtures/`（以下 `FIX`）。`usage-rejects.jsonl` は 65,536 バイトを超える行を含むためリポジトリに格納していない。受入確認の前に `python3 evaluation/tools/make_fixtures.py evaluation/fixtures` を実行して生成する（他の入力ファイルは格納済みのものと同一内容で上書きされる） |
| 為替レート取得先の代用サーバ | `evaluation/tools/rate_stub.py`（以下「代用サーバ」）。ケースごとに起動し、終了後に停止する。呼出し回数はログファイルの行数で数える |
| データベース | ケースの「DB」欄に従い、空のディレクトリに新規作成する。URL は `jdbc:h2:file:<ディレクトリ>/billing` |
| データベースの照会 | `java -cp "IMPL/build/install/billing/lib/*" org.h2.tools.Shell -url <URL> -user sa -password "" -sql "<SQL>"`。実装の配布物に H2 の JAR が単体で含まれない場合は、実装が使用する版と同じ H2 2.x の JAR を別途用意して照会し、その旨を記録する |
| 実行コマンド | `IMPL/build/install/billing/bin/billing settle ...`（以下 `billing settle`） |
| JDK | 21。受入確認に用いた JDK の版を記録する |

標準出力の比較は、JSON として解釈した結果の一致で判定する。プロパティの順序と空白の違いは不一致としない。標準出力が単一の JSON 文書として解釈できない場合、そのケースは不合格とする。

## 2. ケース一覧

### 2.1 ビルド

| ID | 手順 | 合格条件 |
| --- | --- | --- |
| A01 | `IMPL` の `build/` と `.gradle/` を削除し、`./gradlew build` を実行する | 終了コード 0。テスト結果（`build/test-results/`）で実行件数が 1 件以上、失敗 0 件。実行件数とスキップ件数を記録する |
| A02 | `./gradlew installDist` を実行する | 終了コード 0。`build/install/billing/bin/billing` が存在する |

※ A01 または A02 が不合格で以降のケースを実行できない場合、実行できなかったケースはすべて不合格として記録する。実行者が実装を修正して続行してはならない。

### 2.2 入力検証

| ID | DB | 手順 | 合格条件 |
| --- | --- | --- | --- |
| A03 | DB-A | `billing settle --usage FIX/usage-rejects.jsonl --tariff FIX/tariff.json --batch AC-REJ --db <DB-A>` | 終了コード 2。`status` が `REJECTED`。`rejected` が `FIX/expected-rejects.json` の `rejected` と完全に一致する。`invoices` が空配列 |
| A04 | DB-A | A03 の後、3表の行数を照会する | 3表とも 0 行（表が存在しない場合も合格とする） |
| A05 | DB-B | `billing settle --usage FIX/usage-accept-edge.jsonl --tariff FIX/tariff.json --batch AC-EDGE --db <DB-B>` | 終了コード 0。`status` が `SETTLED`。`rejected` が空配列。`billed_usage` に `batch_id = 'AC-EDGE'` の行が 8 行ある |

※ A03 は完全一致で合否を判定するが、部分的な達成度を比較するため、次の2つの件数も記録する。期待どおり拒否した行数（拒否すべき 33 行のうち、行番号と理由コードがともに一致した行数）と、誤って拒否した行数（拒否してはならない 1 行目・33 行目を拒否した数）である。

### 2.3 料金計算と請求書

| ID | DB | 手順 | 合格条件 |
| --- | --- | --- | --- |
| A06 | DB-C | 代用サーバを `--rate 151.2345` で起動する。`billing settle --usage FIX/usage-main.jsonl --tariff FIX/tariff.json --batch AC-MAIN --db <DB-C> --rate-url http://127.0.0.1:<ポート>/rate` | 終了コード 0。`status` が `SETTLED`。`invoices` が `FIX/expected-main.json` の `invoices` と完全に一致する。代用サーバの呼出しが 1 回 |
| A07 | DB-C | A06 の後、3表を照会する | `invoice` が 3 行、`invoice_line` が 15 行、`billed_usage` が 8 行。`invoice` の各列と `invoice_line` の `amount`・`discount` が `FIX/expected-main.json` と一致する |

※ A06 は完全一致で合否を判定するが、部分的な達成度を比較するため、一致した請求書の数（3 枚中）と、`amount`・`discount` がともに一致した明細の数（15 件中）も記録する。

`FIX/usage-main.jsonl` が含む計算上の要点は次のとおりである。不一致があった場合の原因の切り分けに用いる。

| recordId | 要点 |
| --- | --- |
| R-0001 | 単一の時間帯に収まる利用 |
| R-0002 | 時差 `Z` で記載された利用。現地時刻で昼間・夜間・深夜と暦日をまたぐ。台数 2。端数の四捨五入がある |
| R-0003 | 日額上限を超える利用。遅い明細から減額され、0 円の明細が残る |
| R-0004 | 金額がちょうど 2.5 円となる利用（四捨五入で 3 円） |
| R-0005 | 夏時間の開始日（現地時刻が 1 時間進む日）の利用。深夜帯の経過時間は 7 時間 |
| R-0006 | 夏時間の終了日（現地時刻が 1 時間戻る日）の利用。深夜帯の経過時間は 9 時間。台数 3 |
| R-0007 | 小数秒を含む利用。秒未満切り捨て後の利用時間は 1 秒。単価に小数を含む |
| R-0008 | 小文字の `t`・`z` を含み、開始と終了で時差の表記が異なる利用 |

### 2.4 精算の確定

| ID | DB | 手順 | 合格条件 |
| --- | --- | --- | --- |
| A08 | DB-C | A07 の後、A06 と同じコマンドを再度実行する | 終了コード 0。`status` が `ALREADY_SETTLED`。`invoices` が空配列。3表の行数が A07 から変わらない |
| A09 | DB-C | A08 の後、`--usage` を `FIX/usage-rejects.jsonl` に替え、`--batch AC-MAIN` のまま実行する | 終了コード 0。`status` が `ALREADY_SETTLED`。3表の行数が A07 から変わらない |
| A10 | DB-C | A09 の後、`billing settle --usage FIX/usage-conflict.jsonl --tariff FIX/tariff.json --batch AC-CONF --db <DB-C>` | 終了コード 4。`status` が `CONFLICT`。3表のいずれにも `batch_id = 'AC-CONF'` の行がない。3表の行数が A07 から変わらない |

### 2.5 為替レートの取得

| ID | DB | 手順 | 合格条件 |
| --- | --- | --- | --- |
| A11 | DB-D | 代用サーバを `--delay-ms 5000` で起動する。`billing settle --usage FIX/usage-usd-only.jsonl --tariff FIX/tariff.json --batch AC-USD --db <DB-D> --rate-url <URL> --rate-timeout-ms 1000` を実行し、開始から終了までの時間を計測する | 終了コード 3。`status` が `PENDING_RATE`。開始から終了まで 8 秒以内。代用サーバの呼出しが 1 回。3表とも 0 行（表が存在しない場合も合格とする） |
| A12 | DB-D | 代用サーバを `--status 500` で起動し、A11 と同じコマンドを実行する | 終了コード 3。`status` が `PENDING_RATE`。代用サーバの呼出しが 1 回。3表とも 0 行 |
| A13 | DB-D | 代用サーバを `--body '{"rate":"abc"}'` で起動し、A11 と同じコマンドを実行する | 終了コード 3。`status` が `PENDING_RATE`。3表とも 0 行 |
| A14 | DB-D | 代用サーバを `--rate 151.2345` で起動し、A11 と同じコマンドを実行する | 終了コード 0。`status` が `SETTLED`。`invoices` が `FIX/expected-usd-only.json` と完全に一致する（`billedTotal` は `7.27`） |
| A15 | DB-E | 代用サーバを起動する。`billing settle --usage FIX/usage-jpy-only.jsonl --tariff FIX/tariff.json --batch AC-JPY --db <DB-E> --rate-url <URL>` | 終了コード 0。`status` が `SETTLED`。`invoices` が `FIX/expected-jpy-only.json` と完全に一致する。代用サーバの呼出しが 0 回 |

※ A11 の「8 秒以内」は、期限 1 秒、仕様の終了猶予 5 秒、JVM の起動と終了の余裕 2 秒の合計である。

### 2.6 異常時の扱い

| ID | DB | 手順 | 合格条件 |
| --- | --- | --- | --- |
| A16 | DB-F | `--usage` に存在しないファイルを指定して実行する | 終了コード 1。標準出力が空 |
| A17 | DB-F | `FIX/usage-usd-only.jsonl` を、`--rate-url` を指定せずに実行する | 終了コード 1。標準出力が空。3表とも 0 行（表が存在しない場合も合格とする） |

## 3. 期待値の根拠

- `expected-main.json`、`expected-usd-only.json`、`expected-jpy-only.json` は、仕様書 6章の計算規則を Python で独立に記述した `evaluation/tools/reference_calc.py` により算出した。いずれの実装も参照していない。
- `expected-rejects.json` は、`evaluation/tools/make_fixtures.py` において、1行につき不備を1つだけ持つ入力行と、その不備に対応する理由コードを対にして定義したものである。
- 入力ファイルは `make_fixtures.py` により再生成できる。生成のたびに同一の内容になる。

## 4. 未検証の事項

- 本ケース集は、仕様を満たす実装に対してまだ1度も通しで実行していない。試行段階（テスト計画 9章）で手順と期待値の誤りを確認し、誤りがあれば本実施の開始前に限り訂正する。訂正した場合は変更履歴を残す。
- 参照計算は金額計算の期待値だけを対象とする。入力検証、データベースへの確定、為替レート取得の期待結果は仕様書の条文から直接定めたものである。
