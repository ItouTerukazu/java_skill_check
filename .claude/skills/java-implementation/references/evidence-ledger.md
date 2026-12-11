# 根拠台帳

正本は [evidence-sources.json](evidence-sources.json) の sources。初期採否・成熟度・再検討条件は [source-reviews.json](source-reviews.json)。2026-12-10確認の一次資料と、そこから導出した設計上の推奨を区別する。living資料の表示版・確認日は採用版の保証ではない。対象のライブラリ・規約・実行環境ごとの参照版と適用可能性は実作業時に固定する。ここに対象製品の実測結果は含めない。

- review: [Google Engineering Practices: code review](https://google.github.io/eng-practices/review/reviewer/looking-for.html) — living、設計、複雑性、テスト、既存コードとの整合
- jls13: [JLS Java SE 25 chapter 13](https://docs.oracle.com/javase/specs/jls/se25/html/jls-13.html) — SE 25、バイナリ互換性
- jls17: [JLS Java SE 25 chapter 17](https://docs.oracle.com/javase/specs/jls/se25/html/jls-17.html) — SE 25、メモリモデル、同期
- jdk-lang: [Java SE 25 java.lang](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/package-summary.html) — SE 25、型、例外、基本API
- jdk-util: [Java SE 25 java.util](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/util/package-summary.html) — SE 25、コレクションとユーティリティ
- jdk-conc: [Java SE 25 java.util.concurrent](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/util/concurrent/package-summary.html) — SE 25、並行処理のAPI契約
- decimal: [BigDecimal Java SE 25](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/math/BigDecimal.html) — SE 25、精度、丸め、等価性
- time: [java.time Java SE 25](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/time/package-summary.html) — SE 25、時刻、日付、ゾーン
- close: [AutoCloseable Java SE 25](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/AutoCloseable.html) — SE 25、資源の終了契約
- virtual: [Oracle Virtual Threads](https://docs.oracle.com/en/java/javase/25/core/virtual-threads.html) — SE 25、I/O中心の並行性、資源制限
- secure: [Oracle Secure Coding Guidelines](https://www.oracle.com/java/technologies/javase/seccodeguide.html) — living、信頼境界、資源、入力
- archunit: [ArchUnit User Guide](https://www.archunit.org/userguide/html/000_Index.html) — 1.5.1 表示版、アーキテクチャ検査
- modulith: [Spring Modulith verification](https://docs.spring.io/spring-modulith/reference/verification.html) — living、モジュールの依存・循環
- nullness: [JSpecify Nullness User Guide](https://jspecify.dev/docs/user-guide/) — living、Nullの型契約
- scorecard: [OpenSSF Scorecard](https://github.com/ossf/scorecard) — living、OSSの安全性評価の観測項目
- gradle-lock: [Gradle dependency locking](https://docs.gradle.org/current/userguide/dependency_locking.html) — 9.9.3 表示版、解決バージョンの固定
- gradle-verify: [Gradle dependency verification](https://docs.gradle.org/current/userguide/dependency_verification.html) — living、取得成果物の検証
- gradle-toolchain: [Gradle toolchains](https://docs.gradle.org/current/userguide/toolchains.html) — living、ビルドJVMと対象JDKの区別
- gradle-cache: [Gradle build cache](https://docs.gradle.org/current/userguide/build_cache.html) — living、タスク出力の再利用
- gradle-config: [Gradle configuration cache](https://docs.gradle.org/current/userguide/configuration_cache.html) — 9.9.3 表示版、構成処理の再利用と制約
- gradle-offline: [Gradle dependency caching](https://docs.gradle.org/current/userguide/dependency_caching.html) — living、オフラインと依存キャッシュ
- maven-repro: [Maven reproducible builds](https://maven.apache.org/guides/mini/guide-reproducible-builds.html) — living、再現性の検証
- maven-deps: [Maven dependency mechanism](https://maven.apache.org/guides/introduction/introduction-to-dependency-mechanism.html) — living、推移的依存と管理
- oas: [OpenAPI Specification](https://spec.openapis.org/oas/v3.1.1.html) — 3.1.1、HTTP契約の記述
- generator: [OpenAPI Generator customization](https://openapi-generator.tech/docs/customization/) — living、生成範囲、上書き管理、カスタマイズ
- asyncapi: [AsyncAPI Specification](https://www.asyncapi.com/docs/reference/specification/v3.0.0) — 3.0.0、非同期契約
- http: [RFC 9110](https://www.rfc-editor.org/rfc/rfc9110.html) — 2022、HTTP意味論
- problem: [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457.html) — 2023、Problem Details
- es: [Azure Architecture Center Event Sourcing](https://learn.microsoft.com/en-us/azure/architecture/patterns/event-sourcing) — living、イベント履歴、再生、複雑性
- cqrs: [Azure Architecture Center CQRS](https://learn.microsoft.com/en-us/azure/architecture/patterns/cqrs) — living、読書分離と適用条件
- saga: [Azure Architecture Center Saga](https://learn.microsoft.com/en-us/azure/architecture/patterns/saga) — living、分散確定と補償
- kafka: [Spring Kafka Exactly Once Semantics](https://docs.spring.io/spring-kafka/reference/kafka/exactly-once.html) — 4.2.0 表示版、保証範囲
- spring-tx: [Spring transaction annotations](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/annotations.html) — 7.1.0 表示版、Proxyとトランザクション境界
- jmh: [OpenJDK JMH](https://github.com/openjdk/jmh) — living、JVMベンチマーク
- testcontainers: [Testcontainers for Java](https://java.testcontainers.org/) — living、実ミドルウェアの統合試験
- native: [GraalVM Reachability Metadata](https://www.graalvm.org/latest/reference-manual/native-image/metadata/) — living、動的機能とAOT
- otel: [OpenTelemetry Java](https://opentelemetry.io/docs/languages/java/) — living、観測基盤
- skills: [Agent Skills specification](https://agentskills.io/specification) — living、パッケージ構造
- caffeine: [Caffeine official implementation](https://github.com/ben-manes/caffeine) — living、容量・失効等のキャッシュ候補
- resilience4j: [Resilience4j official implementation](https://github.com/resilience4j/resilience4j) — living、耐障害性の候補
- picocli: [picocli official implementation](https://github.com/remkop/picocli) — living、CLI実装の候補
- mapstruct: [MapStruct reference guide](https://mapstruct.org/documentation/stable/reference/html/) — 1.6.3 表示版、型付きマッピング生成
- jooq: [jOOQ user manual](https://www.jooq.org/doc/latest/manual/) — 3.21 表示版、SQLアクセス、エディション別制約
- quarkus: [Quarkus quickstarts](https://github.com/quarkusio/quarkus-quickstarts) — living、Spring以外のサービス実装例
- spring-batch: [Spring Batch reference](https://docs.spring.io/spring-batch/reference/) — 6.1.0 表示版、バッチ実装と再開・並列処理
- openrewrite: [OpenRewrite official implementation](https://github.com/openrewrite/rewrite) — living、既存コードの段階的移行候補

## v0.3.0 追加の一次資料・査読総説

- oracle-survey: [Barr et al., The Oracle Problem in Software Testing: A Survey](https://doi.org/10.1109/TSE.2014.2372785) — 2015, IEEE TSE 41(5) / Independent test oracles, contract and metamorphic verification。制約: Review/survey; does not demonstrate a particular product's correctness.
- jdk23-ap: [Oracle JDK 23 Release Notes: annotation processing](https://www.oracle.com/java/technologies/javase/23-relnote-issues.html) — JDK 23 / Annotation processors require explicit configuration in javac starting with 23。制約: Check actual build plugins and compiler options; behavior is JDK/version-dependent.
- jdk24-migration: [Oracle JDK 24 Migration Guide](https://docs.oracle.com/en/java/javase/24/migrate/significant-changes-jdk-24.html) — JDK 24 / Synchronized virtual-thread pinning improvement, Security Manager permanently disabled。制約: JDK 24 is not the minimum supported version; native/FFM pinning can remain.
- jdk24-security: [Oracle Security Manager Is Permanently Disabled](https://docs.oracle.com/en/java/javase/24/security/security-manager-is-permanently-disabled.html) — JDK 24 / Security Manager cannot be enabled in new Java 24+ sandbox designs。制約: Earlier JDK maintenance cases need separate evaluation.
- jdk26-final: [Oracle JDK 26 Preparing for Final Field Mutation Restrictions](https://docs.oracle.com/en/java/javase/26/migrate/preparing-final-field-mutation-restrictions.html) — JDK 26 / Deep reflective mutation of final fields warns by default, future enforcement may change。制約: Exact behavior must be retested for the target JDK and dependent libraries.
- owasp-bola: [OWASP API Security Top 10 2023 API1 BOLA](https://api-security.owasp.org/editions/2023/en/0xa1-broken-object-level-authorization/) — 2023 / Enforce object-level authorization on operations with client-provided resource IDs。制約: General security guidance; applicability depends on actual access model.
- maven-independent: [Apache Maven Configuring for Reproducible Builds](https://maven.apache.org/guides/mini/guide-reproducible-builds.html) — living / Local two-build match differs from independent third-party reproducibility。制約: Illustrates Maven; same principle applies to other build systems.

判断理由と再検討条件: [根拠評価](https://github.com/automationjp/agentic-plugins/blob/63fe1ecf9309306a7012b1ddb8e031bf589f7d1d/docs/research/archive/java-ontology/source-decisions-v0.3.0.json)。各技術は対象環境で適用性を再評価する。

## v0.5.0追加資料

追加調査資料30件の出典・対象範囲・実装上の注意は [evidence-sources.json](evidence-sources.json) と [technology-knowledge.md](technology-knowledge.md)を参照。発行年と確認日を混同しない。実装を採用する前に対象版を確認する。

## v0.6.0 P1実部品の検証から追加した一次資料

- jdk17-string-charset: [Java SE 17 String](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/lang/String.html) — 不正列・マップ不能文字の置換契約。
- jdk17-charset-decoder: [CharsetDecoder](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/nio/charset/CharsetDecoder.html) — REPORT/REPLACE/IGNORE。
- jdk17-charset-encoder: [CharsetEncoder](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/nio/charset/CharsetEncoder.html) — 不正サロゲートとマップ不能入力。
- jdk17-base64-decoder: [Base64.Decoder](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/util/Base64.Decoder.html) — Base64構文と復号後のbyte列の契約。
- rfc4648: [RFC 4648](https://www.rfc-editor.org/rfc/rfc4648.html) — Base-N符号化、padding、既知ベクトル。
- secure: Oracle Secure Coding Guidelines v11.1 (November 2026) のMUTABLE-2/3/11/12を確認対象に追加。

確認日2026-12-10。一次仕様の根拠と製品の実際の効果を区別し、厳格な異常値拒否やコピーの採否は契約・同期・費用を確認して判断する。評価は暫定で、独立した効果研究ではない。
