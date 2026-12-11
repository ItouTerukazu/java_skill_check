# Java CLI契約（Ontology 0.6.0 / Schema v2、旧Node互換不要）

## 技術境界

スキル固有の実行系は**Java 17互換**です。JSON入力・モジュール・ルール・Project Policyは[Schema v2](ontology.schema.json)。Java開発用JDKは担当者の実値を記録し、配布時はOpenJDK 17/21/25のフルJDKを別々に同梱します。製品のJDKは変更しません。

CLIビルド（スキルディレクトリから）：

```sh
cd java-cli
JDK_HOME=/path/to/observed-jdk bash scripts/build.sh
```

入口（スキルディレクトリから）：

```sh
java -cp java-cli/build/java-skill.jar jp.automation.javaskill.Cli --knowledge-root references validate
java -cp java-cli/build/java-skill.jar jp.automation.javaskill.Cli --knowledge-root references modules plan --context assets/context.example.json
java -cp java-cli/build/java-skill.jar jp.automation.javaskill.Cli --knowledge-root references rules select --context assets/context.example.json
java -cp java-cli/build/java-skill.jar jp.automation.javaskill.Cli --knowledge-root references rules show SEC-04 TX-50
java -cp java-cli/build/java-skill.jar jp.automation.javaskill.Cli --knowledge-root references library compare --assessment assets/library-assessment.example.json
java -cp java-cli/build/java-skill.jar jp.automation.javaskill.Cli --knowledge-root references evidence-verify --results /path/to/report.json --root /path/to/workspace
java -cp java-cli/build/java-skill.jar jp.automation.javaskill.Cli --knowledge-root references context detect --root /path/to/project
```

通常の出力はJSON(stdout)、入力・契約エラーはJSON(stderr)、終了コードは成功0、証跡完全性エラー1、入力不備2。実際のJava製品の品質検証は上記コマンドではなく、その製品の正規ビルド・テストと独立した期待結果の比較が必要です。

`modules plan`はマニフェストだけからロード対象・unknown・必要な確認事項を出します。`rules select`は有効なモジュールのみ遅延読込し、利用中の技術はimplementation、採用候補はcandidate_evaluationとして区別します。Project Policyは`--policy FILE`で追加し、根拠・矛盾・例外を明示します。

`context detect`は許可したローカルソースを読み込むだけで、パッケージ取得・ネットワーク通信・ビルド・コード実行は既定ではしません。ソースで見つけた依存宣言・lockfile・CI/コンテナのJDK指定は確認候補として証跡IDと版候補を記録します。自動的にused/candidate/absentにせずunknownを維持し、対象製品の有効版・実行環境は利用者が確認します。詳細は[Context v2](context.md)。

`evidence-verify`のSHA-256一致は証跡ファイル自体の完全性確認であり、`claimed_result=pass`の真偽・対象revision・業務上の正しさは保証しません。

## モジュール・根拠の所有

`references/ontology.json`が正本入口、`modules/*.json`が実ルール、`technology-catalog.json`と`evidence-sources.json`と`source-reviews.json`が索引・出典・評価。旧v0.3版データは履歴領域へ隔離し、通常ロードしません。

設計意図・責務分離: [SOLID_ARCHITECTURE.md](../java-cli/SOLID_ARCHITECTURE.md)。配布・法務受入: [DISTRIBUTION.md](../java-cli/packaging/DISTRIBUTION.md)。リポジトリ共通Node検証`node scripts/validate.mjs`はスキル固有CLIとは別です。

### 現行実装と採用候補の独立判定

`implementation_applicability` は候補を現行構成に含めず、`evaluation_applicability` はContextに明示した候補を含む比較シナリオとして三値評価します。両者のいずれかがtrueのモジュールのみロードし、ルールはモジュール活性条件と個別条件のANDをシナリオごとに評価します。候補を含むOR条件でも採用済みの条件で成立するルールは現行実装の指針を維持します。候補が複数ある場合、独立した比較候補ごとにContextを分けて再選択してください。比較シナリオは採用・互換性・同時利用可能性の証明ではありません。

`decision_gates` は未解決モジュールやmust/must_notルールの影響範囲と現行/比較別の不足条件を出します。版形式が未対応のときもunknownとして確認を要求します。関係する変更だけを保留し、無関係な作業は継続します。明示的なProject Policy衝突は従来どおり `unresolved_policy_conflicts` と `blocks_adoption` で報告します。

### ルールIDの履歴

正本マニフェストの `rule_history_file` が指す [rule-history.json](rule-history.json) は、Git実体から観測したv0.3.0の131 ID、v0.4.0の維持、v0.5.0の55 ID追加を記録する。新しいOntology版でIDを追加・廃止するときは、版・理由・確認したソースrevisionと廃止IDごとの理由・任意の置換先を追記する。過去IDの再利用は禁止し、廃止ルールは現行モジュールから除く。置換先はその移行時点の現行IDであること。 `validate` は履歴の再生結果と現行索引を照合し、モジュール本文と索引の一致も別に検査する。通常のplan/selectは歴史的ルール本文を読み込まない。履歴のGit SHAは記録であり、オフラインCLIで出典の実在性・署名・本文変更の意味まで検証したわけではない。既存131ルール本文の個別差分分類は別途受入項目とする。

### Project Policyの衝突・例外記録

`conflicts_with` で明示した汎用ルールと組織ルールの適用条件を、現行/候補シナリオごとにAND評価する。未ロードの技術がunknownなら衝突もunknownとして確認を求め、未採用技術を衝突検査のためにロードしない。候補だけの衝突は `blocks_current_implementation=false` と `blocks_candidate_evaluation=true` に分離する。 `blocks_adoption` は両者の集約であり、無関係な作業を一律停止する意味ではない。

