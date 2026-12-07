#!/bin/sh
# The image's smoke tests (plans/01-orca-image.md, decision 9). Run with no network, a read-only root filesystem and
# a fresh HOME, as Angband runs agents:
#   docker run --rm --network none --read-only --tmpfs /tmp --tmpfs /workspace:uid=10001,gid=10001 \
#     -e HOME=/workspace/home -v "$PWD/image/smoke.sh:/smoke.sh:ro" angband/orca:dev sh /smoke.sh
set -u
fail=0
ok() { echo "PASS  $1"; }
ko() { echo "FAIL  $1"; fail=1; }
check() { name=$1; shift; if "$@" >/tmp/smoke.out 2>&1; then ok "$name"; else ko "$name: $(tail -3 /tmp/smoke.out | tr '\n' ' ')"; fi; }

[ "$(id -u):$(id -g)" = 10001:10001 ] && ok "user 10001" || ko "user $(id -u):$(id -g)"
[ "$(cat /usr/share/angband/contract)" = 1 ] && ok "contract 1" || ko "contract file"
[ ! -e /etc/ssl/certs/ca-certificates.crt ] && ok "no system CA bundle" || ko "a system CA bundle"
n=$(keytool -list -cacerts -storepass changeit 2>/dev/null | grep -c trustedCertEntry)
[ "$n" = 0 ] && ok "an empty Java trust store" || ko "the Java trust store holds $n CAs"
[ "$(getent passwd 10001 | cut -d: -f6)" = /workspace/home ] && ok "home /workspace/home" || ko "home $(getent passwd 10001)"
for t in sh mkdir sleep git gh claude rg java scala-cli cs sbt orca; do command -v "$t" >/dev/null || ko "missing $t"; done
[ -x /usr/bin/kill ] && ok "/usr/bin/kill (Orca interrupts its agents with it)" || ko "no /usr/bin/kill"
check "git --version" git --version
check "gh --version" gh --version
check "claude --version" claude --version
check "cs version" cs version
check "sbt --script-version" sbt --script-version
[ "$COURSIER_REPOSITORIES" = "file:///opt/orca/coursier/https/repo1.maven.org/maven2|central" ] \
  && ok "COURSIER_REPOSITORIES: the image's repository, then Maven Central" || ko "COURSIER_REPOSITORIES=$COURSIER_REPOSITORIES"
# The native launchers' wrappers pass JAVA_TOOL_OPTIONS's -D options on, and nothing else.
props=$(JAVA_TOOL_OPTIONS='-Xmx1g -Da=1 -Db=x' sh -c '. /usr/local/lib/orca-trust-props; echo $props')
[ "$props" = "-Da=1 -Db=x" ] && ok "trust-props keeps the -D options" || ko "trust-props: '$props'"
[ "$(orca --version 2>/dev/null)" = "$ORCA_VERSION" ] && ok "orca --version: $ORCA_VERSION" || ko "orca --version: $(orca --version 2>&1 | tail -2)"
for f in /usr/share/orca/builtin-flows/*.sc /usr/share/angband-orca/flows/*.sc; do
  check "compile $(basename "$f"), no network" scala-cli compile --quiet --verbose --workspace /tmp/ws --dep "org.virtuslab::orca:$ORCA_VERSION" "$f"
done
# angband-orca's flows run by name: the orca wrapper linked them into Orca's global flows directory.
for n in quick_tested implement_tested; do
  orca view "$n" 2>/dev/null | grep -q "TestGate" && ok "orca resolves $n by name" || ko "orca view $n: $(orca view "$n" 2>&1 | tail -2 | tr '\n' ' ')"
done
# Orca and its flows came from the image's repository: nothing downloaded, nothing copied into coursier's cache.
n=$(find "$HOME/.cache/coursier" -name '*.jar' 2>/dev/null | wc -l)
[ "$n" -eq 0 ] && ok "no jar in HOME's coursier cache" || ko "$n jars in HOME's coursier cache"
# Nothing written outside HOME and /tmp (the root filesystem is read-only anyway when run as above).
exit $fail
