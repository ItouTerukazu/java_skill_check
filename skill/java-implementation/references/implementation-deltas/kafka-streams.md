# Kafka Streams 3.9: 処理中例外の新境界
確認日2026-12-11。KIP-1033 accepted 3.9、固定3.9.0実装を照合。実broker未試験。broker版・Spring Kafka listenerに一般化しない。

## KSTREAM-39-PROCESS — processing.exception.handler
発動: Kafka Streams 3.9移行/利用、DSL/Processor APIのprocess時例外。
差分: 3.9でProcessingExceptionHandlerとprocessing.exception.handlerが追加、3.9.0の既定はLogAndFailProcessingExceptionHandler。ProcessorNodeはFAILならFailedProcessingException、継続側ではdropped-records sensorを記録する。handler自体の例外も失敗経路。CONTINUEには処理途中のstate store変更やforward済み副作用をrecord単位で取り消す保証がない。EOSを理由に個々の失敗recordのatomicityを推定しない。
試験: 正常→処理途中例外→次record、fail/continue、handler自体の例外。state/forward/offset/commit、再起動時の再処理、dropped指標を観測。broker境界は実brokerで検証。既存try/catch置換は等価性確認後。
根拠: [KIP-1033](https://cwiki.apache.org/confluence/spaces/KAFKA/pages/300026309/KIP-1033+Add+Kafka+Streams+exception+handler+for+exceptions+occurring+during+processing)、[StreamsConfig 3.9.0](https://github.com/apache/kafka/blob/3.9.0/streams/src/main/java/org/apache/kafka/streams/StreamsConfig.java)、[ProcessorNode 3.9.0](https://github.com/apache/kafka/blob/3.9.0/streams/src/main/java/org/apache/kafka/streams/processor/internals/ProcessorNode.java)。

## KSTREAM-40-TOPOLOGY — KAFKA-19668: processValues移行と最適化
確認日2026-12-11。発動: transformValues/flatTransformValues→processValues移行、または新規processValues/process利用でmerge repartition topics最適化が有効。3.3.0導入時からの問題で4.0.0/4.1.0への移行は注意。
差分: valueを変えるnodeの属性不足によりrepartition位置の最適化が不適切となり得る。修正PR #20470はnode属性を修正するが、既存トポロジーとの互換性のため内部flagの既定はfalse。Jira上の修正対象は4.0.1/4.1.1/4.2.0。固定4.0.1/4.1.1のStreamsBuilderでfalse既定を確認した。該当版で修正を有効化するには__enable.process.processValue.fix__をtrueとしたTopologyConfigをStreamsBuilderへ渡す必要がある。実際に使う版の公式guideと修正有無を再照合する。既存processValues運用中ならflag切替だけでトポロジーが変わり得るため無条件に有効化しない。4.0系の現行guideは4.0.2を案内しており、古い修正版を新規推奨版としない。
試験: 旧/新API、最適化有無、flag有無でTopology.describeとinternal topic/store名を比較し、value型変更→repartitionのSerde、集計結果、既存state/changelogからの復旧、停止時間を検証。既存application.idのまま本番で試さない。broker版のみ、通常consumerのみ、最適化なしはこの不具合の発動条件とは別。
根拠: [KAFKA-19668](https://issues.apache.org/jira/browse/KAFKA-19668)、[PR #20470, merge 9ba7dd68e64e78b60071d0e89f4f4c181bf57fca](https://github.com/apache/kafka/pull/20470)、[StreamsBuilder 4.0.1](https://github.com/apache/kafka/blob/4.0.1/streams/src/main/java/org/apache/kafka/streams/StreamsBuilder.java)、[StreamsBuilder 4.1.1](https://github.com/apache/kafka/blob/4.1.1/streams/src/main/java/org/apache/kafka/streams/StreamsBuilder.java)、[4.0 migration guide](https://kafka.apache.org/40/streams/developer-guide/dsl-api/)、[4.1 migration guide](https://kafka.apache.org/41/streams/developer-guide/dsl-api/)。修正PRのRepartitionOptimizingTest等の差分を閲覧、実Kafka/回帰試験は未実施。

## KSTREAM-43-OFFSETS — KIP-1035と4.2以前への切戻し
確認日2026-12-11。発動: Kafka Streams 4.2以前→4.3、または4.3→4.2以前の移行で永続state storeを保持する。
差分: 4.3.0から各store内にchangelog offsetを保持し、従来のtask単位.checkpointを初回起動で移行。組込みRocksDBではoffsets column familyを追加。4.2以前はそのcolumn familyを開く契約がなく、4.3が書いたstate.dirをそのまま使ったin-flight downgradeは非対応。公式guideは停止・旧形式でのchangelog復元を案内するが、復元可能性、retention、容量、停止時間を事前確認し、運用データの退避・承認なしにstate.dirを消さない。logging無効や独自storeは同じ復元保証としない。4.3時点のEOS crash時の全復元は依然必要で、KIP-1035をKIP-892のtransactional state実現と混同しない。
試験: 非本番の同一入力・changelogを用い、4.2→4.3初回移行、clean shutdown/異常終了、4.3→4.2の復元、offsetと最終集計結果・復元時間・disk容量を比較。古いJARだけに戻すことをロールバック完了としない。
根拠: [4.3 upgrade guide](https://kafka.apache.org/43/streams/upgrade-guide/)、[RocksDBStore 4.2.0](https://github.com/apache/kafka/blob/4.2.0/streams/src/main/java/org/apache/kafka/streams/state/internals/RocksDBStore.java)、[4.3.0](https://github.com/apache/kafka/blob/4.3.0/streams/src/main/java/org/apache/kafka/streams/state/internals/RocksDBStore.java)。固定版ソースのoffsets family有無を照合。実broker/切戻し試験未実施。

## KSTREAM-431-NATIVE — KAFKA-20616/20688のRocksDB native leak
確認日2026-12-11。発動: Kafka Streams 4.3.0でRocksDB state storeを使い、task close/rebalance/recoveryが反復する運用、または4.3.1への更新検討。
差分: 4.3.0のoffsets用ColumnFamilyOptionsは生成後に所有fieldとして保持されず、closeで回収できない。さらにclose例外時のhandle解放にも問題。4.3.1の原本はoffsetsCfOptionsをfield化し通常closeとnull-safe cleanupにcloseを追加。公式4.3.1移行情報は修正を明記する。Java heap使用量が安定していてもnative RSSが増えるため、-Xmxを上げるだけで解決したとしない。修正版と実際に使うRocksDB版、他のnative leak要因を確認。
試験: 同一workload・state数・rebalance回数・close失敗条件で4.3.0と修正版を隔離比較し、RSS/cgroup memory、heap、task/store open-close、終了時の資源を観測。意図的な本番障害誘発は禁止。修正があることと、実環境の増加量がゼロになることを区別する。
根拠: [KAFKA-20616](https://issues.apache.org/jira/browse/KAFKA-20616)、[KAFKA-20688](https://issues.apache.org/jira/browse/KAFKA-20688)、[4.3 upgrade](https://kafka.apache.org/43/getting-started/upgrade/)、[RocksDBStore 4.3.0](https://github.com/apache/kafka/blob/4.3.0/streams/src/main/java/org/apache/kafka/streams/state/internals/RocksDBStore.java)、[4.3.1](https://github.com/apache/kafka/blob/4.3.1/streams/src/main/java/org/apache/kafka/streams/state/internals/RocksDBStore.java)。ソース照合のみ。nativeメモリ実測未実施。

## KSTREAM-432-STORE-GROUP — KAFKA-20464とtask IDの変更
確認日2026-12-11。発動: ConnectedStoreProvider#stores()で同一StoreBuilderを複数processorが返す構成を4.2.2/4.3.2/4.4.0の修正版へ更新する。
差分: 以前はcompatible store factoryを上書きして接続済みprocessor名を失う経路があった。4.3.2原本は既存compatible factoryを保持し、同一storeのprocessorを同じsubtopologyへグループ化する。影響対象ではtask IDが変わり初回startupでchangelogから復元。storeを名前で明示接続する方式は公式guide上この変更の対象外。修正によるtopology変化をデータ破損と同一視せず、復元条件を確認する。
試験: 実際のsupplier/StoreBuilder、固定入力とpartition、旧新Topology.describe・subtopology・task ID・store値・restore時間を比較。共有storeが単一threadに割り当てられる条件と例外を検証する。既存stateを無条件に再利用・削除しない。
根拠: [KAFKA-20464](https://issues.apache.org/jira/browse/KAFKA-20464)、[4.3 upgrade guide](https://kafka.apache.org/43/streams/upgrade-guide/)、[InternalTopologyBuilder 4.3.1](https://github.com/apache/kafka/blob/4.3.1/streams/src/main/java/org/apache/kafka/streams/processor/internals/InternalTopologyBuilder.java)、[4.3.2](https://github.com/apache/kafka/blob/4.3.2/streams/src/main/java/org/apache/kafka/streams/processor/internals/InternalTopologyBuilder.java)。実broker/状態復元未試験。
