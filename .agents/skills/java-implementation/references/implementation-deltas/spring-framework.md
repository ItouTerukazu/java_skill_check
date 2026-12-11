# Spring Framework 6.1/6.2: 実装判断の版差
確認日2026-12-11。対象は解決済みFramework本体の版。Bootの版だけで判定しない。固定版ソースと公式資料を照合。Spring実機は未実行。

## SF-61-PARAM — 暗黙引数名
発動: 6.1更新/利用でDI、MVC、SpEL等が暗黙引数名に依存。
差分: 6.1でLocalVariableTable解析が削除され、標準reflectionによる名前取得に依存するJavaコードでは-gだけでは不足。v6.1.0のStandardReflectionParameterNameDiscovererはisNamePresentがfalseならnullを返す。-parametersや明示名を比較し、実classから確認する。名前に依存しない箇所へ一律変更を強制しない。
試験: JDKプローブで-gのみ/-parametersありを比較し、実製品では複数候補DIや暗黙MVC引数のbindingをビルド成果物・実入口で試す。
根拠: [6.1 Release Notes](https://github.com/spring-projects/spring-framework/wiki/Spring-Framework-6.1-Release-Notes)、[DefaultParameterNameDiscoverer v6.1.0](https://github.com/spring-projects/spring-framework/blob/v6.1.0/spring-core/src/main/java/org/springframework/core/DefaultParameterNameDiscoverer.java)、[StandardReflectionParameterNameDiscoverer v6.1.0](https://github.com/spring-projects/spring-framework/blob/v6.1.0/spring-core/src/main/java/org/springframework/core/StandardReflectionParameterNameDiscoverer.java)。

## SF-61-FUTURE — Future返却時のrollback
発動: 6.1のimperative宣言的transaction、Future戻り値。
差分: v6.1.0 TransactionAspectSupportはreturn時点でisDoneのFutureのExecutionException causeを実効rollback規則で判定する。未完了Futureの後続失敗まで待たない。checked例外の一律rollbackやReactive transactionの保証とは異なる。
試験: 実proxy入口でDB更新、即時exceptional completion、未完了return後の失敗、checked/unchecked、rollback設定を分離し、永続行を照合。
根拠: [6.2 rolling back（6.1導入を説明）](https://docs.spring.io/spring-framework/reference/6.2/data-access/transaction/declarative/rolling-back.html)、[TransactionAspectSupport v6.1.0](https://github.com/spring-projects/spring-framework/blob/v6.1.0/spring-tx/src/main/java/org/springframework/transaction/interceptor/TransactionAspectSupport.java)。

## SF-62-DI — 単一候補の順位変更
発動: 6.1→6.2更新/6.2利用で型一致候補が複数、依存名・qualifier候補名とPriorityの競合。
差分: v6.1.0のdetermineAutowireCandidateではprimary→highest priority→名前照合、v6.2.0ではprimary→依存名/qualifier由来候補名→priority。候補絞込み等の前処理を無視して全DIの万能順位としない。collectionの順序付けは別。
試験: 同型2候補で名前とPriorityを競合させ、実際に注入されるbeanのIDを6.1/6.2で比較。primary有無、実効Qualifierと引数名を確認。
根拠: [6.2 Release Notes固定revision](https://github.com/spring-projects/spring-framework/wiki/Spring-Framework-6.2-Release-Notes/bdee2b91e80c84afd34c5b8df6e8ad639b1e626d)、[DefaultListableBeanFactory v6.1.0](https://github.com/spring-projects/spring-framework/blob/v6.1.0/spring-beans/src/main/java/org/springframework/beans/factory/support/DefaultListableBeanFactory.java)、[v6.2.0](https://github.com/spring-projects/spring-framework/blob/v6.2.0/spring-beans/src/main/java/org/springframework/beans/factory/support/DefaultListableBeanFactory.java)。

## SF-70-RETRY-COUNT — retry回数の定義が異なる
確認日2026-12-11。発動: Spring Retry 2.0.12のorg.springframework.retry.annotation.RetryableからSpring Framework 7.0.0のorg.springframework.resilience.annotation.Retryableへ移行する場合（programmatic retryも同様の回数差を確認）。
差分: 旧maxAttemptsは初回を含む（既定3）。新maxRetriesは初回後の再試行数（既定3、最大4回呼出し）。旧maxAttempts=3に相当する回数上限は新maxRetries=2。ただし例外選別、backoff、期限、proxy経路、外部副作用が同等とは限らない。旧retryFor/noRetryForと新includes/excludes/predicateの例外・cause判定は別途照合。新annotationの既定delay=1000ms。新EnableResilientMethodsによる有効化も確認する。依存切替だけで旧annotationが新annotationとして動作するとはみなさない。
試験: 外部副作用なしの失敗fixtureで、初回成功、1回失敗後成功、全失敗、除外例外、nested causeを対象に、呼出回数と最終例外、経過時間を旧新比較する。実proxy入口を利用。業務処理はDB commitや外部送信を別観測し、二重実行を許さない。
根拠: [Spring Retry 2.0.12 Retryable](https://docs.spring.io/spring-retry/docs/2.0.12/apidocs/org/springframework/retry/annotation/Retryable.html)、[Framework 7.0.0 Retryable](https://github.com/spring-projects/spring-framework/blob/v7.0.0/spring-context/src/main/java/org/springframework/resilience/annotation/Retryable.java)、[RetryPolicy v7.0.0](https://github.com/spring-projects/spring-framework/blob/v7.0.0/spring-core/src/main/java/org/springframework/core/retry/RetryPolicy.java)、[7.0 Resilience](https://docs.spring.io/spring-framework/reference/7.0/core/resilience.html)。旧API文書・新固定版ソース確認、実Spring起動未実施。

## SF-70-RETRY-RECOVERY — stateful retryと回復処理の移行
確認日2026-12-11。発動: Spring Retry 2.0.12でstateful=true、@Recover/recover、RecoveryCallback、RetryState、notRecoverableを利用しており、Framework 7.0.0内蔵resilienceへの移行を比較する場合。
差分: 旧statefulは同じ引数の後続呼出しへretry状態を引き継ぎ、失敗を再throwする契約。旧@Recoverは適合する例外・引数に応じた回復handlerを呼び出せる。新7.0.0 Retryableには旧stateful/recover/notRecoverable属性がなく、内蔵機構は試行枯渇時に最終例外を伝播する。単純なannotation名・回数の置換は旧の回復/再配送契約を維持しない。必要なら既存Spring Retryを保持し互換性を確認するか、明示的な回復処理やメッセージ基盤の再配送契約を比較。候補を自動採用しない。
試験: 同じ業務キーの再呼出し、異なるキー、回復成功/失敗、回復不可例外、transactionのrollbackとbroker再配送を個別に確認する。旧回復handlerの呼出し回数・返値・最終例外・永続状態を独立期待値にする。
根拠: [Spring Retry 2.0.12 Retryable](https://docs.spring.io/spring-retry/docs/2.0.12/apidocs/org/springframework/retry/annotation/Retryable.html)、[Recover](https://docs.spring.io/spring-retry/docs/2.0.12/apidocs/org/springframework/retry/annotation/Recover.html)、[RetryState](https://docs.spring.io/spring-retry/docs/2.0.12/apidocs/org/springframework/retry/RetryState.html)、[Framework 7.0.0 Retryable](https://github.com/spring-projects/spring-framework/blob/v7.0.0/spring-context/src/main/java/org/springframework/resilience/annotation/Retryable.java)、[7.0 Resilience](https://docs.spring.io/spring-framework/reference/7.0/core/resilience.html)。旧API文書・新固定版ソース確認、実Spring/broker未試験。
