# Plan 1: the Orca agent image

**Status: decided (2026-12-05): every proposal accepted.** The first plan of `angband-orca`. It follows Angband Synth's
[phase 7 plan](https://github.com/cheleb/angband-synth/blob/master/plans/phase-7-next.md): Angband stays generic,
and Orca is an agent image that follows the
[agent image contract](https://github.com/cheleb/angband-synth/blob/master/docs/guide/10-agent-images.md).

## Goal

An image that runs as an Angband long-lived agent and runs Orca flows through the egress gateway:

```
angband up <owner/repo> --profile orca
angband exec <agent> -- orca run implement.sc "<task>"                # one task
angband exec <agent> -- orca run --worktree implement.sc "<task>"     # several at once, one worktree each
```

The image must pass `angband check`, run Orca **offline** (nothing downloaded at run time), and send only `claude`,
`gh` and `git` traffic out through the gateway. Short-lived runs (Angband's 7b) are postponed. A person drives Orca in
a long-lived agent.

## What exists (checked 2026-12-05)

- **Angband's contract, version 1:**
  - user 10001;
  - `sh`, `mkdir`, `sleep`, `git`;
  - nothing writable outside `/workspace` (`HOME=/workspace/home`) and `/tmp`;
  - every HTTPS client trusting the mounted CA through the environment;
  - placeholders in headers;
  - `/usr/share/angband/contract` (`1`) and the label `io.angband.contract`.

  `angband up` reads the file; `angband check` tests the rules. Angband's own image (`images/agent`, Debian trixie
  slim) is the model to copy: `gh` from GitHub's apt repository with its key in the repo, `claude`'s native binary
  from a `node:22` build stage, and **no system CA bundle**.
- **Orca 0.2.1** (Apache-2.0, `org.virtuslab::orca-shell:0.2.1` on Maven Central): Scala 3 flows run with
  `scala-cli` on JVM 21.
  - **It calls `claude`** as `claude --print --input-format stream-json --output-format stream-json --verbose …`, with
    `--permission-mode bypassPermissions` for coding turns and a `--tools` allowlist for read-only ones (from its
    source, `ClaudeArgs.scala`). `claude` inherits the environment, so the profile's `ANTHROPIC_AUTH_TOKEN`
    placeholder reaches it.
  - **It owns git:** it commits each stage, pushes, and opens the PR with `gh`.
  - **Settings:** `.orca/settings.properties` in the repository (committed: the stack's commands, which harness plays
    which role), and `~/.config/orca/settings.properties` (harness keys only).
  - **State:** `.orca/runs/` (committed), `.orca/cache/` and `.orca/worktrees/` (local).
- **Worktrees:** `orca run --worktree` runs a task in `.orca/worktrees/<key>` on the branch `orca-worktree-<key>`. It
  is opt-in per run. **Orca never removes them**: that's `git worktree remove`, then `git branch -d`.
- **`azul-zulu:21`**, the Docker official image (`azul/zulu-openjdk-debian` is deprecated): Debian 13 trixie, amd64
  and arm64, JDK 21.0.13, running as root by default.
- **`scala-cli` 1.19.0:** native launchers for Linux x86_64 and aarch64 on GitHub releases; `--jvm system` uses the
  installed JDK; `--offline` uses the local cache only.

## Decisions

| # | Question | Proposed |
|---|----------|----------|
| 1 | **The base** | `azul-zulu:21` (JDK, not JRE: `scala-cli` compiles the flows), pinned by digest. It's the same Debian release as Angband's image, so the contract layer installs the same way. |
| 2 | **The contract layer** | Copied from Angband's `images/agent` (no image dependency between the repositories, phase 7 decision 5): user 10001, `git`, `gh` (GitHub's apt repository, key in the repo), `curl`, `claude` (native binary from a `node:22` stage), `ripgrep`, the contract file and label, and **no system CA bundle**. |
| 3 | **Java's own trust store** | **Emptied.** The JDK ships its own `cacerts`, with the public CAs, and ignores `SSL_CERT_FILE`, so it would break the contract's trust rule unnoticed (`angband check` doesn't probe Java). An empty trust store makes any Java connection fail. If decision 5's check shows that Orca needs one, that's the open start-up hook in Angband's plan 7a, settled then. |
| 4 | **Orca, pinned and offline** | `orca-shell` at a pinned version (0.2.1), and everything its built-in flows need (the Scala compiler, `org.virtuslab::orca`), **resolved at build time** into a cache inside the image (`COURSIER_CACHE` under `/opt`), not in `HOME`, which is the workspace volume at run time. `/usr/local/bin/orca` is a wrapper: `scala-cli` with `--jvm system`, `--offline`, the pinned dependency and `--server=false` (no Bloop compile server to download and keep running). No `install.sh` and no "latest" launcher: a run must not change because Orca released. Renovate bumps the version. |
| 5 | **Proof that the JVM connects nowhere** | During a real flow on OrbStack, angband-authz's log and the gateway's access log show only `claude`, `gh` and `git` hosts, with 0 denies. **The control:** the same run without `--offline` is seen trying Maven Central, which the gateway doesn't serve. In CI, `orca --version` and a flow's compilation run with `docker run --network none`. |
| 6 | **Settings** | The **repository's `.orca/settings.properties`** is the source of truth: committed and reviewed with the code. The image ships no Orca settings. The global file under `HOME` holds the harness keys if a repository needs them. Since `HOME` is on the workspace volume, it survives restarts. |
| 7 | **Worktrees** | **Recommended for concurrent tasks** in one agent: `orca run --worktree`. Each task gets its own working tree and branch. They share `.git` (hooks, config), `HOME` and the tools, so worktrees separate the work, not the trust: a task can still plant a hook that the next one runs. Documented as a limitation. Whether Angband should neutralise hooks for every agent (`core.hooksPath` set through the pod's environment, which beats repository config) is a question for Angband, raised there. Cleaning up finished worktrees: a documented command (`git worktree list`, `git worktree remove`, `git branch -d`), not automated. |
| 8 | **Where the image comes from** | Built locally for now (`make image`, `angband/orca:dev`), as Angband's image is. Not published until the `claude` redistribution question is answered (Angband's phase 6, decision 9). Angband's OrbStack values gain a profile **`orca`** naming this image, with `repo-rw`'s grant. That's a small PR in angband-synth. |
| 9 | **Testing** | **CI:** build for amd64 and arm64 on native runners, then smoke tests with no network (`orca --version`, compiling a built-in flow, the contract file, user 10001, no CA bundle, an empty Java trust store). **On OrbStack, by hand at first:** `angband up --profile orca`, `angband check`, then `orca run implement.sc` on a small task in a test repository, ending with a PR, and the logs of decision 5. The `angband` CLI is installed at a pinned commit (`go install …/cmd/angband@<commit>`) until angband-synth tags releases. |
| 10 | **License** | **Apache-2.0**, like Angband Synth and Orca. |

## Steps

1. **The image:** the Dockerfile (decisions 1–4), `make image`, and CI's multi-arch build with the offline smoke tests.
   Check first that `scala-cli` and coursier work on a read-only root filesystem with a read-only cache: they may try to
   write lock files next to the cache. If they do, the cache is copied to `/tmp` or the workspace on first use, and the
   plan says so.
2. **The profile in Angband:** the `orca` profile in angband-synth's OrbStack values (a PR there).
3. **The real run:** `angband check`, then a flow on a test repository through `angband exec`, ending with a PR.
   Then decision 5's logs and their control, and `--worktree` with two tasks at once.
4. **Docs:** the README (how to build, the profile, how to run a flow, worktrees and their limit, cleanup), and the
   lessons, in the style of Angband's `docs/learnings.md`.

## As built

**Step 1 (2026-12-07):**
- **The JVM's trust comes from Angband** (angband-synth#49): trust-manager writes the agents' CA as PKCS12 too
  (`/etc/angband/ca.p12`), and agent pods set `JAVA_TOOL_OPTIONS` naming it. Decision 3's empty trust store stays: a
  JVM that loses the variable fails closed. No start-up hook was needed.
- **The user's home is `/workspace/home` in `/etc/passwd`.** scala-cli, a native binary, and the JVM's `user.home`
  ignore `$HOME`: with `/home/agent` (read-only at run time) scala-cli failed at once.
- **The read-only cache works as is.** No lock file is written next to it: offline, with a read-only root, a fresh
  HOME and user 10001, Orca starts and every built-in flow compiles. scala-cli unpacks a few hundred KB of its own
  under HOME.
- **`scala-cli` on `PATH` is a wrapper too**, not only `orca`: Orca's shell starts `scala-cli run <flow>` (and
  `scala-cli compile` for its fallback probe) for every flow. The wrapper adds `--power --offline
  --suppress-experimental-feature-warning --jvm system --server=false`. `--offline` is a power-mode option, and
  scala-cli refuses a settings directory it doesn't own with mode 700, so power mode can't come from a shared file.
- **The warm-up uses Orca's own flows:** the built-in flows are extracted from the `orca-shell` jar and compiled, and
  a script with one flow's `//> using` lines is run, so a new Orca version needs no edit here.
- **The smoke tests** (`image/smoke.sh`, `make smoke`): 14 checks. The control: with an empty coursier cache, Orca and
  every flow fail to resolve offline.
- **Size:** 1.22 GB (the JDK, `claude`, two Scala compilers: the shell's 3.10.1 and the flows' 3.9.0).

**Step 2 (2026-12-07):** the `orca` profile in Angband's OrbStack values (angband-synth#50), with `repo-rw`'s grant.

**Step 3 (2026-12-07), on OrbStack, the flow `quick.sc` on `AngbandSpike/angband-spike`:**
- **`angband check` passes** every rule, `trust: java` included.
- **Run 1 failed on its first agent turn:** Orca interrupts the agent CLI with `kill -INT` from the JVM, and the image
  had only the shell's builtin. Fixed by `procps` (#3), with a smoke check (15 checks now).
- **Run 2 pushed its branch but couldn't open the PR:** the App token had `contents: write` only. The App, its
  installation and Angband's catalog gained `pull_requests: write` (angband-synth#54 documents the steps, #55 the
  catalog).
