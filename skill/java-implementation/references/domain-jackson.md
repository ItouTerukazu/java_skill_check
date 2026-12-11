# 条件付き知識：Jackson 2.xのJSON境界
適用: Jacksonを現行利用または比較候補として確認した場合のみ。以下のAPI観察はjackson-core/databind 2.18.3に固定する。他の版、Jackson 3.x、他のJSONライブラリは当該版の契約を調べる。DATA/CONTRACT/SEC/IO/VERIFY の補助。

- まず外部契約（未知プロパティ、重複キー、欠落、明示null、数値/文字列coercion、全文消費、最大サイズ）を決める。単一JSON文書を期待する場合は FAIL_ON_TRAILING_TOKENS 等で追加トークンを確認する。複数文書ストリームは別契約。2.18.3 databindでは同設定と FAIL_ON_NULL_FOR_PRIMITIVES は既定無効。フレームワークが設定を変更し得るので実効ObjectMapperを確認する。
- FAIL_ON_READING_DUP_TREE_KEY はtree読み込み用でありPOJO/Mapの全重複検出を保証しない。該当版のparser-level重複検出等と比較して実際の入口で負例を試験する。未知フィールドを常に拒否・受理せず、公開契約と互換性の要件に合わせる。
- 2.18.3 coreのStreamReadConstraintsには深さ、文字列/数値長、文書長、token数等の制約がある。版ごとの利用可否、既定値、単位、厳密さを確認する。入力全体の通信/圧縮展開後のサイズ制限、時間・同時実行・認可を別境界として設計する。グローバル既定を無断で変更しない。
- 多相型解決が必要な場合だけ、許可する型と入力の信頼境界を明示する。任意の入力から任意クラスを解決する設定を採用しない。使用版の公式セキュリティ資料と既存設定を確認する。
- 正常/異常JSONを同じ実効設定・HTTP入口で試験し、失敗時の応答、業務値への変換、資源上限を検証する。Jacksonが未使用なら導入指示に転換しない。

根拠（2026-12-11 確認）: [databind 2.18.3 DeserializationFeature](https://github.com/FasterXML/jackson-databind/blob/jackson-databind-2.18.3/src/main/java/com/fasterxml/jackson/databind/DeserializationFeature.java)、[core 2.18.3 StreamReadConstraints](https://github.com/FasterXML/jackson-core/blob/jackson-core-2.18.3/src/main/java/com/fasterxml/jackson/core/StreamReadConstraints.java)。対象版の実行は未実施。2.18.3を新規採用推奨版とはしない。
