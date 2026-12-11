# Java技術ドメイン知識（v0.6.0）

技術知識をすべてのJavaプロジェクトへ適用しない。アーキテクチャの採用判断と、採用済み技術の正しい利用方法を分離する。

## 技術別索引

| 種別 | 技術ID | 選択条件 | 適用モジュール | 一次根拠 |
|---|---|---|---|---|
| jdk | `jdk-compiler` | used/candidate。absent/unknownでは読込禁止 | [modules/jdk23-annotation-processing.json](./modules/jdk23-annotation-processing.json)、[modules/jdk-preview.json](./modules/jdk-preview.json) | `jls13`、`jdk23-ap` |
| jdk | `jdk-target` | used/candidate。absent/unknownでは読込禁止 | （個別適用ルールなし） | `jls13` |
| jdk | `jdk-runtime` | used/candidate。absent/unknownでは読込禁止 | [modules/jdk-virtual-threads.json](./modules/jdk-virtual-threads.json)、[modules/jdk24-security-manager.json](./modules/jdk24-security-manager.json)、[modules/jdk26-final-fields.json](./modules/jdk26-final-fields.json)、[modules/jdk-preview.json](./modules/jdk-preview.json) | `jdk-conc`、`virtual` |
| build_tool | `gradle` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-gradle.json](./modules/adapter-gradle.json) | `gradle-lock`、`gradle-verify` |
| build_tool | `maven` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-maven.json](./modules/adapter-maven.json) | `maven-deps`、`maven-repro` |
| framework | `spring-framework` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-spring-framework.json](./modules/adapter-spring-framework.json) | `spring-tx`、`spring-proxy` |
| framework | `spring-modulith` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-spring-modulith.json](./modules/adapter-spring-modulith.json) | `modulith` |
| middleware | `kafka` | used/candidate。absent/unknownでは読込禁止 | [modules/cap-events.json](./modules/cap-events.json)、[modules/adapter-kafka.json](./modules/adapter-kafka.json) | `apache-kafka-design` |
| runtime | `graalvm-native-image` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-graalvm-native-image.json](./modules/adapter-graalvm-native-image.json) | `native` |
| framework | `spring-boot` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-spring-boot.json](./modules/adapter-spring-boot.json) | `spring-boot-config` |
| framework | `spring-security` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-spring-security.json](./modules/adapter-spring-security.json) | `spring-security-method` |
| framework | `spring-data-jpa` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-spring-data-jpa.json](./modules/adapter-spring-data-jpa.json) | `spring-data-page`、`spring-data-lock` |
| framework | `spring-kafka` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-spring-kafka.json](./modules/adapter-spring-kafka.json) | `spring-kafka-eos` |
| specification | `jakarta-persistence` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-jakarta-persistence.json](./modules/adapter-jakarta-persistence.json) | `jakarta-persistence32` |
| framework | `quarkus` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-quarkus.json](./modules/adapter-quarkus.json) | `quarkus-test`、`quarkus-native` |
| framework | `micronaut` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-micronaut.json](./modules/adapter-micronaut.json) | `micronaut-di` |
| library | `hibernate-orm` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-hibernate-orm.json](./modules/adapter-hibernate-orm.json) | `hibernate-fetch` |
| middleware | `mysql` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-mysql.json](./modules/adapter-mysql.json) | `mysql-innodb` |
| middleware | `rabbitmq` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-rabbitmq.json](./modules/adapter-rabbitmq.json) | `rabbitmq-confirm`、`rabbitmq-reliability` |
| middleware | `opa` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-opa.json](./modules/adapter-opa.json) | `opa-integration` |
| library | `caffeine` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-caffeine.json](./modules/adapter-caffeine.json) | `caffeine-eviction`、`caffeine-refresh` |
| library | `resilience4j` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-resilience4j.json](./modules/adapter-resilience4j.json) | `resilience4j-guide` |
| library | `jspecify` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-jspecify.json](./modules/adapter-jspecify.json) | `nullness` |
| testing_tool | `testcontainers` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-testcontainers.json](./modules/adapter-testcontainers.json) | `testcontainers-runtime`、`testcontainers-waits` |
| testing_tool | `archunit` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-archunit.json](./modules/adapter-archunit.json) | `archunit-guide` |
| library | `mapstruct` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-mapstruct.json](./modules/adapter-mapstruct.json) | `mapstruct` |
| testing_tool | `openrewrite` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-openrewrite.json](./modules/adapter-openrewrite.json) | `openrewrite-recipe` |
| library | `opentelemetry` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-opentelemetry.json](./modules/adapter-opentelemetry.json) | `otel-instrument` |
| library | `picocli` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-picocli.json](./modules/adapter-picocli.json) | `picocli-guide` |
| framework | `spring-batch` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-spring-batch.json](./modules/adapter-spring-batch.json) | `spring-batch-restart` |
| library | `jooq` | used/candidate。absent/unknownでは読込禁止 | [modules/adapter-jooq.json](./modules/adapter-jooq.json) | `jooq` |

## 判断条件

1. `context.technologies`はユーザー指定・ビルド定義・ソースコード・実行設定の証跡から確認する。依存グラフに存在するだけで当該技術の使用を推定しない。
2. 採用中の技術は`used`、比較検討中だけの候補は`candidate`、確認済み未使用は`absent`、未確認は`unknown`。候補技術のルールは技術評価のため参照するが採用を決定しない。
3. 版不明の場合、版依存の条件をtrueにしない。公式ドキュメントの対象バージョンと実プロジェクトの版・JDKを照合する。`living`資料は参照日と対象版を記録する。
4. バージョンや利用状況が変わったら新しい事実に基づきmodule planを再実行する。Adapterを常時読み込む設定は禁止。
5. 既存方式の維持・改善を候補に含め、未利用フレームワークを推奨構成として暗黙導入しない。

## 優先的な検証観点

- **Spring**: Proxy経由の自己呼出し、Rollback例外規則、Method Securityの有効化と対象データの認可。
- **Kafka / RabbitMQ**: メッセージ確定と業務確定の違い、重複、再配送、外部副作用の範囲。
- **Hibernate / JPA / MySQL**: ロック・SQL取得件数・ページング・ORM競合の現物確認。
- **Caffeine**: Eviction、Expiration、Refreshは別の契約。
- **Quarkus / GraalVM**: JVM上でのテストがNative成果物での動作を保証しない。
- **MapStruct / JSpecify**: 注釈の存在とコンパイル時/静的検査の実行を区別する。
- **Testcontainers / ArchUnit / OpenRewrite**: 定義した試験が実際に対象クラス・環境・成果物に対して動作した証跡が必要。

## 根拠の成熟度と限界

出典88件（公式資料78件、標準仕様8件、査読研究1件、業界資料1件）。数値は初期評価であり技術の性能優位を示さない。旧版から継承した出典53件については独立照合を追加する。公開年が不明なら`TBD`とする。詳細は[source-reviews.json](source-reviews.json)。