例外の判断範囲はContextの任意 `decision_scope` に明記する（例: リポジトリ@固定revision:変更対象）。Policy v2の任意 `exception_approvals` にid、policy_id、policy_version、ontology_version、policy_rule、baseline_rule、scenario（implementation/evaluation）、decision_scope、status（pending/approved/rejected/revoked）、reason、recorded_by、recorded_on、authorization_ref、evidence_refsを記録する。完全一致した記録だけを参照する。別版・別スコープ・別シナリオの記録を流用しない。出力の `approval_recorded_unverified` は承認記録が提示されたことだけを示し、承認そのものではない。権限、署名、失効、例外の妥当性は独立したレビューで確認する。CLIは記録だけでルールを削除したり、判断ゲートを解除したりしない。明示されていない意味的衝突は人のレビュー対象。

`rules show` は明示されたIDの順序を保ち、汎用知識の `sources` と組織規約の `policy_sources` を分離して返す。同一リクエスト内ではモジュール本文を一度だけ読み込み、Policyのみの参照は汎用モジュール・台帳を読み込まない。参照先の欠落・重複を黙って無視しない。

### 本文の改版・変更検知

`rule_content_file` が指す [rule-content-history.json](rule-content-history.json) は v0.5.0、固定 Git revision 7b7d7bfabbdf8dde23c482421ddc40af08c8f4bd の186ルールから生成した本文基線。全ルール本文（catalog共通のversionを除く）、出典参照ID、所属モジュールID・layer・activationをSHA-256で固定する。JSONオブジェクトのキー順・空白だけの違いと共通版更新は内容差分としない。配列順は保持する。規則: キーはUTF-16コード単位順、文字列は s + UTF-16長 + ":" + 値、配列は a + 要素数 + ":" + 連続値、objectは o + キー数 + ":" + キー/値、true/false/nullは t/f/n。フレーム全体をUTF-8化してhashする。数値型は現行rule schemaに不要で、将来の追加時は方式を明示改版する。

今後の版変更では `transitions` に版・根拠Git revision・全体理由と、ID単位の before_sha256/after_sha256/理由を追記する（追加はbefore=null、廃止はafter=null）。過去基線を書き換えず、ID履歴とも同期する。 `validate` は実モジュール読込時の指紋と履歴再生結果を照合する。署名・履歴改ざん耐性・理由の妥当性・出典本文はこの検査の保証範囲外。旧0.3/0.4本文の詳細差分は遡及分類しない。今回のJava試験はfixture24項目、Unicodeの独立digest照合、基線ID集合のGit読戻し。全原本JSONでのJava統合実行は未実施。

### 比較・証跡入力契約の回帰

`library compare` は既存の library-assessment schema v1（ontology v2とは別）に従い、候補種別、対象版、必須項目、余分な項目、根拠の型・重複・件数、評価軸と得点の対応を検査する。unknownの必須条件はpending、failはblockedのまま。未確認の得点は上下限を維持し、採用を自動決定しない。

`evidence-verify` は既存のreport schema v2の必須・余分な項目、revision・rule ID・path・digestの形式を検査する。構造不正は終了2、欠落/不一致/危険なパス（空セグメント・dot・dot-dotを含むもの）は終了1。SHA-256一致は終了0であっても意味的検証はnot_run。旧Node版の比較・証跡回帰期待値はJavaのComparisonEvidenceContractTestに移植し、開発・同梱JDKの受入入口で実行する。

JSONファイルはファイル属性確認だけでなくストリーム読取り自体を指定byte数+1に制限する。UTF-8を厳密に検査し、許容サイズを超えたデータ、最終要素がsymlinkのファイル、非regular fileを拒否する。親ディレクトリの並行差替えに対する完全な隔離を保証するものではない。比較・証跡CLIの終了コードとstdout/stderrは同一JDKの実subprocessで検査する。

Policy v2の必須/余分な項目、規範レベル、出典種別、条項、検証方法を厳格に検査します。`rules select` の `policy_source` は条項とlocator、`rules show` のPolicy詳細は `normative_scope=project_policy` と `source_locator` を返します。Contextのprofilesは該当するdomainの表示順を優先するだけで、技術の採否・適用条件・ロード対象を変えません。

### 証跡読込の上限

`evidence-verify` は1ファイル16 MiBに加え、1レポート全体で256 MiBの実読込予算を持つ。重複添付・ハッシュ不一致の読込も加算し、残予算を超えるファイルは `budget_exceeded` として終了1にする。予算を使い切ってEOFを確認できない場合も未検証として扱う。ファイル成長検知のための追加1バイトも全体予算に計上する。 `evidence_read_budget_bytes`、`evidence_bytes_read`、`evidence_files_budget_exceeded` を返す。予算は検証ごとに独立し、署名・意味・revisionの検証を代替しない。

CLIの機械可読JSONはstdout・stderrとも常にUTF-8（LF終端）とする。OS・コンソールのデフォルト文字コードに依存せず、日本語・補助文字を保持する。受信側はUTF-8で復号する。

### v0.6.0の適用判定

6 factを追加し、5既存ルールの本文・条件を改版、TYPE-05/IO-04を追加した。過去186 IDは維持し、本文ハッシュ履歴には変更5・追加2を記録。旧版の詳細はGit履歴を参照。実製品の選択結果を実行・検証済みとみなさない。
