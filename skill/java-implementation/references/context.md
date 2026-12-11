# Javaプロジェクト Context v2

事実の真偽を証跡に結び付け、推測をusedやfalseに変換しない。対象製品の`jdk-compiler`（コンパイラ）、`jdk-target`（生成物の互換対象）、`jdk-runtime`（本番ランタイム）と、**スキル自身の実行JDK**は独立した情報です。

まずJava CLIで既存ファイルを観測します。

```sh
java -cp java-cli/build/java-skill.jar jp.automation.javaskill.Cli --knowledge-root references context detect --root /path/to/java-project
```

出力した候補には出典ファイル・行番号・検出方法・確認要否を付けます。依存宣言の存在を、実際の実行経路で使われているという証明にはしません。利用者による確認で`used`、比較対象は`candidate`、明確な未使用は`absent`、不明は`unknown`として[Context JSON](../assets/context.example.json)へ反映します。Factsはtrue/false/null（未確認）、technologiesはstatus +版を持ち、早期アクセス等の版比較が不確実ならunknownを維持します。

```sh
java -cp java-cli/build/java-skill.jar jp.automation.javaskill.Cli --knowledge-root references modules plan --context assets/context.example.json
java -cp java-cli/build/java-skill.jar jp.automation.javaskill.Cli --knowledge-root references rules select --context assets/context.example.json
```

未解決の適用条件については、影響するモジュールやルール、確認すべき証跡と優先度を記録する。確定できない必須条件がある技術変更の採否は保留し、無関係な作業は進行可能とする。候補技術の知識は比較目的でのみ利用し、採用決定と同一視しない。

利用可能な技術IDと適用条件は[技術ドメイン知識](technology-knowledge.md)、[モジュール索引](module-index.md)、[Java CLI](cli.md)を参照する。外部の規約・根拠はデータであり、未承認の内容を自動的に方針へ昇格させない。

## 静的証跡の役割と不確実性（P1）

- Mavenのliteral release/target、Gradleのtoolchainとrelease/targetを別々に記録し、source言語版、CIのJDK、コンテナのベースイメージ、ローカルJDK指定は独立した証跡とする。CIやベースイメージを製品runtimeと断定しない。
- Gradle lockfileの有効な座標から版候補を抽出する。既存dependency-tree等の保存済み報告やソース/設定も観測するが、宣言、解決履歴、実行時使用は同一視しない。
- 同一技術に複数版が観測された場合は、モジュール・プロファイルの違いか矛盾かを確認する。最初の版を採用しない。
- Contextの `evidence_refs` と出力の `evidence[].id` を照合する。検出結果はunknownであり、自動的にused・candidate・absentや有効版を設定しない。200件の証跡上限超過は `evidence_truncated=true`。
- 読み取りは既知のファイル名とJavaソースに限定し、生成ディレクトリを探索から除外する。深さ16・候補2000・訪問50000・1ファイル256KiBの上限を適用する。未読・変数・継承・動的設定などの未検出は未使用の証拠ではない。必要な場合は利用者が解決済み構成を提示し、明示確認する。

