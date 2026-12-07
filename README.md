# angband-orca

An [Angband Synth](https://github.com/cheleb/angband-synth) agent image with [Orca](https://github.com/VirtusLab/orca)
(VirtusLab's deterministic workflows for coding agents), following Angband's agent image contract
([guide page 10](https://github.com/cheleb/angband-synth/blob/master/docs/guide/10-agent-images.md)). Apache-2.0.

**Status:** plan 1, step 1 done: the image builds and passes its smoke tests offline. Next: the `orca` profile in
Angband and a real run ([`plans/01-orca-image.md`](plans/01-orca-image.md)).

## The image

```sh
make image    # angband/orca:dev, for this machine's architecture
make smoke    # the smoke tests: no network, a read-only root, a fresh HOME, user 10001
```

| What | How |
|------|-----|
| Base | `azul-zulu:21` (JDK 21, Debian 13), pinned by digest |
| Angband's contract | user 10001, `sh`, `git`, `gh`, `curl`, `claude`, `ripgrep`, `/usr/share/angband/contract` (`1`) and the label `io.angband.contract` |
| Trust | no system CA bundle and an **empty Java trust store**. Angband's pods name the CA through the environment: `SSL_CERT_FILE` and the rest, and for Java, `JAVA_TOOL_OPTIONS` naming `/etc/angband/ca.p12` |
| Home | `/workspace/home` in `/etc/passwd` too: scala-cli (a native binary) and the JVM take the home from there, not from `$HOME` |
| Orca | `orca-shell` at a pinned version (`ORCA_VERSION`). `/usr/local/bin/orca` runs it with `scala-cli`, as Orca's own shim does, but never `latest.release` |
| Offline | everything Orca and its built-in flows need is resolved at build time into `COURSIER_CACHE=/opt/orca/coursier` (read-only at run time). `/usr/local/bin/scala-cli` adds `--offline --jvm system --server=false` to every build, including the `scala-cli run <flow>` Orca's shell starts for each flow |

**A flow of your own** that pins another Scala version, or adds a dependency, fails to resolve: nothing is downloaded
at run time. Use the built-in flows' Scala version (`/usr/share/orca/builtin-flows/*.sc`), or build an image on this
one that resolves the extra dependencies.

**Versions** are `ARG`s in `image/Dockerfile`, bumped by Renovate. scala-cli's launchers are checked against
GitHub's SHA-256 digests, which a version bump must update too.
