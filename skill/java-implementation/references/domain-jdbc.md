# 条件付き知識：JDBC・接続プール・資源所有
適用: JDBC、Connection、接続プールやトランザクション境界を実際に使用・比較する場合。IO/PERSIST/TX/ERROR/VERIFY の補助。

- 接続、トランザクション、statement/result setの所有者を区別する。JDBC Connection の既定はautoCommitだが、実データソース・プール・フレームワークの設定で確認する。トランザクションを自分で管理する場合、成功のcommit、失敗のrollback、close、状態復元を区別する。active transactionのclose結果はJDBC上で実装依存であり、closeだけでrollback済みとしない。既存のトランザクション管理者が所有している接続を勝手にcommit/closeしない。
- commitの通信失敗時に永続化されていないと推定しない。業務キーで照合し、不確定状態を扱う。setAutoCommit変更による暗黙commit、savepointによる部分rollback、分離レベル、read-only、statement timeoutを対象DB/driverで検証する。
- try-with-resourcesでは逆順close、主要例外と抑制例外を区別する。rollback/close失敗で元の業務エラーを隠さない。接続プールへの返却と物理closeは異なる。HikariCP 5.1.0 のProxyConnection.closeは条件付きrollbackとdirty stateのresetを行う例だが、全プール・全経路の保証ではない。
- 実DBで正常commit、rollback、失敗中断、再借用後の接続状態、同一キーの競合を照合する。モックの呼出回数だけでDBの永続性、分離性を合格としない。プールの置換は測定と既存運用契約を確認してから比較する。

根拠（2026-12-11 確認）: [Java SE 17 JDBC Connection](https://docs.oracle.com/en/java/javase/17/docs/api/java.sql/java/sql/Connection.html)、[JLS 17 §14.20.3](https://docs.oracle.com/javase/specs/jls/se17/html/jls-14.html#jls-14.20.3)、[HikariCP 5.1.0 ProxyConnection](https://github.com/brettwooldridge/HikariCP/blob/HikariCP-5.1.0/src/main/java/com/zaxxer/hikari/pool/ProxyConnection.java)。プール実機・DB試験は今回未実行。
