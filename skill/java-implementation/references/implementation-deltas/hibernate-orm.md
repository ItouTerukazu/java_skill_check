# Hibernate ORM 6.6: 永続化・Criteria差分
確認日2026-12-11。公式migration guide（閲覧時6.6.59.Final）と6.6.0原本を照合。実DB未試験。他ORMへ一般化しない。

## HIB-66-MERGE — 削除済みdetached entity
発動: 6.6移行/利用で既存entityをmergeし、別transactionで行が削除され得る。
差分: 以前は一致行がない場合INSERTする経路があった。6.6では明確にdetachedと判定できる（生成IDまたは非primitive @Versionが判断根拠）場合に楽観ロック失敗。DefaultMergeEventListenerはisTransientがFALSEならStaleObjectStateExceptionを投げる。JPA境界ではOptimisticLockException。assigned IDかつ識別できるversionなし等の区別不能なケースは一律変更されない。mergeをupsertに利用している場合は業務契約を確認。
試験: 実EntityManagerでdetach、別transaction削除、merge/flush、例外と最終行不存在。生成ID/assigned ID、primitive/非primitive version、新規INSERTを分離。
根拠: [6.6 migration guide](https://docs.hibernate.org/orm/6.6/migration-guide/)、[DefaultMergeEventListener 6.6.0](https://github.com/hibernate/hibernate-orm/blob/6.6.0/hibernate-core/src/main/java/org/hibernate/event/internal/DefaultMergeEventListener.java)。

## HIB-66-CAST — CriteriaのasとSQL CAST
発動: 6.6移行/利用、Expression.as(Class)をSQL CAST目的に使用。
差分: 6.6のasは式オブジェクト側の型変更でありSQL変換ではない。6.6.0 AbstractSqmExpression.asはAsWrapperSqmExpressionを生成。公式guideは実変換にJpaExpression.cast(Class)を示す。採用JPA版による標準APIの差も確認。
試験: 数値→文字等の生成SQLと実DB結果を比較し、Javaコンパイル成功をSQL変換成功としない。
根拠: [6.6 migration guide](https://docs.hibernate.org/orm/6.6/migration-guide/)、[AbstractSqmExpression 6.6.0](https://github.com/hibernate/hibernate-orm/blob/6.6.0/hibernate-core/src/main/java/org/hibernate/query/sqm/tree/expression/AbstractSqmExpression.java)。
