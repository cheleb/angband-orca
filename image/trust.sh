#!/bin/sh
# The native launchers honour JAVA_TOOL_OPTIONS's trust store (Angband's 7f stage 2, decision 4). Needs the network:
# offline, a download fails on the name before TLS. Every download here fails on the certificate: given a trust store
# with no CA, a launcher that took it can trust no server. Without it, it would trust the CAs built into it.
#   docker run --rm --read-only --tmpfs /tmp --tmpfs /workspace:uid=10001,gid=10001 \
#     -e HOME=/workspace/home -v "$PWD/image/trust.sh:/trust.sh:ro" angband/orca:dev sh /trust.sh
set -u
fail=0
ok() { echo "PASS  $1"; }
ko() { echo "FAIL  $1"; fail=1; }
keytool -genkeypair -alias x -dname CN=x -keyalg EC -storetype PKCS12 -keystore /tmp/none.p12 -storepass changeit >/dev/null 2>&1
keytool -delete -alias x -keystore /tmp/none.p12 -storepass changeit >/dev/null 2>&1
none="-Djavax.net.ssl.trustStore=/tmp/none.p12 -Djavax.net.ssl.trustStoreType=PKCS12 -Djavax.net.ssl.trustStorePassword=changeit"
JAVA_TOOL_OPTIONS=$none cs fetch org.apache.commons:commons-text:1.12.0 >/tmp/trust.out 2>&1
grep -q "trustAnchors\|PKIX\|certificat" /tmp/trust.out && ok "cs uses JAVA_TOOL_OPTIONS's trust store" || ko "cs: $(tail -2 /tmp/trust.out | tr '\n' ' ')"
JAVA_TOOL_OPTIONS=$none scala-cli run --workspace /tmp/ws-trust -e 'println(1)' --dep org.apache.commons:commons-text:1.12.0 >/tmp/trust.out 2>&1
grep -q "trustAnchors\|PKIX\|certificat" /tmp/trust.out && ok "scala-cli uses JAVA_TOOL_OPTIONS's trust store" || ko "scala-cli: $(tail -2 /tmp/trust.out | tr '\n' ' ')"
exit $fail
