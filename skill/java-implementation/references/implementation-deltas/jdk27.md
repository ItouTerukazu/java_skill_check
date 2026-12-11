# JDK 27 — JVMの既定値変更
確認日2026-12-11。Oracle JDK 27 migration guide（2026-09）に基づく仕様差分。JDK27原本/実機による照合は未実施。実行runtimeとJVM実装を確認し、JDK21等へ遡及しない。

## JDK-27-GC — 小規模環境の既定GC変更
発動: JDK 26以前→27移行でGCを明示指定せず、小さいCPU/memory割当の環境、起動・heap・tail latencyを重視する。
差分: JEP 523によりJDK27はG1を全環境の既定GCとする。従来の非server-class環境ではSerial GCが既定になり得た。したがって既定設定同士の比較ではGC変更の影響を含む。明示GC指定や別JVM実装で同じ変更が起こるとは限らない。小規模環境で常にG1が有利という意味でもない。
試験: 実際のJDK27、CPU/memory/cgroup制限・同一workloadで、既定選択をGC log/VM flagsで記録し、Serial/G1明示設定も比較。起動・RSS・GC pause・throughputを測り、制約に合う設定を採用。
根拠: [Oracle JDK27 Significant Changes（JEP 523）](https://docs.oracle.com/en/java/javase/27/migrate/significant-changes-jdk-27-release.html)。実測なし。

## JDK-27-HEADERS — compact object header既定化
発動: HotSpot JDK27移行でオブジェクトのメモリ積算、JOL等のlayout観測、VM内部layoutを前提とするライブラリ・native連携が対象。
差分: JEP 534により64-bit HotSpotのcompact object headerが既定となり、対象のheaderが96bitから64bitへ縮小。全オブジェクトの総サイズが一律4byte減る保証はない。alignment、fields、array、参照幅、VM flags、対象architectureを区別する。JDK25等のoptional設定時の知識を既定へ読み替える。
試験: 実runtimeのflag・layoutを確認し、代表クラス/arrayのallocation、heap/RSS、GC、実業務負荷を同条件で比較。VM内部offsetや過去の固定byte見積りを契約にしているコードは対象版で検証。JDK27でない場合は該当版を調査する。
根拠: [Oracle JDK27 Significant Changes（JEP 534）](https://docs.oracle.com/en/java/javase/27/migrate/significant-changes-jdk-27-release.html)。実JDK27/JOL測定未実施。
