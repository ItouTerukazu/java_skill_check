# Evidence Delta — 外部調査による実装判断の差分
一般的なJava文法・設計原則・有名API一覧は追加しない。収録は版固有の既定値/API/挙動の差、仕様と実装の相違、修正PR/回帰試験、相互作用、実測条件付き知見に限定する。既存正本の判定・安全・証跡管理は別責務として維持。

追加1件ごとに安定ID、技術と具体版、発動条件、差分、反例/範囲外、検証方法、一次根拠、確認日、未実施範囲を記す。対象技術・解決済み版・実際の操作が判明している場合だけ該当資料を読む。現行と候補を分け、未確認はunknown。記録範囲を超える版は一次資料を再確認する。

| 確認済み技術・操作 | 参照 | 差分ID |
| --- | --- | --- |
| Spring Framework 6.1/6.2/7.0、暗黙引数名・rollback・DI・retry移行 | [Spring](spring-framework.md) | SF-61-PARAM / SF-61-FUTURE / SF-62-DI / SF-70-RETRY-COUNT / SF-70-RETRY-RECOVERY |
| Hibernate ORM 6.6、merge・Criteria型変換 | [Hibernate](hibernate-orm.md) | HIB-66-MERGE / HIB-66-CAST |
| Jackson 2.18.3→3.0.0 / Boot 4.0、JSON契約・mapper・module | [Jackson](jackson.md) | JACKSON-30-DEFAULTS / BOOT-40-MAPPER / BOOT-40-MODULES |
| pgJDBC 42.7.13〜42.7.15、prepare・batch・numeric・認証・stream | [pgJDBC](pgjdbc.md) | PGJ-42713-PATH / PGJ-42713-DDL / PGJ-42713-BATCH / PGJ-42715-NUMERIC / PGJ-42715-TLS / PGJ-42714-AUTH / PGJ-42714-PADDING |
| Kafka Streams 3.9/4.x、例外・最適化・state移行/復旧 | [Kafka Streams](kafka-streams.md) | KSTREAM-39-PROCESS / KSTREAM-40-TOPOLOGY / KSTREAM-43-OFFSETS / KSTREAM-431-NATIVE / KSTREAM-432-STORE-GROUP |
| Spring Boot 4 / Batch 6、metadata永続化・再開 | [Spring Batch](spring-batch.md) | BATCH-60-REPOSITORY |
| Gradle 9、テスト発見・archive権限 | [Gradle](gradle.md) | GRADLE-90-EMPTY-TEST / GRADLE-90-ARCHIVE |
| JDK 27移行、GC・object layout | [JDK](jdk27.md) | JDK-27-GC / JDK-27-HEADERS |
| JDK 26、HTTP/3・proxy・fallback | [JDK HTTP](jdk26-http.md) | JDK-26-HTTP3 |

累計9領域28差分。機械可読正本のルール・tech catalogを変更するものではない。索引はAI向け遅延参照でありJava CLI自動選択ではない。正本未登録技術は実依存・利用を確認する。

モデルの既有知識は版・時点によって異なる。未認知を推測で断定しない。固定課題で追加資料なし/ありを比較し、増分効果のない資料は重複・陳腐化・読込費用を検討して縮減。実モデル評価前は差分候補であり効果確定ではない。
