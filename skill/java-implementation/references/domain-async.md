# 条件付き知識：Future・タイムアウト・処理停止
適用: CompletableFuture/CompletionStage 等による非同期処理、並行処理の修正。現行 executor、利用JDK、外部I/O契約を確かめた場合に限る。CONC/ASYNC/DISTRIB/VERIFY の補助。

- 応答の期限切れ、Future の完了・取消、実際の処理停止、外部副作用の確定を別状態にする。Java SE 17 CompletableFuture.cancel(true) はFutureを例外完了させるが、実行中の計算の割込みを保証しない。orTimeout は同じFutureを期限切れで例外完了させるだけで、処理停止の機構ではない。Futureを他者と共有している場合の影響も確認する。
- 対象の通信/DBクライアントのdeadline・cancel契約、割込み対応、資源解放、遅延成功を確認する。結果が不明な非冪等処理を無条件に再試行しない。外部副作用の停止を保証できない場合は不確定結果として扱い、照合・冪等キー・復旧設計を検討する。
- 非asyncの継続処理は完了スレッド等で動き得る。asyncでExecutorを指定しない処理は原則commonPoolを利用する。I/O待ち、CPU処理、接続数、キュー、拒否、shutdownの責任を明示し、既存実行基盤や成熟したライブラリを比較する。全処理を専用executorへ移すことやVirtual Threadsを強制しない。
- 検証: latch等で開始/終了を同期して取消後の副作用と資源解放を観測する。固定sleepやFutureのisDoneだけを終了証拠にしない。deadlineの前後、失敗、飽和、呼出元の取消、重複、実I/Oの解放を対象に応じ検証する。

根拠（2026-12-11 確認）: [Java SE 17 CompletableFuture](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/util/concurrent/CompletableFuture.html)。別Future型やクライアント実装へ同じ契約を無条件に適用しない。
