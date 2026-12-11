# pgJDBC 42.7.13: 2026-07-06修正差分
確認日2026-12-11。固定driver原本、merge済み3PRと回帰試験差分を照合。DB/driver実行は未実施。driverとserver版、設定を別々に確認。

## PGJ-42713-PATH — search_path通知とstatement cache
発動: pgJDBC 42.7.13、server-prepared statement再利用とsearch_path変更（関数内を含む）。
差分: PR #4259でPostgreSQL 18+のGUC_REPORTによるParameterStatus受信時に旧値との違いでcache無効化。通知するserverでは従来のSET/RESET文字列検出を省略。17以下の非通知環境はtop-level検出に依存。PostgreSQL 9.3以降のserver側再planは別機構で、通知を見逃すことは「必ず旧schemaの行を取得」と同義でない。異なる列構成の結果型エラーとtenant分離を区別。
試験: SchemaTestを参考に異なる列型の同名表2schema、同一statement、関数内path変更、autosave固定、17/18比較。行/列型/SQLState/transaction状態を照合。
根拠: [PR #4259, merge 78686226f37806dd7e4e3e7cfefb4add72a8edf9](https://github.com/pgjdbc/pgjdbc/pull/4259)、[QueryExecutorImpl REL42.7.13](https://github.com/pgjdbc/pgjdbc/blob/REL42.7.13/pgjdbc/src/main/java/org/postgresql/core/v3/QueryExecutorImpl.java)、[SchemaTest](https://github.com/pgjdbc/pgjdbc/blob/REL42.7.13/pgjdbc/src/test/java/org/postgresql/test/jdbc4/jdbc41/SchemaTest.java)、[server-prepare](https://jdbc.postgresql.org/documentation/server-prepare/)。

## PGJ-42713-DDL — 同一session DDL後のre-prepare
発動: pgJDBC 42.7.13でserver-prepared statement再利用とDDLによる結果型変化。
差分: PR #4067でflushCacheOnDdl既定trueを追加。同一sessionでCREATE/DROP/ALTERのCommandCompleteを受けてepoch更新、次回再prepare。falseで旧挙動。別接続のmigrationまで検出保証しない。autosaveによるrollback/retryは別。
試験: 同一/別接続DDL、設定true/false、autoCommit/transaction、prepareThresholdを分離し結果型・SQLState・transaction状態を観測。
根拠: [PR #4067, merge 3fbf771c2d66f5e7d79ba074eec0446c748f60f7](https://github.com/pgjdbc/pgjdbc/pull/4067)、[PGProperty REL42.7.13](https://github.com/pgjdbc/pgjdbc/blob/REL42.7.13/pgjdbc/src/main/java/org/postgresql/PGProperty.java)、[QueryExecutorImpl](https://github.com/pgjdbc/pgjdbc/blob/REL42.7.13/pgjdbc/src/main/java/org/postgresql/core/v3/QueryExecutorImpl.java)、[AutoRollbackTest](https://github.com/pgjdbc/pgjdbc/blob/REL42.7.13/pgjdbc/src/test/java/org/postgresql/test/jdbc2/AutoRollbackTest.java)。

## PGJ-42713-BATCH — 128行上限撤廃・無bind修正
発動: pgJDBC 42.7.13、reWriteBatchedInserts有効、rewrite可能なSQL。
差分: PR #4207で固定128行上限からbind数とprotocol上限に基づく分割へ変更。extended protocolでは65535/bind数と行上限の小さい方を2の累乗へ切下げ（実装上限32768）。1 bind/行で32768、4 bind/行で8192、cap=1000なら最大512。reWriteBatchedInsertsSize=0は未指定、正値で上限指定。無bindは未指定時1024行、simple query modeはbind protocol上限の扱いが異なる。旧版の無bind256行以上の例外も修正された。全batchが常に最大行数になるとは限らない。
試験: 0/1/4 bind、128/256境界、cap、extended/simpleで生成statement数・実DB行・更新件数・失敗時結果・メモリ/latencyを比較。実測なしに性能向上率を主張しない。
根拠: [PR #4207, merge 9506e54d10f509477e9e7bd54f53c2955adaa5a8](https://github.com/pgjdbc/pgjdbc/pull/4207)、[PgPreparedStatement REL42.7.13](https://github.com/pgjdbc/pgjdbc/blob/REL42.7.13/pgjdbc/src/main/java/org/postgresql/jdbc/PgPreparedStatement.java)、[PGProperty](https://github.com/pgjdbc/pgjdbc/blob/REL42.7.13/pgjdbc/src/main/java/org/postgresql/PGProperty.java)、[DeepBatchedInsertStatementTest](https://github.com/pgjdbc/pgjdbc/blob/REL42.7.13/pgjdbc/src/test/java/org/postgresql/jdbc/DeepBatchedInsertStatementTest.java)。

共通: [42.7.13 official release 2026-07-06](https://jdbc.postgresql.org/changelogs/2026-07-06-42.7.13-release/)。

## 42.7.15更新時の確認（2026-11-23公開）
42.7.13は過去差分を調べるための固定版であり、導入推奨版ではない。公式42.7.15セキュリティリリースに42.7.14までの影響が示されている。実際に採用する版では修正情報、依存解決、DB互換性を確認する。以下は防御・データ整合の確認観点であり、実DB/接続試験は未実施。

## PGJ-42715-NUMERIC — BigDecimalのbinary表現限界
発動: pgJDBCでBigDecimalをNUMERICにbindし、binary transferを利用する経路、外部入力/計算で精度・scaleが境界を超え得る場合。
差分: 公式42.7.15ノートは42.3.0〜42.7.14のbinary numeric表現範囲外で別の値が格納され得る問題を報告。42.7.15のPgPreparedStatement.setBigDecimalはByteConverter.numericがIllegalArgumentExceptionを返す場合、text経路へ切り替えてserver側のエラー判定を受ける。JavaのBigDecimal演算の正確性はDBへの格納値を保証しない。text経路でも任意精度が格納可能という意味ではない。CVE-2026-134847。
試験: 修正版で業務許容範囲の値、境界外のscale/精度、binary/text経路を分け、SQLSTATE・格納値・transaction結果を独立比較。失敗を0や丸め値に置換しない。実データや攻撃入力を使わず隔離されたDBで合成値に限定。対象版が影響範囲なら修正版への更新と既存データ整合確認を優先。
根拠: [42.7.15 official release](https://jdbc.postgresql.org/changelogs/2026-11-23-42.7.15-release/)、[PgPreparedStatement REL42.7.15](https://github.com/pgjdbc/pgjdbc/blob/REL42.7.15/pgjdbc/src/main/java/org/postgresql/jdbc/PgPreparedStatement.java)。

## PGJ-42715-TLS — ssl/sslmode入力契約の厳格化
発動: pgJDBC 42.7.15移行/利用でTLS設定をURL/Properties/DataSourceから構成し、sslmodeを省略する場合。
差分: 42.7.14以前のSslMode.ofはsslmodeなしの場合にsslをbooleanとして解釈し、一部の不正な値をPREFERへ落としていた。42.7.15原本はnull/false→PREFER、空文字/true→VERIFY_FULL、その他→接続不能例外(SQLState 08001)とする。sslmodeを明示した場合はその判定経路が優先される。CVE-2026-134845の修正範囲を確認。PREFERはserver認証を要求する設定とは別であり、修正版を入れただけで安全なTLS接続になるわけではない。
試験: 配備設定の実効sslmode、構成の重複、正当な証明書・host名の検証と不正証明書の拒否を確認。無効設定に対してfail closed。TLSを必須とする契約をfallbackで弱めない。対象driver版とプールの実際の接続設定を照合。
根拠: [42.7.15 official release](https://jdbc.postgresql.org/changelogs/2026-11-23-42.7.15-release/)、[SslMode REL42.7.14](https://github.com/pgjdbc/pgjdbc/blob/REL42.7.14/pgjdbc/src/main/java/org/postgresql/jdbc/SslMode.java)、[SslMode REL42.7.15](https://github.com/pgjdbc/pgjdbc/blob/REL42.7.15/pgjdbc/src/main/java/org/postgresql/jdbc/SslMode.java)。

## PGJ-42714-AUTH — 認証ポリシーのfail-closed修正
確認日2026-12-11。発動: pgJDBC 42.7.11〜42.7.13でrequireAuthを明示した既存環境、または42.7.14以降への更新時に認証設定を確認する場合。
差分: CVE-2026-107314。旧版の空の許可集合や方式未指定の不正な設定は制約がない扱いになる問題があり、42.7.14で拒否に変更された。修正版は無効な設定を入力エラー(22023)、許可方式がない場合を認証拒否(08004)とする。未設定・有効な許可リスト・設定誤りを別に扱う。最新の修正版を評価し、運用設定を必要な正の許可リストへ移行する。接続失敗を避けるために認証要件を無効にしない。TLS/証明書/Channel Bindingも独立した契約。
試験: 修正版の隔離環境で承認済み認証方式だけを許可し、不正設定・許可されない方式の拒否、接続成功、SQLStateを確認。既存設定の監査を優先し、旧版に対する攻撃再現は行わない。
根拠: [42.7.14 official release 2026-10-07](https://jdbc.postgresql.org/changelogs/2026-10-07-42.7.14-release/)、[AuthMethod REL42.7.14](https://github.com/pgjdbc/pgjdbc/blob/REL42.7.14/pgjdbc/src/main/java/org/postgresql/core/AuthMethod.java)。公式修正情報と修正版ソースを照合、実認証試験未実施。

## PGJ-42714-PADDING — 宣言長と実データ長の不一致
確認日2026-12-11。発動: pgJDBC 42.7.4〜42.7.13で長さ指定のbinary/stream/LOB書込を利用している製品の監査、修正版への移行。
差分: CVE-2026-107315。旧版の実データが宣言長に満たない場合のpaddingに情報混入の可能性があり、42.7.14ではzero paddingへ修正。修正版でも短い入力が業務仕様上正しい値になるとは限らない。入力側は宣言長と実バイト数の一致を確認し、不一致を拒否するか仕様として明示する。既に保存した値の整合性と機密性は更新だけでは回復しない。最新の修正版を評価し、影響対象の列・処理経路・保護された監査手順を確認する。
試験: 修正版の非機密fixtureで宣言長一致/不足の契約を確認し、実際の保存長と内容を独立期待値で比較する。実運用データの取り出しや旧版の漏えい再現は行わない。必要なら承認されたDB管理者と影響調査を実施する。
根拠: [42.7.14 official release](https://jdbc.postgresql.org/changelogs/2026-10-07-42.7.14-release/)、[security advisories](https://jdbc.postgresql.org/security/)、[PgBufferedOutputStream REL42.7.14](https://github.com/pgjdbc/pgjdbc/blob/REL42.7.14/pgjdbc/src/main/java/org/postgresql/util/internal/PgBufferedOutputStream.java)。公式修正情報・修正版のbuffer実装を確認。DB/stream実行は未実施。
