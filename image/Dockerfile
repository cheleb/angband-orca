# The Orca agent image (plans/01-orca-image.md): Angband's agent image contract, version 1, plus a JDK, scala-cli and
# Orca, resolved at build time so that nothing is downloaded at run time.

ARG ZULU=azul-zulu:21@sha256:a7ada469d641bc4ecc38783c5fba3914ed40632267609b7f1b73176a2e787e4a
# Only to install claude with npm (it needs Node 22 or later): the image gets the native binary alone.
ARG NODE=node:22-trixie-slim@sha256:f0960f8dc047f358e3fb428f36ccba21732194fa5f0cac849f401e63e62fb9e6

FROM ${NODE} AS claude-build
# renovate: datasource=npm depName=@anthropic-ai/claude-code
ARG CLAUDE_CODE_VERSION=2.1.332
RUN npm install -g --no-fund --no-audit "@anthropic-ai/claude-code@${CLAUDE_CODE_VERSION}"

FROM ${ZULU}
ARG TARGETARCH
# renovate: datasource=github-releases depName=cli/cli extractVersion=^v(?<version>.+)$
ARG GH_VERSION=2.106.1
# renovate: datasource=github-releases depName=VirtusLab/scala-cli extractVersion=^v(?<version>.+)$
ARG SCALA_CLI_VERSION=1.19.0
# GitHub's digests of the release's launchers: update them with the version.
ARG SCALA_CLI_SHA256_AMD64=a1abc4164543937b9eb98b640983d4d3084aee989ffa03286a926b1a2fe14254
ARG SCALA_CLI_SHA256_ARM64=dda8a8a277e202cea7a44d0bbb272c0bf67619c94e1c983359e9f244ea0d9e15
# renovate: datasource=maven depName=org.virtuslab:orca-shell_3
ARG ORCA_VERSION=0.2.1

# The contract layer, as Angband's images/agent, except the user's home: /workspace/home, Angband's HOME for agents
# (the workspace volume). scala-cli (a native binary) and the JVM take the home from /etc/passwd, not from $HOME.
# procps for /usr/bin/kill: Orca interrupts its agent CLIs with `kill -INT <pid>` when a turn settles, a program the
# JVM starts (a shell's builtin doesn't count). The rest: gh from GitHub's apt repository (its key kept in the repo,
# fingerprint 7F38BBB59D064DBCB3D84D725612B36462313325), user 10001, the contract file.
COPY github-cli.asc /etc/apt/keyrings/github-cli.asc
RUN set -eu; \
    apt-get update; \
    apt-get install -y --no-install-recommends ca-certificates curl git ripgrep procps; \
    echo "deb [signed-by=/etc/apt/keyrings/github-cli.asc] https://cli.github.com/packages stable main" \
      > /etc/apt/sources.list.d/github-cli.list; \
    apt-get update; \
    apt-get install -y --no-install-recommends "gh=${GH_VERSION}"; \
    rm /etc/apt/sources.list.d/github-cli.list; \
    case "$TARGETARCH" in \
      amd64) arch=x86_64 sum=$SCALA_CLI_SHA256_AMD64 ;; \
      arm64) arch=aarch64 sum=$SCALA_CLI_SHA256_ARM64 ;; \
      *) echo "unsupported architecture $TARGETARCH" >&2; exit 1 ;; \
    esac; \
    curl -fsSL -o /tmp/scala-cli.gz "https://github.com/VirtusLab/scala-cli/releases/download/v${SCALA_CLI_VERSION}/scala-cli-${arch}-pc-linux.gz"; \
    echo "$sum  /tmp/scala-cli.gz" | sha256sum -c -; \
    mkdir -p /opt/scala-cli; \
    gunzip -c /tmp/scala-cli.gz > /opt/scala-cli/scala-cli; \
    chmod 755 /opt/scala-cli/scala-cli; \
    rm /tmp/scala-cli.gz; \
    rm -rf /var/lib/apt/lists/*; \
    groupadd -g 10001 agent; \
    useradd -u 10001 -g 10001 -M -d /workspace/home -s /bin/sh agent; \
    mkdir -p /usr/share/angband; \
    echo 1 > /usr/share/angband/contract
COPY --from=claude-build /usr/local/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe /usr/local/bin/claude
COPY --chmod=755 scala-cli orca /usr/local/bin/
LABEL io.angband.contract="1"
ENV ORCA_VERSION=${ORCA_VERSION} COURSIER_CACHE=/opt/orca/coursier \
    CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC=1 DISABLE_AUTOUPDATER=1 USE_BUILTIN_RIPGREP=0
# Everything Orca and its built-in flows need, resolved now into COURSIER_CACHE (read-only at run time): the shell;
# every built-in flow compiled, as Orca's shell does (--dep pins the orca library); and a script with a built-in
# flow's own `//> using` lines, run once (what running a flow needs beyond compiling it). The flows, from the shell's
# jar, stay in /usr/share/orca for the smoke tests.
# scala-cli runs here without its offline wrapper (/opt/scala-cli/scala-cli), the only time it may download.
RUN set -eu; \
    export HOME=/tmp/warm; mkdir -p /tmp/warm; cd /tmp/warm; \
    /opt/scala-cli/scala-cli run --server=false --jvm system --quiet --verbose --workspace /tmp/warm/ws \
      --dep "org.virtuslab::orca-shell:${ORCA_VERSION}" --main-class orca.shell.Main -- --version; \
    jar=$(find "$COURSIER_CACHE" -name "orca-shell_3-${ORCA_VERSION}.jar"); \
    mkdir -p /usr/share/orca && cd /usr/share/orca && "$JAVA_HOME/bin/jar" xf "$jar" orca/shell/flows; \
    mv orca/shell/flows builtin-flows && rm -rf orca && cd /tmp/warm; \
    for f in /usr/share/orca/builtin-flows/*.sc; do \
      /opt/scala-cli/scala-cli compile --server=false --jvm system --quiet --verbose --workspace /tmp/warm/ws \
        --dep "org.virtuslab::orca:${ORCA_VERSION}" "$f"; \
    done; \
    { grep '^//> using' /usr/share/orca/builtin-flows/quick.sc; echo 'println(classOf[orca.FlowContext].getName)'; } > run.sc; \
    /opt/scala-cli/scala-cli run --server=false --jvm system --quiet --verbose --workspace /tmp/warm/ws \
      --dep "org.virtuslab::orca:${ORCA_VERSION}" run.sc; \
    rm -rf /tmp/warm; \
    chmod -R a+rX /opt/orca
# Only now, with everything downloaded: no system CA bundle (clients trust only the CA the pod mounts, through the
# environment), and an empty Java trust store, so a JVM that loses JAVA_TOOL_OPTIONS fails instead of trusting the
# public CAs (decision 3). keytool can't create an empty store: one with a throwaway key, whose entry is then deleted.
RUN set -eu; \
    dpkg --purge ca-certificates; \
    test ! -e /etc/ssl/certs/ca-certificates.crt; \
    store=$(readlink -f "$JAVA_HOME/lib/security/cacerts"); \
    keytool -genkeypair -alias x -dname CN=x -keyalg EC -storetype PKCS12 -keystore /tmp/empty -storepass changeit 2>/dev/null; \
    keytool -delete -alias x -keystore /tmp/empty -storepass changeit; \
    mv /tmp/empty "$store"; chmod 644 "$store"; \
    test "$(keytool -list -cacerts -storepass changeit | grep -c trustedCertEntry)" = 0
USER 10001
WORKDIR /workspace
CMD ["sleep", "infinity"]
