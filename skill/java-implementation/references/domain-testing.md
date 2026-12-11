# 条件付き知識：JUnit 5・JMHの検証契約
適用: JUnit/JMHを採用済み、または検証方式を比較する場合のみ。VERIFY/PERF の補助。別版・他テスト方式は実契約で判断する。

## JUnit Jupiter 5.13.4
- テスト定義、発見、選択、開始、終了、成功、skip、abortを分ける。パラメータ・dynamic test・反射探索で対象がなくなった時に成功扱いしない。期待するtest ID・実呼出数・異常系の件数と結果を独立に照合する。既存のskipを削除して見かけの成功を作らない。
- preemptive timeout/SEPARATE_THREADは別スレッドで動作するため、ThreadLocalで結び付くトランザクション等が元のテストと一致しない場合がある。SAME_THREADでも割込みに応答しない処理が停止する保証はない。対象の実timeout設定・実行スレッドと外部副作用を観測する。
- 実装がJUnit以外の場合、同じ目的を既存ランナーで満たす。JUnitの採用を義務化しない。

## JMH 1.37
- 別プロセスfork、warmup、measurement、入力分布、結果の消費、実処理件数、JDK/OS/CPU/heap条件を明示する。同一JVM内で測る順序により最適化プロファイルが干渉し得る（公式Forking例）。単一測定や処理0件を性能向上としない。
- マイクロベンチは局所機構の比較であり製品のSLA/負荷試験ではない。実製品の入口、実I/O、失敗率、tail latency、資源消費は別計測。比較前後の機能一致を独立に確認する。

根拠（2026-12-11 確認）: [JUnit 5.13.4 User Guide](https://docs.junit.org/5.13.4/user-guide/)、[JMH 1.37 Forking sample](https://github.com/openjdk/jmh/blob/1.37/jmh-samples/src/main/java/org/openjdk/jmh/samples/JMHSample_12_Forking.java)。今回JUnit/JMHの実行、対象版の採用承認は行っていない。
