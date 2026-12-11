# 条件付き知識：十進数・金額・単位
適用: 金額、税、数量、換算等で十進精度や表現契約がある場合。浮動小数点一般を禁止しない。既存 DATA/TYPE/COLLECTION/VERIFY の具体化であり新しい必須ルールではない。

- 通貨・単位・許容範囲・桁数、丸め方式と丸めを行う時点（明細、集計、税等）を要求から確定する。小数桁の固定、精度、値域は別概念。外部入力は元の十進表現を保持できる経路を選ぶ。BigDecimal(double) は二進浮動小数点値を厳密に展開するため、意図した十進入力とは異なり得る。valueOf(double) も既に失われた精度を復元しない。
- BigDecimal の compareTo と equals は異なる。数値上の同値とscale込みの表現同値を区別し、HashSet/HashMap と TreeSet/TreeMap のキー契約を試験する。全入力を無条件で stripTrailingZeros しない。
- 非終端除算、負数、丸め境界、整数変換の端数・桁あふれを検査。longValueExact 等や Math.addExact は厳密整数契約の場合の候補。例外を業務エラーへ変換する場所を決める。
- 既存の金額型、BigDecimal と通貨の値型、JSR 354/Moneta 等を比較する。Moneta 1.4.5 の Money は通貨と MonetaryContext を持つが、既定精度や丸めがプロジェクト契約と一致する保証はない。採用済みの版・ライセンス・数値変換・通貨混在・永続化互換を確認する。外部ライブラリ追加は必須でない。

根拠（2026-12-11 確認）: [Java SE 17 BigDecimal](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/math/BigDecimal.html)、[Moneta 1.4.5 Money 原本](https://github.com/JavaMoney/jsr354-ri/blob/1.4.5/moneta-core/src/main/java/org/javamoney/moneta/Money.java)。Moneta のコードは調査のみ、転載・依存追加・実行なし。
