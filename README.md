# angband-orca

An [Angband Synth](https://github.com/cheleb/angband-synth) agent image with [Orca](https://github.com/VirtusLab/orca)
(VirtusLab's deterministic workflows for coding agents), following Angband's agent image contract
([guide page 10](https://github.com/cheleb/angband-synth/blob/master/docs/guide/10-agent-images.md)). Apache-2.0.

**Status:** plan 1 done (2026-12-07, [`plans/01-orca-image.md`](plans/01-orca-image.md)): the image builds for
amd64 and arm64 and passes its smoke tests offline in CI. On Angband (OrbStack), Orca's flows open PRs, one at a
time or several at once in worktrees, reaching only Anthropic and GitHub.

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

## Running it on Angband

**The cluster's side** (once, by its admin):
- **The image:** `make image` on the cluster's node (OrbStack: the local Docker). It isn't published yet.
- **A profile naming it** in the chart's values, `agents.profiles.orca`: the image, and the grant of the profile
  `repo-rw` (a GitHub App token scoped to the repository, plus federated Anthropic). Angband's OrbStack values have one
  (angband-synth#50).
- **The App's permissions:** Orca's flows end by opening a PR, so the token needs `pull_requests: write` as well as
  `contents: write`. Without it, the branch is pushed but `gh pr create` fails with `Resource not accessible by
  integration`. Granting it takes three steps, in order: the App, its installation, then Angband's catalog
  ([Angband's cheatsheet](https://github.com/cheleb/angband-synth/blob/master/docs/cheatsheet.md), "Give the GitHub
  App a new permission").

**The user's side:**

```sh
angband up <owner/repo> --profile orca --ttl 4h
angband check <agent>                 # the contract, and every client's trust (curl, git, gh, java)
angband exec <agent> -- orca run quick.sc "<the task>"
angband logs <agent>                  # what the agent reached: api.anthropic.com, github.com, api.github.com
```

The built-in flows (`orca list`) run as they are. A run ends with a PR, written and reviewed by `claude`, and its
cost. Use `exec -T` to pipe a prompt (`… -- orca run review.sc < diff`).

**`.orca/settings.properties`:** a repository's first run writes it, from the stack Orca detects (format, lint and
test commands), and commits it with the PR. Review it: it's the repository's own settings, which later runs read.

## Several tasks at once: worktrees

`orca run --worktree` runs a flow in a second checkout, `.orca/worktrees/<key>`, on its own branch; the main checkout
stays untouched. Several runs can share one agent, each in its own worktree (checked: two at once, two PRs).

**The limit:** worktrees separate the work, not the trust. They share `.git` (its hooks and config), the home and the
tools, so a task can plant a hook that the next one runs. Tasks that mustn't trust each other need separate agents.

**Cleaning up:** Orca never removes a worktree or its branch.

```sh
angband exec <agent> -- git worktree list
angband exec <agent> -- git worktree remove .orca/worktrees/<key>
angband exec <agent> -- git branch -D <its branch>     # -D: it was merged on GitHub, not here
angband exec <agent> -- git worktree prune             # after removing a directory by hand
```

Or, when the agent is done with: `angband down <agent>` removes the workspace with everything in it.

## Network

The image downloads nothing at run time: Orca, its built-in flows and their Scala compiler are in the image, and
`scala-cli` runs `--offline`. During a flow, angband-authz sees only `api.anthropic.com`, `github.com` and
`api.github.com`.

**A flow that needs a library not in the image** fails ("not found" in `/opt/orca/coursier`), without trying the
network. Downloading through Angband's artifact cache is its plan 7f stage 2. One thing to know for it: the native
`scala-cli` ignores `JAVA_TOOL_OPTIONS`, so the wrapper will have to pass Angband's trust store itself
(`-Djavax.net.ssl.trustStore=/etc/angband/ca.p12 -Djavax.net.ssl.trustStoreType=PKCS12`). Passed by hand, the download
works and goes through the cache.
