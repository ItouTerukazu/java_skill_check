# JDK 26: java.net.httpのHTTP/3移行
確認日2026-12-11。Java SE 26 API・OpenJDK jdk-26-gaのHttpOptionを照合。JDK 26実行は未実施。

## JDK-26-HTTP3 — 希望protocolと厳格な接続条件の違い
発動: JDK 26の組込みHttpClientでHTTP/3への移行を検討し、実protocol、proxy、UDP/QUIC到達性が要件となる場合。JDK25以前や別HTTPライブラリへ一般化しない。
差分: HTTP_3は26で追加されたが既定ではない。client/requestの希望versionにHTTP_3を指定してもANY（指定なしの既定）やALT_SVCではHTTP/1.1/2へfallbackし得る。ALT_SVCでは通知された代替サービスを使用し、通知前の接続はHTTP/1.1/2となり得る。HTTP_3_URI_ONLYはrequest URIの同一authorityへのHTTP/3だけを試み、Alt-Svcを使わない。組込み実装はHTTP/3のproxy接続をサポートせず、通常はHTTP/2または1.1へdowngrade、URI_ONLYでproxyが選択されると失敗する。HTTP_3を希望versionに設定していなければH3_DISCOVERYは無効。要求の実protocolはresponse.version()で確認し、fallbackが許容されるか要件で判断する。
試験: 承認済みの隔離HTTP/3/HTTP/2 server、QUIC到達性、proxy有無、ANY/ALT_SVC/URI_ONLYの組合せで実version・失敗・再送・接続確立時間を観測する。HTTP/3が常に速い、または設定のみで厳格接続が保証されるとしない。非冪等操作の失敗後再送は別の業務契約。
根拠: [Java SE26 HttpOption](https://docs.oracle.com/en/java/javase/26/docs/api/java.net.http/java/net/http/HttpOption.html)、[Http3DiscoveryMode](https://docs.oracle.com/en/java/javase/26/docs/api/java.net.http/java/net/http/HttpOption.Http3DiscoveryMode.html)、[HttpClient](https://docs.oracle.com/en/java/javase/26/docs/api/java.net.http/java/net/http/HttpClient.html)、[OpenJDK jdk-26-ga HttpOption](https://github.com/openjdk/jdk/blob/jdk-26-ga/src/java.net.http/share/classes/java/net/http/HttpOption.java)。仕様・原本確認のみ、実QUIC/proxy未試験。
