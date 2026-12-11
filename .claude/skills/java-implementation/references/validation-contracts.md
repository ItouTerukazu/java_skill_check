# 条件付き検証ガイド：パーサーと公開初期化契約

2026-12-11。v0.6.0 の既存ルールの実行補助資料。汎用必須要件の追加ではなく、対象が文字列パーサー、日時検証、設定モデル等である場合のみ使用する。機械可読正本・適用述語・版・本文指紋は変更しない。

## 1. 入力全体の妥当性（CONTRACT-03 / DATA-02 / DATA-03 / ERROR-02）

1. 採用プロトコル、仕様版、許容文字・値域、null、空白、入力長、寛容モードと厳格モードを確認する。入力値の正規化を許す契約と、元の文字列の妥当性を保証する契約は別に扱う。
2. パース成功だけを妥当性の証拠としない。全文消費、未解決エラー、元の各フィールドの値域、フィールド間の整合性、正規化後の意味を独立に確認する。接尾辞、不正フィールドの相殺、丸め、オーバーフローを負例に入れる。部分パースが意図した公開契約なら全文消費を強制しない。
3. 既存ライブラリと公式仕様の差を確認し、仕様で要求する範囲がライブラリの制約より広いときは代替や補完を比較する。一般的な厳格モードを選んだだけで特定プロトコルへの適合を断定しない。
4. 正常例、異常例、境界を横断する性質テスト（VERIFY-05/06）、従来利用者との互換性を検査する。入力受理・拒否と例外を分けて観測する。

### Java日時パーサーの場合だけ

- DateTimeFormatter.parseUnresolved は解析フェーズと解決・検証フェーズを分けるAPI。ParsePositionを保持してerrorIndexと消費位置を確認する。全文パースでも解決前のフィールド値が妥当であるとは限らない。
- RFC 3339 full-time を採用した場合、ローカル時・分・秒と時差の構文・範囲を変換前に確認する。正規化後に時差が不正値を打ち消しても元入力を有効としない。日境界の繰り上げ・繰り下げ、正負の時差と分単位の時差を含める。通常秒の範囲と日付に依存するうるう秒の判定を区別し、単独timeに日付がない制約も明記する。
- RFC 3339 はISO 8601の全形式と同一ではない。秒を省略した入力、不正な接尾辞、空の小数部を検査し、許容される小文字zを不用意に拒否しない。採用仕様のoffset範囲をJDKのZoneOffsetにそのまま代用できるか確認する。

### JSON Schemaの場合だけ

- 対象draft、使用vocabulary、formatのannotation/assertion、実際の検証器設定、型制約を独立に確認する。Draft 2020-12のannotation既定動作を、全実装におけるformat assertion保証と混同しない。
- time/date/date-timeを採用した場合、対応する仕様のABNFと正式なテストスイートを独立オラクルとして確認する。外部スイートの版を固定し、実行した場合のみ結果を報告する。内部matches(null)の挙動だけからJSON Schemaのnullの公開結果を断定しない。

## 2. 初期化・等価性の契約（CONTRACT-01/02 / TYPE-01/02/04 / NULL-02 / VERIFY-01/05/06）

- コンストラクターが引数、既定値、依存する状態、不変条件を意図どおり反映しているかを、公開アクセサーと実利用経路から確認する。引数を無視することが意図した設計の場合は根拠を残す。booleanの組合せ、null・空値、デフォルトと明示指定の差を検査する。
- equals/hashCode の対象フィールドと等価性の同値関係を確認する。異なる値でhashが衝突するだけでは欠陥としない。等しい値のhash一致と、変化していない値での安定性を検証する。可変キーの利用や所有境界は呼出側の実証と分ける。
- 初期化修正・厳格化は既存公開挙動を変更する可能性がある。既存の利用箇所、仕様、独立試験で必要性を立証し、移行方針を選択する。反例があるだけで不要なライブラリ採用や再設計を強制しない。

## 3. 調査根拠・適用限界

確認日 2026-12-11、対象版固定または明記。以下は既存ルールの補助参照であり、v0.6.0正本の88出典台帳に追加済みという意味ではない。

| 一次仕様・実装例 | 採用理由・限界 |
| --- | --- |
| [RFC 3339 §5.6](https://www.rfc-editor.org/rfc/rfc3339.html#section-5.6) (2002) | 受理する日時文法とフィールド範囲の原典。採用プロトコルに限って適用。 |
| [Java SE 17 DateTimeFormatter](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/time/format/DateTimeFormatter.html) | 解決前パース、全文消費とエラー位置のAPI契約。Javaの使用版で照合。 |
| [Java SE 17 Object](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/lang/Object.html) | 等価性とhashCodeの契約。実際の可変キー利用は別途確認。 |
| [JSON Schema Draft 2020-12 Validation §7](https://json-schema.org/draft/2020-12/json-schema-validation#section-7) | format annotation/assertionと型ごとの契約。IETFのInternet-Draftとして公開されたdraft仕様でありRFCと混同しない。 |
| [JSON Schema Test Suite: time](https://github.com/json-schema-org/JSON-Schema-Test-Suite/blob/main/tests/draft2020-12/optional/format/time.json)、[date](https://github.com/json-schema-org/JSON-Schema-Test-Suite/blob/main/tests/draft2020-12/optional/format/date.json) | 独立の適合試験例。main参照は固定版ではない。今回は内容を調査したがスイート全体は実行・転載していない。 |

本補助資料の具体的な根拠はリポジトリの `plugins/java-implementation/evals/holdout-v0.6.0/RESULTS.md`。6原本、8,821検査、1,451不一致（同じ根本原因の反復を含む）。実製品の修正や効果測定は未実施。P2で専用fact・新規ルールが必要かは、別製品と全カタログの回帰を実施して判断する。
