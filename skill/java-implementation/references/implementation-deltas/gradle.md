# Gradle 9.0.0: テスト・アーカイブ契約の差分
確認日2026-12-11。公式9.0移行ガイドと固定v9.0.0原本を照合。実Gradle実行は未実施。Gradleのwrapper版と製品JDK版は別。

## GRADLE-90-EMPTY-TEST — テスト未発見の既定失敗
発動: Gradle 8→9移行/9.0.0利用でtest sourcesがあるのにテストが未発見、JUnit等の選択設定を変更する。
差分: 9.0.0 AbstractTestTaskのfailOnNoDiscoveredTestsは既定true。test sourcesがありtest taskが実行されたうえでfilterなし、発見0件なら失敗する。filterありはfailOnNoMatchingTests等の別契約。ソース自体がない、NO-SOURCE、UP-TO-DATE、SKIPPED、発見済みだが全skip/abortをすべて同じ失敗とみなさない。移行のためにfailOnNoDiscoveredTests=falseへ一括変更せず実際のframework/engine/classpathを調べる。
試験: 旧版と9.0で同一fixtureを使い、正しいengine、誤設定、filter不一致、空source、意図的skipを個別に実行。task outcome、発見ID/実行ID、exit codeを記録する。
根拠: [9.0 migration guide](https://docs.gradle.org/current/userguide/upgrading_major_version_9.html)、[AbstractTestTask v9.0.0](https://github.com/gradle/gradle/blob/v9.0.0/platforms/software/testing-base/src/main/java/org/gradle/api/tasks/testing/AbstractTestTask.java)。

## GRADLE-90-ARCHIVE — 再現可能archiveと実行権限
発動: Gradle 8→9移行/9.0.0利用でJar/Zip/War等を生成し、timestamp・順序・実行ビットを成果物の契約にしている場合。
差分: 9.0で標準archive taskは再現可能順序、固定timestamp、ファイル0644/ディレクトリ0755が既定。従来の入力側実行ビットを引き継ぐと仮定しない。Unix launcherを含むZIP等では必要なファイルだけ権限を明示するかuseFileSystemPermissions()と影響を比較。すべてのファイルを実行可能にしたり再現性を一律無効にしない。外部packagerや個別設定済みtaskは別。
試験: 空の出力から2回作成しhashとZIP/TARのentry属性を照合。別の展開環境で本来実行可能なlauncherと非実行ファイルを確認。archive同値と実際の起動は別に受入。
根拠: [9.0 migration guide](https://docs.gradle.org/current/userguide/upgrading_major_version_9.html)、[AbstractArchiveTask v9.0.0](https://github.com/gradle/gradle/blob/v9.0.0/subprojects/core/src/main/java/org/gradle/api/tasks/bundling/AbstractArchiveTask.java)。
