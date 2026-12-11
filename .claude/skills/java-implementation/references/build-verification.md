# ビルド、性能、品質保証

最新の実行済み範囲は[2026-12-11受入監査](https://github.com/automationjp/agentic-plugins/blob/63fe1ecf9309306a7012b1ddb8e031bf589f7d1d/docs/research/20261211-java-skill-acceptance.md)と[製品全体の評価](https://github.com/automationjp/agentic-plugins/blob/63fe1ecf9309306a7012b1ddb8e031bf589f7d1d/plugins/java-implementation/evals/full-products/20261211/README.md)を参照する。以下の過去日付の記録は、その時点の検証範囲として保持している。

既存の通常入口を調べる。Maven/Gradle wrapper、JDK、実効設定、テスト選択、生成コード、配布物と実行OSを確認する。対象に応じてコンパイル、静的検査、構造検査、単体・契約、実ミドルウェア、性能・復旧、配布・移行のゲートを選ぶ。

Gradleでは依存キャッシュ、Build Cache、Configuration Cacheを分ける。依存固定と成果物検証は別。Mavenでは依存管理、plugin、wrapper、再現性を確認する。通常ビルドで固定・検証情報の更新や既存必須ゲートの緩和を自動実施しない。

ソースの削除・改名を伴う変更では、古いclassが配布物へ残らないことを確認する。清掃対象はビルドが所有する出力に限定し、無関係な資料や共有キャッシュは消さない。コンパイル失敗後の古いJARを新しい成功成果物として再利用しない。

配布受入は実際に渡すJAR/イメージを対象に行い、そのハッシュ・生成元ソース・コンパイラ・実行JDKを対応づける。現在ソースを試験して別の事前生成JARを梱包する方式は避ける。本スキルの実証は[配布受入](../java-cli/packaging/DISTRIBUTION.md)と[全CLI評価](https://github.com/automationjp/agentic-plugins/blob/63fe1ecf9309306a7012b1ddb8e031bf589f7d1d/plugins/java-implementation/evals/holdout-v0.6.0/RESULTS.md)を参照。

冷間、無変更、代表コード変更、生成仕様変更、試験変更、別sessionへの引継ぎを必要に応じ比較する。JMH等のマイクロベンチと製品入口での性能は別。改善前後の同値性、複数回、ばらつき、悪化指標も記録する。RAM/swap/一時領域の制約は実効値を確認し子プロセスを含むピークを観測する。

反射・フィルタ・動的列挙で処理を選ぶ性能試験では、選択した名前と件数、実処理の呼出数、結果の消費を確認してから時間を解釈する。処理対象が0件なら、外側の反復数やテスト成功を製品のスループットに換算しない。対象版の実メソッド名と選択条件を照合し、非空を要求するオラクルを独立させる。[OpenJDK JMHのループ例](https://github.com/openjdk/jmh/blob/master/jmh-samples/src/main/java/org/openjdk/jmh/samples/JMHSample_11_Loops.java)と[結果消費例](https://github.com/openjdk/jmh/blob/master/jmh-samples/src/main/java/org/openjdk/jmh/samples/JMHSample_09_Blackholes.java)も参照する。JMHを導入したという事実だけで妥当な計測とはしない。

測定前に入力・期待値・対象版・計測区間を固定し、反復call数と独立ケース数を分ける。同じJVM内の複数窓は独立forkとして数えず、プロセスの起動とOS cacheの冷間条件も分ける。失敗・timeout・出力検証例外も測定記録へ残し、成功した試行だけを選び直さない。ZIP等のarchiveはコンテナーのhashと内容のmanifestを別に照合する。[今回の2製品baselineと限界](https://github.com/automationjp/agentic-plugins/blob/63fe1ecf9309306a7012b1ddb8e031bf589f7d1d/plugins/java-implementation/evals/full-products/20261211/runtime/README.md)では、有限workloadを実行して全返却値/生成物を期待値と照合し、この境界を記録した。

オフラインには必要なJDK、wrapper配布物、依存、生成器、入力、native資材を準備する。空の作業出力から実通信制限を伴う検証を行う。キャッシュが存在するだけで合格とはしない。共有キャッシュは無断削除しない。

検証記録: 対象コミット、実行環境・JDK、コマンド、終了コード、対象件数、失敗・skip、観測値、未検証範囲。テスト定義数やCLI選択結果を成功件数に数えない。

### Java21以降でのテスト用instrumentation

既存試験がMockitoのinline mock makerを利用し、agentのself-attach失敗で初期化できない場合は、製品のassertion失敗と環境の起動失敗を区別する。採用済みのMockito版が提供する公式手順を確認し、対応する同じ`mockito-core` JARを試験JVMの起動時`-javaagent`に指定して再実行する。既存のJaCoCo等のagent/`argLine`を上書きせず、試験ID・件数・skip条件が同じことを照合する。環境変数で一時注入した場合もその値と対象プロセスを証跡に記録し、通常の製品設定変更と区別する。

これはMockitoを採用していない製品への導入指示ではない。今回のSpring PetClinic原本では、同一83試験の50初期化errorを上記の起動設定で解消し79成功・既存4skipを確認した。[Mockito 5.24.0の公式instrumentation手順](https://github.com/mockito/mockito/blob/5a2f0f81cdafc9b34ddb4520db7f8866c787dac0/mockito-core/src/main/java/org/mockito/Mockito.java)と[製品別記録](https://github.com/automationjp/agentic-plugins/blob/63fe1ecf9309306a7012b1ddb8e031bf589f7d1d/plugins/java-implementation/evals/full-products/20261211/README.md)を参照する。全Java21環境で同じ失敗が起きるとは推定しない。

## v0.3.0 検証の信頼性と再現性

- 独立テストオラクル: 実装コードだけから期待結果を導かず、仕様・独立した例・参照実装等の出典を確保する。期待結果を容易に決められない場合は性質検査やメタモルフィック関係を検討する。
- 検証の報告: 適用可能性、未実行、自己申告された実行結果、証跡ファイルのハッシュ一致、業務上の意味的妥当性を別々に記録する。SHA-256一致だけで品質合格とみなさない。
- 再現性: 同じ作業環境の2回一致は独立第三者によるビルド再現性の証明ではない。対象範囲に合わせて環境を変えた再ビルドを行う。
- セキュリティ: 入力の境界だけでなく、対象リソースのID差替え等によるオブジェクト単位の認可失敗を検証する。

## 全知識カタログの横断受入

通常の `java-cli/scripts/build.sh` / `build.ps1` は、fixtureのCLI契約だけでなく正本referencesを指定して `CliTest` を実行する。実ファイルの構造検証後、全モジュールを意図的に有効化する合成Context（全fact=true、全technology=used、版26、Experimental明示許可）で全ルールのselect/showと根拠参照を照合する。現行版0.6.0は51モジュール、188ルール。各Adapterについて他技術をabsentとしused/candidate/absent/unknownの4状態を個別評価し、planで本文を読み込まないこと、未使用技術をselectでロードしないこと、候補が現行ルールに漏れないことを検査する。新規モジュールの活性条件が合成Contextで成立しなくなった場合、検査を緩めず受入Contextを明示的に追加・修正する。

2026-12-10: GitHub固定revision eae727d8320959c6a16bbe968351b4e71d633435から抽出した選択用データ（51モジュールの活性条件、186ルールのID/述語/規範レベル/出典ID、fact/technology catalog）を再構成し、OpenJDK 21.0.12.1でKnowledgeCoverageTest.verifyを実行した。51/186の選択・詳細取得、直接参照82出典ID、28×4=112 Adapter状態が成功。抽出データは原本全JSONのbyte一致を主張せず、出典本文・出典台帳全83件の完全性、実製品適合、CLI subprocess統合、実checkout、17/25 JDKとPowerShell組立は今回未実施。完全checkout時は追加された実ファイル受入を必須とする。WindowsのCLI subprocessはjava.exeも検出し、存在しなければ試験を失敗させる。

2026-12-10 追補: GitHub固定revision 7b7d7bfabbdf8dde23c482421ddc40af08c8f4bd のARCH-01実ルール本文と登録済みSHA-256を、他の索引/出典をfixture化した実OntologyValidatorに投入。内容指紋一致、正常検査、本文改変・activation改変・版不一致・旧履歴参照拒否等8項目成功。本文を同一検査中に二重読込しないことも確認。KnowledgeIndexValidatorTest 16項目と併せ、実OpenJDK 21、Java 17ターゲットで実行。実カタログ全51モジュールの原本JSONを使ったCLI統合は未実施。

## 旧Node版の期待値を実カタログで回帰する

v0.5.0固定revision `ed6c7999f61ab0c281b0e45377ab811d6955f8a7` の `java-implementation.test.mjs` にある22テスト群を、Javaの `LegacyCatalogContractTest` に23ケース（v1 context/manifest拒否を独立）として移植。実カタログが渡される通常ビルドおよび同梱JDK組立時のCliTestから全ケースを呼ぶ。直接実行は `java -cp <classes-and-test-classes> jp.automation.javaskill.LegacyCatalogContractTest <references> <assets>`。現行版の実数（v0.5.0/v0.6.0の版別期待値）、旧版拒否、破損した根拠ID/評価/技術索引、JDK版・Adapter・Policy選択、CLI subprocessのJSONと終了コードを検証する。カタログを拡張するときは版を変更し、退役ルールがあれば期待値と履歴を明示して改訂する。

今回の実行は開始時HEADの全Javaソースと修正済みソースを用いたfixture試験、および実51モジュール・186ルールから抽出した選択用データで18ケース成功。全原本JSONによる23ケースの一括実行は未実施。選択用データには日本語本文や根拠台帳の全項目を含まないため、全体受入を代替しない。

### カタログ入力契約の回帰

`CatalogContract` は既存v2契約と旧Node版の構造・参照制約に対応する有限検査である。`validate` に統合し、descriptor/module不一致、必須/余分な項目、規範の誤昇格、根拠資料の日付/種別、技術版/状態、レビューの型/範囲/軸を拒否する。`CatalogContractTest` は有効fixtureを31種類変更し、本文fingerprint以外の意図した構造エラーで拒否されることを確認する。通常ビルド・同梱JDKでCliTestから実行。任意のJSON Schemaの全機能や意味的妥当性を保証するものではない。

## 2026-12-10 レビュー修正の実行証跡

固定HEAD 5bed986a429d348f6b82350a4951484b8e351766 の復元済みJava全ソースとreferencesの全65 JSONをGit blobで照合し、修正後の全59 Javaソースを空白を含むディレクトリで build.sh により OpenJDK 21.0.12.1 / --release 17 -Xlint:all -Werror でコンパイル・実行。16スイート計362検査、旧契約23ケース、全51モジュール・186ルール・83出典・83レビュー・31技術・13 Coreカテゴリの検査、Adapter 112ケース、JARの validate --policy が成功。証跡予算の新規14検査を含む。PowerShellの実行環境、同梱17/25 JDK、全リポジトリcheckout・ホスト実機は未受入。実行ログ SHA-256: 45d4b5b432c35a2cf438fdd3fe94c2889cd28d714c623af2eddb3f3596401047。

### CLI UTF-8 出力契約

LC_ALL=Cの実JARで比較目的の日本語が疑問符に置換される現象を再現。stdout/stderrを明示UTF-8化し、ASCII PrintStreamで正常・異常出力の4検査を追加した。空白入りパスで全16スイート366検査、旧契約23ケースを再実行して成功。LC_ALL=CのJAR subprocessで実assessmentのobjectiveとARCH-01全文を原本JSONと照合し、完全一致を確認した。PowerShell・Windows/macOSコンソールの実機は未検証。ログSHA-256: 57a7fa591d62b03b92dfee8e3714ff577e39a14952c6fb63ef86b47c449bb1b0。

### 独立製品の静的な選択精度確認（P1着手）

既存のJava/Gradle業務APIの固定revisionにおける実lockfile 448行から、7技術familyに関係する12行を選び、行番号・依存座標・構成名を保持した投影を作成。全製品ソースや設定値は取り込まず、検査前後の実JARで比較した。旧検出器は3 familyに対して計4件の他family版を誤帰属した。修正後、7 familyの観測版が独立期待値と一致し、全技術のstatusはunknown、effective version未設定。並行Mavenプロパティ検出変更を維持した統合版で全16スイート385検査（ContextDiscovery 33、うち今回追加9）、旧契約23ケース、原本の全51モジュール/186ルール/83出典の検査を再実行し成功。実製品全体の検出精度、解決済み実行環境、通常ビルド・性能・JDK25、JDK17/Maven製品は未検証。検証対象は静的な選択用部分データであり、実製品の品質評価ではない。実行ログSHA-256: 65d30067bdbae44eb2d6f41b77109ef8891e4353ffc29fad0a29270a9365dd3f。

## P1 independent rule-selection evaluation

The test-only `ProductRuleEvaluation` runs the current Java planner/selector against an explicit, revision-pinned, reviewer-labeled oracle (see the repository's `plugins/java-implementation/evals/product-probes/` examples). It validates the actual catalog first, scores only labeled rule IDs, and uses current implementation applicability, never candidate evaluation. It distinguishes unknown and deferred rules from explicit negative decisions. A positive expected rule not selected counts as a recall miss; unknown on a known-negative label is a separate abstention. Labels marked unknown are excluded from binary precision/recall and separately checked for definitive predictions. Undefined ratios are null. The harness does not infer labels from rule predicates, authenticate source revisions or reviewers, run product code, or establish product compliance. Build the normal test classes, then run `java -cp <classes-and-test-classes> jp.automation.javaskill.ProductRuleEvaluation <references> <oracle.json>`. Sixteen fixture checks run through CliTest; actual product oracles are separate evaluation inputs, not runtime knowledge.

## v0.6.0実知識カタログと実部品評価

OpenJDK 21.0.12.1、`--release 17 -Xlint:all -Werror`。実カタログ51モジュール188ルール88出典88レビュー31技術13 Coreカテゴリ、本文188 SHA、16スイート401検査、RefinedKnowledgeTest 50検査、旧契約23ケース、112 Adapter状態を確認。Python jsonschemaで10 metaschema/59 instance。評価用4 Java原本の2730検査と40ラベルの適用評価は別系統。再評価は同じ事例・精緻化したContextによるもので汎化検証ではない。実製品全体ビルド、同梱17/25 JDK、PowerShell、3ホスト実機、共通リポジトリ受入は未完了。build log SHA-256: dd8decb3daccb440c829289b088e94c6ac03ae7458b14105b43b61c327fb0a66。

履歴資料への固定GitHubリンクは任意の追加証跡であり、オフラインの実行・必須知識参照にネットワークを要求しない。旧版の検証はその対象revisionに限定する。変更後の配布JAR受入は再実行する。