- **Run 3 opened its PR,** and so did a `--worktree` run, then two `--worktree` runs at once: four PRs (115–118). Each
  run cost about $0.28 (`claude` Opus to code, Opus and Haiku to review).
- **Decision 5:** angband-authz saw only `api.anthropic.com`, `github.com` and `api.github.com` in every run, with 0
  denies. **The control differed from the plan:** Angband's gateway now serves Maven Central through its artifact
  cache (7f), so an online download isn't refused. Instead, offline, a library missing from the image fails at once with
  no request; online, the native `scala-cli` fails TLS (it ignores `JAVA_TOOL_OPTIONS`) until the trust store is passed
  on its command line, and then downloads through the cache. That's for 7f stage 2, not this image.
- **Decision 7's limit stands:** worktrees share `.git` and its hooks.

**Step 4 (2026-12-07):** the README (running it on Angband, worktrees and their limit, cleanup, the network) and the
lessons.

## Done when

- [x] The image builds for amd64 and arm64; the offline smoke tests pass in CI.
- [x] `angband check` passes on an agent running it.
- [x] A flow run through `angband exec` opens a PR on a test repository, with 0 denies, and the JVM connects nowhere
      (decision 5, with its control: see step 3).
- [x] Two tasks run at once in one agent with `--worktree`.
