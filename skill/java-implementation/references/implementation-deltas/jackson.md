# Jackson databind 2.18.3 → 3.0.0
確認日2026-12-11。両リリースタグのenum宣言を比較。実mapper起動は未実施。

## JACKSON-30-DEFAULTS — 3既定値の逆転
発動: 2→3移行、または3.0のJSON受理契約の変更。
差分: 固定版の既定値は次のとおり。

| DeserializationFeature | 2.18.3 | 3.0.0 |
| --- | --- | --- |
| FAIL_ON_UNKNOWN_PROPERTIES | true | false |
| FAIL_ON_NULL_FOR_PRIMITIVES | false | true |
| FAIL_ON_TRAILING_TOKENS | false | true |

未知項目が受理され、null→primitiveと後続JSON値で従来成功した処理が失敗し得る。3.0.0 databind packageはtools.jackson.databind。frameworkの実効ObjectMapper/ObjectReaderを別に確認する。版変更だけで製品の挙動を断定しない。
試験: 未知属性、明示null、後続JSON値、正常単一文書を、各版の素のmapperと製品入口で比較。ストリームは別契約。
根拠: [2.18.3 DeserializationFeature](https://github.com/FasterXML/jackson-databind/blob/jackson-databind-2.18.3/src/main/java/com/fasterxml/jackson/databind/DeserializationFeature.java)、[3.0.0 DeserializationFeature](https://github.com/FasterXML/jackson-databind/blob/jackson-databind-3.0.0/src/main/java/tools/jackson/databind/DeserializationFeature.java)、[3移行guide（living）](https://github.com/FasterXML/jackson/blob/main/jackson3/MIGRATING_TO_JACKSON_3.md)。

## BOOT-40-MAPPER — Jackson 3のformat別auto-configuration
確認日2026-12-11。発動: Spring Boot 3→4.0移行、独自ObjectMapper beanでJSON/XML設定を上書きしている製品。
差分: Boot 4.0はJackson 3のJsonMapper/XmlMapper等のformat別beanを自動構成する。v4.0.0のJacksonAutoConfigurationには型を推論するConditionalOnMissingBean付きのJsonMapper.BuilderとJsonMapper返却メソッド、XmlMapper返却メソッドがある。旧来のObjectMapper beanを定義しただけで対象mapperの置換を保証しない。Jackson 2用ObjectMapperは別型・別auto-configuration。必要なformatのmapperまたはbuilder customizerを選び、実効HTTP converterを確認する。spring.jackson.use-jackson2-defaults=trueはconfigureForJackson2等を利用する互換性補助で、全挙動同一を保証しない。
試験: ApplicationContextの実bean型・個数・対象converter、独自serializer、JSON/XMLの実入出力、欠落/null/日時/未知項目の契約を旧新で照合。bare mapper試験とHTTP入口試験を分離。
根拠: [Boot 4.0 migration guide 固定revision](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide/e11f389f3671d1eb7fa346065410b5b1eab99c3c)、[JacksonAutoConfiguration v4.0.0](https://github.com/spring-projects/spring-boot/blob/v4.0.0/module/spring-boot-jackson/src/main/java/org/springframework/boot/jackson/autoconfigure/JacksonAutoConfiguration.java)。実Boot起動未実施。

## BOOT-40-MODULES — classpath module登録範囲の変更
確認日2026-12-11。発動: Boot 3→4.0でJackson 3、classpathに複数moduleや独自moduleを含む場合。
差分: Boot 3ではwell-known moduleが自動登録対象だったが、4.0ではclasspath上のmoduleを検索する。v4.0.0 JacksonProperties.findAndAddModules既定true、JacksonAutoConfigurationのfindAndAddModules(getClass().getClassLoader())分岐を確認。spring.jackson.find-and-add-modules=falseはこの探索経路を止めるもので、明示bean/登録を一律無効にする設定ではない。推移依存の追加でJSON表現やserializer選択が変化し得るため、依存だけでなく実効moduleを確認。既存機能が必要なmoduleを無条件に除去しない。
試験: 固定classpathの旧新、探索true/false、明示module登録を区別し、必要な型・独自serializerとHTTP公開契約を独立期待値で比較。自動検出を止めた場合の欠落も確認。
根拠: [Boot 4.0 migration guide 固定revision](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide/69514d69950df952f262ac26acd3e03572d8acc0)、[JacksonProperties v4.0.0](https://github.com/spring-projects/spring-boot/blob/v4.0.0/module/spring-boot-jackson/src/main/java/org/springframework/boot/jackson/autoconfigure/JacksonProperties.java)、[JacksonAutoConfiguration v4.0.0](https://github.com/spring-projects/spring-boot/blob/v4.0.0/module/spring-boot-jackson/src/main/java/org/springframework/boot/jackson/autoconfigure/JacksonAutoConfiguration.java)。実Boot起動未実施。