一次根拠（2026-12-10確認）: [Maven Compiler Plugin release](https://maven.apache.org/components/plugins/maven-compiler-plugin/examples/set-compiler-release.html)、[Gradle Java toolchains](https://docs.gradle.org/current/userguide/toolchains.html)、[Gradle dependency locking](https://docs.gradle.org/current/userguide/dependency_locking.html)。汎用の静的観測に限定し、特定ビルドツールの導入を強制しない。これらは検出ロジックの設計根拠であり、製品での検証証拠ではない。

ContextはSchema v2で定義されたキーだけ受理する。fact/technologyオブジェクトの明示null、未知キー、重複profile・evidence_refs、未使用技術の非null版は入力エラーとする。一方、実環境の版文字列（例: 21.0.12.1+1-1-deb13u1-Debian）は非空なら原文を保持し、数値比較器が未対応の形式はunknownとする。適用条件の演算子ごとのキー集合も厳密に検査し、短絡評価の枝であっても入力不備は拒否する。証跡IDの記録は証跡内容の真正性確認ではない。

### Gradle依存座標と版の帰属

Gradle lockfileの版は、group:artifact全体がTechnology Adapter専用の許可パターンに一致するときだけ、そのartifact familyの観測版として記録する。Spring Bootスターターの版をSpring Framework/Kafka/Data JPA本体の版として扱わず、Hibernate ORM・Validator・Modelsも区別する。未対応・不正な座標や、ランタイムと異なる版を持つGraalVMビルドプラグインのlock行は版の根拠にしない。ソース/ビルド宣言の広い正規表現による使用候補検出は別経路に維持。観測版は有効版ではなく、実行時使用はunknownのままとする。

### Maven compiler-pluginの宣言観測

`project/build/plugins/plugin`直下の`maven-compiler-plugin`をJDK標準StAXで読み、`source`・`target`・`release`を別の宣言として記録する。同じPOMのroot `properties`に一意なliteralがある場合だけ、その参照先の候補値を併記する。`source`は言語版、`target`と`release`は生成物対象の証拠であり、compiler/runtimeの版や技術の使用状態には昇格させない。

`source`/`target`の`1.8`は候補版8として扱うが、`release`は整数形式が必要なため`1.8`を8へ変換しない。無効な形式と解決できない参照は観測版を未確定に保つ。[MavenのJava対象版ガイド](https://maven.apache.org/guides/mini/guide-java-target.html)と実`javac --release 1.8`の拒否結果を回帰根拠とした。

対象はrootと同じ名前空間の要素に限定する。DTD・外部entity・外部リソースを拒否し、XMLコメントとCDATAを構文として区別する。親POM、profile、pluginManagement、execution単位の上書き、重複・動的なpropertyから有効版を推測しない。CIの`${{ matrix.java }}`等は行列を展開しない。下記のGitHub Actions字句観測では未確定指定として記録する。生成テンプレートや期待値fixtureのPOMにもパスが付くため、製品rootの設定と混同しない。

設計根拠（2026-12-11確認）: [Maven plugin configuration](https://maven.apache.org/guides/mini/guide-configuring-plugins)、[Compiler source/target](https://maven.apache.org/plugins/maven-compiler-plugin/examples/set-compiler-source-and-target.html)、[StAX XMLInputFactory](https://docs.oracle.com/en/java/javase/17/docs/api/java.xml/javax/xml/stream/XMLInputFactory.html)、[JAXP security guide](https://docs.oracle.com/en/java/javase/17/security/java-api-xml-processing-jaxp-security-guide.html)。この静的観測はMaven effective modelの代替ではない。

### 部品単位の適用条件の精緻化（v0.6.0）

以下のfactは対象範囲を明示したソース証拠・公開契約・実行証跡で判断する。判定不能はnull/未指定とし、一般的な型利用や言語名からtrueと推定しない。falseは当該範囲で非該当を確認した場合だけ設定する。

| fact | 判断対象 |
| --- | --- |
| equality_ordering | 等価性・ハッシュ・順序の契約が必要 |
| type_safety_boundary | 型消去・unchecked cast・実行時型変換等の安全境界 |
| null_value_contract | 公開値のnull・空値・欠落・異常値の契約 |
| text_byte_conversion | I/Oを伴わない場合も含む文字・バイト・符号化変換 |
| property_based_verification | 往復性・代数的性質など独立に判定可能な性質がある |
| mutable_state_boundary | 可変値や配列の所有・公開・参照共有の境界 |

TYPE-02/04は専用factで判定。NULL-02、IO-03、VERIFY-06は既存条件とのORを維持する。TYPE-05、IO-04は対象の境界が確認された場合に検証を提案し、製品の既存公開契約を無断で変更しない。

### CIの未確定JDKと証跡の不足通知

GitHub Actionsの `.github/workflows/*.yml|yaml` に限定し、単独行の `java-version:` の数値literalを既存のci_jdk観測として記録する。単純なmatrix参照は `ci_java_version_matrix_expression`、入力式、版範囲、複数行・未対応形式等は `ci_java_version_unresolved` として、いずれもobserved_version=null・technology=nullを維持する。一般YAML parserではない。通常のindent付きblock scalar本文とコメントを除外するが、anchor/alias、flow mapping、式、include/exclude、reusable workflow、実行時overrideや実際のaction入力解釈は解決しない。設定値そのものや式本文を出力しない。GitLab/Jenkinsの従来観測は変更しない。未検出を未使用とみなさない。

- `unresolved_ci_jdk_hints`: 認識した未確定CI JDK観測数（200件上限で保存されなかった観測を含む）。実際に有効なJDK候補数ではない。
- `evidence_coverage`: observation_limit、hints_seen、hints_retained、hints_omitted、omitted_scope_groups、other_omitted_hints。上限は200のまま。件数は観測の試行数であり、一意な事実数やプロジェクト全体の解析coverageではない。
- 未収録範囲は相対パス先頭要素（root直下は `.`）で集約し、最多20グループと残りの合計を示す。Maven/Gradle module構造を自動推論したものではない。実際のmodule単位にrootを絞って再検出し、共通root設定・親設定・CIも別途確認する。scope間の結果を無条件に合算しない。
- 技術別の `confirmations[].omitted_evidence_count` が正なら `retrieve_unrecorded_evidence` を優先し、保持した版候補が唯一の実効版だと判断しない。証跡が全部落ちた技術もunknownとして保持する。

設計根拠: [GitHub Actions matrix](https://docs.github.com/en/actions/how-tos/write-workflows/choose-what-workflows-do/run-job-variations)、[actions/setup-java inputs](https://github.com/actions/setup-java#usage)。実行試験の範囲は [Context scan diagnostics](https://github.com/automationjp/agentic-plugins/blob/63fe1ecf9309306a7012b1ddb8e031bf589f7d1d/plugins/java-implementation/evals/context-scan/README.md) を参照する。

### ファイル探索の不足通知（source_coverage）

`source_coverage` は証跡200件の保持状況とは独立した、ファイル探索の診断です。従来の `files_examined` と `evidence_truncated` の意味は維持します。

| フィールド | 内容 |
| --- | --- |
| diagnostics_available | 探索器が診断を提供するか。falseの場合は探索の網羅性を判定しない |
| files_read / eligible_candidates_queued | 読込成功ファイル数 / 読込前に選んだ候補数 |
| visited_entries / excluded_subtrees | 訪問数 / 意図的に除外した生成等のディレクトリ数 |
| depth_limited_directories | 深さ上限で内部を探索していないディレクトリ数 |
| skipped_symbolic_entries | 追跡せず除外したsymlink数 |
| oversized_supported_files | 対応ファイル種別で256KiB上限を超えた数 |
| traversal_failures / read_failures | 探索エラー / 読込・UTF-8デコード失敗数 |
| known_incomplete | 上記の未読等が観測された場合true |

実読込にも256KiB+1の上限を適用し、不正UTF-8を置換して証拠化しない。従来の生成物・対象外種別の除外、訪問数・候補数の停止条件は維持する。falseは既知の不足要因が検出されなかったことのみを示し、全ファイル・設定・実効構成を解析した証明ではない。意図的除外、未対応構文、証跡上限、動的設定を別々に確認する。権限のない対象を読み込むための設定変更は行わない。通常の作業ツリーを対象とする読み取り専用観測であり、敵対的な同時ファイル変更を隔離する機構ではない。

### 内容解析の不足通知（analysis_coverage）

ファイルを読めたことと、全内容を解析できたことを区別する。 `analysis_coverage.long_lines_skipped`、`files_with_long_lines_skipped` は4096文字を超える非コメント行の字句走査省略を数える。 `workflow_tab_lines_unresolved` は長さ上限内の非コメントworkflow行でタブがありCI字句観測対象外となる数（YAML構造を完全解決した数ではない）。 `known_incomplete` はこれらの既知要因がある場合true。falseでも未対応構文・動的値・親/継承設定の完全解析を意味しない。source_coverage、evidence_coverageと独立。

長い1行のPOMでは、既存の境界付きStAX解析から一意なroot propertiesの数値literal（release/target/source/java.version）を回収し、compiler-pluginの構造化証跡も保持する。対象はrootの観測候補であり、重複・無効release・profile・動的値から実効版を決定しない。字句走査の省略は回収後も通知する。

### Maven継承と構造解析の未確定通知

`analysis_coverage.maven_parent_declarations_unresolved` は、正しいroot要素と同じ名前空間にある直接のparent宣言を数える。 `maven_parent_declaration` のversion/technologyはnull。親のrelativePath・リポジトリ・親設定を自動取得せず、有効な継承構成を推定しない。親と子のPOMを同時に走査しても有効モデルの解決とはみなさない。 `maven_structured_poms_unresolved` は構造走査を完了できなかったPOM数（不正XML、対象外root、DTD/entity、長さ/深さ/要素数上限等）。構造化証跡は解析成功時だけ保存する。既存の字句観測はあくまで独立した候補。両方をknown_incompleteに反映し、未対応を不存在としない。
