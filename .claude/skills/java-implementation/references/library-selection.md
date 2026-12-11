# ライブラリと実装方式の採用判断

既存方式の維持は評価の出発点。変更しないことも、新規ライブラリを採用することも候補である。標準APIや外部ライブラリへの依存の有無だけで評価しない。

| 段階 | 確認 |
| --- | --- |
| 現状 | 既存の同等機能、内部ライブラリ、公開挙動、依存BOM、JDK、ビルド入口 |
| 候補 | 現状維持、最小改善、実績のある外部ライブラリ、自作。必要時は別フレームワーク |
| 必須条件 | 要求・安全性・利用許諾・既存契約・運用制約。未確認を適合としない |
| 比較 | 開発工数、性能、資源、ビルド・検証、保守、移行、運用、撤退費用 |
| 根拠 | 対象版の公式資料、LICENSE、変更履歴、独立した運用事例、試験・測定 |
| 採否 | 必須条件を満たす候補で比較。重みは要求に従う。未確認をゼロ点や満点に置換しない |

調査の例（推奨版・採用承認ではない）：
- HTTP: JDK HttpClient、OkHttp、Apache HttpClient。JSON: Jackson、Gson、JSON-B。
- 永続化: JDBC、Hibernate、jOOQ、MyBatis。移行: Flyway、Liquibase。
- キャッシュ: Caffeine、Ehcache。障害耐性: Resilience4j、既存フレームワーク機能。
- CLI: picocli。バッチ: Spring Batch、Jakarta Batch。型変換: MapStruct。
- 設計検証: ArchUnit、Spring Modulith。互換性: Revapi、japicmp。
- 検証: JUnit、AssertJ、jqwik、Testcontainers、JMH。既存テスト構成も比較する。

候補のバージョン、ライセンス、本番事例、移行費用は個別タスクで検証する。外部コードを取り込む場合はライセンス・著作権表示を確認し、対象の配布方針に従う。人気やScorecardの指標だけでは採用しない。

意思決定記録の最小項目: 要求、既存方式、比較候補、必須条件の結果、評価指標・根拠、採否と理由、導入手順、試験、切戻し、残存リスク。

## 構造化した候補比較

[評価入力例](../assets/library-assessment.example.json) は合成例であり実製品の評価ではない。CLI: `java -cp java-cli/build/java-skill.jar jp.automation.javaskill.Cli --knowledge-root references library compare --assessment PATH`。

- 必須条件は requirements、license、security、compatibility、operability、maturity。判定は pass/fail/unknown とし、確定判定には根拠を添える。外部候補の対象版が未確定なら採用適格としない。未確認は unknown。
- 評価軸と重み（合計100）はプロジェクトの要求から定義する。各0～5の意味を定め、同じ軸で比較する。測定、文書、推定、未確認を区別し、得点がある場合は理由と根拠が必要。
- 必須条件failはblocked、unknownはpending。スコアの高さで相殺しない。全gateのpassと全軸の既知評価でのみ加重得点を表示。欠測は0や平均で補わず上下限を示す。推定を明示する。
- CLIは提出された評価を集計するだけで、根拠の真正性や採用適合を自動検査しない。順位・採用の自動決定はしない。比較後に感度、運用、移行・撤退、未確認事項、承認の要否を検討する。

追加調査資料（2026-12-10確認）：[Caffeine](https://github.com/ben-manes/caffeine)、[Resilience4j](https://github.com/resilience4j/resilience4j)、[picocli](https://github.com/remkop/picocli)、[MapStruct](https://mapstruct.org/documentation/stable/reference/html/)、[jOOQ](https://www.jooq.org/doc/latest/manual/)、[Spring Batch](https://docs.spring.io/spring-batch/reference/)、[Quarkus実装例](https://github.com/quarkusio/quarkus-quickstarts)、[OpenRewrite](https://github.com/openrewrite/rewrite)。実装例と本番実績を混同しない。jOOQのように版・エディションで機能・利用条件が異なる場合は実際の候補を特定して確認する。
