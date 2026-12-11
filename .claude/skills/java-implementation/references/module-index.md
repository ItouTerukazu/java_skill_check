# Java Implementation — v0.6.0 モジュール索引

**破壊的移行：v2のみ。** `ontology.json`はマニフェスト。実ルールは`modules/`に分離し、`modules plan`で必要性を評価してから適合する知識だけロードする。

- Java compiler / target / runtime JDKは独立。対象版が不明なら版依存の採用判断を保留。
- 技術の`candidate`は比較検討対象であって採用済みを意味しない。`absent`と`unknown`はAdapterをロードしない。
- Experimentalは明示的opt-in。コンパイル成功と実際の製品動作の検証を混同しない。
- 技術辞書は[technology-catalog.json](technology-catalog.json)、根拠台帳は[evidence-sources.json](evidence-sources.json)、ソース評価は[source-reviews.json](source-reviews.json)。

| レイヤー | モジュール | ルール数 | 読込条件 |
|---|---|---:|---|
| core | [cko-dm-java-software-design](modules/software-design.json) | 13 | `{"op":"const","value":true}` |
| core | [cko-dm-java-software-correctness](modules/software-correctness.json) | 9 | `{"op":"const","value":true}` |
| core | [cko-dm-java-software-governance](modules/software-governance.json) | 21 | `{"op":"const","value":true}` |
| core | [cko-dm-java-software-verification](modules/software-verification.json) | 14 | `{"op":"const","value":true}` |
| java | [cko-dm-java-java-language](modules/java-language.json) | 15 | `{"op":"const","value":true}` |
| java | [cko-dm-java-java-runtime](modules/java-runtime.json) | 12 | `{"op":"const","value":true}` |
| java | [cko-dm-java-java-serialization](modules/java-serialization.json) | 1 | `{"op":"fact","name":"java_serialization"}` |
| capability | [cko-dm-java-cap-generation](modules/cap-generation.json) | 4 | `{"op":"fact","name":"generated"}` |
| capability | [cko-dm-java-cap-async](modules/cap-async.json) | 3 | `{"op":"or","args":[{"op":"fact","name":"async"},{"op":"fact","name":"durable_work"}]}` |
| capability | [cko-dm-java-cap-cache](modules/cap-cache.json) | 3 | `{"op":"fact","name":"cache"}` |
| capability | [cko-dm-java-cap-persistence](modules/cap-persistence.json) | 3 | `{"op":"fact","name":"persistence"}` |
| capability | [cko-dm-java-cap-transactions](modules/cap-transactions.json) | 2 | `{"op":"fact","name":"transactions"}` |
| capability | [cko-dm-java-cap-events](modules/cap-events.json) | 4 | `{"op":"or","args":[{"op":"fact","name":"messaging"},{"op":"fact","name":"event_sourcing"},{"op":"technology","id":"kafka"}]}` |
| capability | [cko-dm-java-cap-distributed](modules/cap-distributed.json) | 3 | `{"op":"fact","name":"distributed"}` |
| capability | [cko-dm-java-cap-interface](modules/cap-interface.json) | 5 | `{"op":"or","args":[{"op":"fact","name":"http_api"},{"op":"fact","name":"webhook"}]}` |
| capability | [cko-dm-java-cap-observability](modules/cap-observability.json) | 3 | `{"op":"or","args":[{"op":"fact","name":"service"},{"op":"fact","name":"distributed"}]}` |
| capability | [cko-dm-java-cap-native](modules/cap-native.json) | 1 | `{"op":"fact","name":"native"}` |
| adapter | [cko-dm-java-adapter-graalvm-native-image](modules/adapter-graalvm-native-image.json) | 2 | `{"op":"technology","id":"graalvm-native-image"}` |
| adapter | [cko-dm-java-adapter-spring-framework](modules/adapter-spring-framework.json) | 3 | `{"op":"technology","id":"spring-framework"}` |
| adapter | [cko-dm-java-adapter-spring-modulith](modules/adapter-spring-modulith.json) | 2 | `{"op":"technology","id":"spring-modulith"}` |
| adapter | [cko-dm-java-adapter-kafka](modules/adapter-kafka.json) | 3 | `{"op":"technology","id":"kafka"}` |
| adapter | [cko-dm-java-adapter-gradle](modules/adapter-gradle.json) | 6 | `{"op":"technology","id":"gradle"}` |
| adapter | [cko-dm-java-adapter-maven](modules/adapter-maven.json) | 3 | `{"op":"technology","id":"maven"}` |
| jdk | [cko-dm-java-jdk-virtual-threads](modules/jdk-virtual-threads.json) | 3 | `{"op":"and","args":[{"op":"fact","name":"virtual_threads"},{"op":"technology","id":"jdk-runtime"},{"op":"version_at_least","id":"jdk-runtime","version":"21"}]}` |
| jdk | [cko-dm-java-jdk23-annotation-processing](modules/jdk23-annotation-processing.json) | 1 | `{"op":"and","args":[{"op":"fact","name":"annotation_processing"},{"op":"technology","id":"jdk-compiler"},{"op":"version_at_least","id":"jdk-compiler","version":"23"}]}` |
| jdk | [cko-dm-java-jdk24-security-manager](modules/jdk24-security-manager.json) | 1 | `{"op":"and","args":[{"op":"technology","id":"jdk-runtime"},{"op":"version_at_least","id":"jdk-runtime","version":"24"}]}` |
| jdk | [cko-dm-java-jdk26-final-fields](modules/jdk26-final-fields.json) | 1 | `{"op":"and","args":[{"op":"technology","id":"jdk-runtime"},{"op":"version_at_least","id":"jdk-runtime","version":"26"}]}` |
| jdk | [cko-dm-java-jdk-migration](modules/jdk-migration.json) | 1 | `{"op":"fact","name":"jdk_migration"}` |
| experimental | [cko-dm-java-jdk-preview](modules/jdk-preview.json) | 1 | `{"op":"and","args":[{"op":"fact","name":"preview_api"},{"op":"technology","id":"jdk-compiler"},{"op":"technology","id":"jdk-runtime"}]}` |
| adapter | [cko-dm-java-adapter-spring-boot](modules/adapter-spring-boot.json) | 2 | `{"op":"technology","id":"spring-boot"}` |
| adapter | [cko-dm-java-adapter-spring-security](modules/adapter-spring-security.json) | 2 | `{"op":"technology","id":"spring-security"}` |
| adapter | [cko-dm-java-adapter-spring-data-jpa](modules/adapter-spring-data-jpa.json) | 2 | `{"op":"technology","id":"spring-data-jpa"}` |
| adapter | [cko-dm-java-adapter-spring-kafka](modules/adapter-spring-kafka.json) | 2 | `{"op":"technology","id":"spring-kafka"}` |
| adapter | [cko-dm-java-adapter-jakarta-persistence](modules/adapter-jakarta-persistence.json) | 2 | `{"op":"technology","id":"jakarta-persistence"}` |
| adapter | [cko-dm-java-adapter-quarkus](modules/adapter-quarkus.json) | 2 | `{"op":"technology","id":"quarkus"}` |
| adapter | [cko-dm-java-adapter-micronaut](modules/adapter-micronaut.json) | 2 | `{"op":"technology","id":"micronaut"}` |
| adapter | [cko-dm-java-adapter-hibernate-orm](modules/adapter-hibernate-orm.json) | 2 | `{"op":"technology","id":"hibernate-orm"}` |
| adapter | [cko-dm-java-adapter-mysql](modules/adapter-mysql.json) | 2 | `{"op":"technology","id":"mysql"}` |
| adapter | [cko-dm-java-adapter-rabbitmq](modules/adapter-rabbitmq.json) | 2 | `{"op":"technology","id":"rabbitmq"}` |
| adapter | [cko-dm-java-adapter-opa](modules/adapter-opa.json) | 2 | `{"op":"technology","id":"opa"}` |
| adapter | [cko-dm-java-adapter-caffeine](modules/adapter-caffeine.json) | 2 | `{"op":"technology","id":"caffeine"}` |
| adapter | [cko-dm-java-adapter-resilience4j](modules/adapter-resilience4j.json) | 3 | `{"op":"technology","id":"resilience4j"}` |
| adapter | [cko-dm-java-adapter-jspecify](modules/adapter-jspecify.json) | 2 | `{"op":"technology","id":"jspecify"}` |
| adapter | [cko-dm-java-adapter-testcontainers](modules/adapter-testcontainers.json) | 2 | `{"op":"technology","id":"testcontainers"}` |
| adapter | [cko-dm-java-adapter-archunit](modules/adapter-archunit.json) | 2 | `{"op":"technology","id":"archunit"}` |
| adapter | [cko-dm-java-adapter-mapstruct](modules/adapter-mapstruct.json) | 2 | `{"op":"technology","id":"mapstruct"}` |
| adapter | [cko-dm-java-adapter-openrewrite](modules/adapter-openrewrite.json) | 2 | `{"op":"technology","id":"openrewrite"}` |
| adapter | [cko-dm-java-adapter-opentelemetry](modules/adapter-opentelemetry.json) | 2 | `{"op":"technology","id":"opentelemetry"}` |
| adapter | [cko-dm-java-adapter-picocli](modules/adapter-picocli.json) | 2 | `{"op":"technology","id":"picocli"}` |
| adapter | [cko-dm-java-adapter-spring-batch](modules/adapter-spring-batch.json) | 2 | `{"op":"technology","id":"spring-batch"}` |
| adapter | [cko-dm-java-adapter-jooq](modules/adapter-jooq.json) | 2 | `{"op":"technology","id":"jooq"}` |
