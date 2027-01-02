# angband-harnesses

[Angband Synth](https://github.com/cheleb/angband-synth)'s agent images: one per harness, following Angband's agent
image contract, version 2 ([guide page 10](https://github.com/cheleb/angband-synth/blob/master/docs/guide/10-agent-images.md)).
Apache-2.0. It was `angband-orca` until 2026-12-28.

| Image | What it has | Published |
|-------|-------------|-----------|
| `angband-agent-base` | Debian 13 and the contract: user 10001, `git`, `gh`, `curl`, `jq`, `ripgrep` | `ghcr.io/cheleb/angband-agent-base` |
| `angband-agent-claude` | the base, and Claude Code | no: built where it's used |
| `angband-agent-antigravity` | the base, and Antigravity CLI (`agy`) | no |
| `angband-agent-orca-base` | the same contract on Azul's JDK 21 image, with [Orca](#orca), `sbt`, `scala-cli` and `cs` | `ghcr.io/cheleb/angband-agent-orca-base` |
| `angband-agent-claude-orca` | the Orca base, and Claude Code | no |
| `angband-agent-antigravity-orca` | the Orca base, and Antigravity CLI: [Orca's flows run `agy`](#orcas-agent-is-the-images-harness) | no |

```sh
make images          # the bases and the harnesses' images, for this machine's architecture
make smoke-images    # their smoke tests: no network, a read-only root, a fresh HOME, user 10001
```

**The harness goes last** ([the plan](https://github.com/cheleb/angband-synth/blob/master/plans/agent-images.md)). A recipe
in `harnesses/` starts with `FROM base`, and [`docker-bake.hcl`](docker-bake.hcl) says which base that is: a new version
of a harness changes one layer, and the same recipe goes on any base.

**An image with a harness is never published:** that would be redistributing someone else's program. CI builds them on both
architectures, runs their smoke tests, and pushes the bases only.

**Two bases, one contract:** both run [`contract/install.sh`](contract/install.sh), and the smoke tests fail if their Debian
releases differ.

**Each harness says it's there:** an entry in `/usr/share/angband/harnesses/`, its name linked to its program, and the same as a
label (`io.angband.harness.antigravity="agy"`). Angband refuses to start an agent on an image without its profile's harness, and
`angband open` runs that entry. It needs an Angband from 2026-12-30 or later: an older one refuses version 2.

**Adding a harness:** `harnesses/<name>/` with a `Dockerfile` that adds that entry and label, a `smoke.sh` and, if its first run asks questions, a
`wrapper.sh`; an `orca.properties` that makes it Orca's agent; a target per base in `docker-bake.hcl`; a `smoke-<name>` for
each in the `Makefile`. Its hosts and credentials are Angband's, never listed here.

**Versions** are `ARG`s, bumped by Renovate. Parent images are pinned by digest. `agy`'s two checksums are in its recipe too:
a version bump must update them, or the build stops.

## `agy`

- **Its key** is `GEMINI_API_KEY`. The wrapper sets `modelProvider` in `~/.gemini/antigravity-cli/settings.json`: without it,
  `agy` ignores the key and waits for a Google sign-in.
- **Its model** is *Gemini 3.6 Flash (Low)* in a new HOME, because `agy`'s own default, Gemini 4 Neon, refuses every request on a
  free key. With a paid key, choose another with `/model` (kept) or `--model` (one run); `agy models` lists them.
- **Its first interactive start** shows Google's terms and asks whether Google may use your interactions (unticked). The
  image doesn't answer for you. `agy -p` doesn't ask.
- **An organization's Gemini** (Vertex AI): with `GOOGLE_CLOUD_PROJECT` and no key, the wrapper sends `agy` there instead. The
  Google credentials file it uses has a key made when the image is built, which opens nothing: Angband's gateway answers `agy`'s token
  request. The model is `agy`'s own default, or yours.

# Orca

An agent image with [Orca](https://github.com/VirtusLab/orca) (VirtusLab's deterministic workflows for coding agents).
Its base is `orca/`; the harness goes on top, as on the other base. Until 2026-12-28 it was one image,
`angband/orca:dev`, built from `image/`: the plan's step 5 moves Angband's `orca` profile off it.

**Status:** plan 1 done (2026-12-07, [`plans/01-orca-image.md`](plans/01-orca-image.md)): the image builds for
amd64 and arm64 and passes its smoke tests offline in CI. On Angband (OrbStack), Orca's flows open PRs, one at a
time or several at once in worktrees, reaching only Anthropic and GitHub. Angband's 7f stage 2 (done 2026-12-07,
[its plan](https://github.com/cheleb/angband-synth/blob/master/plans/phase-7f-stage-2.md)) added `sbt` and `cs`,
builds that download their dependencies through Angband's artifact cache, and flows that run the project's tests as a
gate.

## Orca's image

```sh
docker buildx bake --load claude-orca    # angband-agent-claude-orca:dev, for this machine's architecture
make smoke-claude-orca                   # its smoke tests
make images trust                        # the native launchers take their trust store from JAVA_TOOL_OPTIONS (needs the network)
```

| What | How |
|------|-----|
| Base | `azul-zulu:21` (JDK 21, Debian 13), pinned by digest |
| Angband's contract | user 10001, `sh`, `git`, `gh`, `curl`, `jq`, `ripgrep`, `/usr/share/angband/contract` (`1`) and the label `io.angband.contract` |
| Trust | no system CA bundle and an **empty Java trust store**. Angband's pods name the CA through the environment: `SSL_CERT_FILE` and the rest, and for Java, `JAVA_TOOL_OPTIONS` naming `/etc/angband/ca.p12` |
| Home | `/workspace/home` in `/etc/passwd` too: scala-cli (a native binary) and the JVM take the home from there, not from `$HOME` |
| Orca | `orca-shell` at a pinned version (`ORCA_VERSION`). `/usr/local/bin/orca` runs it with `scala-cli`, as Orca's own shim does, but never `latest.release` |
| Build tools | `scala-cli`, `sbt` (its runner script; each project's `project/build.properties` picks the sbt version, downloaded on first use) and `cs` (coursier's CLI). Maven through a project's own `mvnw`. No Gradle: its wrapper and plugins come from hosts Angband doesn't cache |
| The image's repository | everything Orca and its built-in flows need is resolved at build time into `/opt/orca/coursier`, read-only at run time. `COURSIER_REPOSITORIES` lists it (`file:`) before Maven Central, so they resolve from it with no download. coursier's cache is its default, in `HOME`: a `file:` repository is read in place, never copied there |
| Native launchers | `scala-cli` and `cs` are GraalVM native binaries: they ignore `JAVA_TOOL_OPTIONS` and trust the CAs built into them. Their wrappers in `/usr/local/bin` pass its `-D` options on (`/usr/local/lib/orca-trust-props`), as `-D…` for scala-cli and `-J-D…` for cs. `sbt` starts a JVM, which reads the variable itself |
| scala-cli's wrapper | also adds `--jvm system --server=false` to every build, including the `scala-cli run <flow>` Orca's shell starts for each flow |

**A run's stages, for Angband to draw:** when stderr isn't a terminal, as in a labelled run, `orca run` also writes a line there each
time a stage starts or ends (`/usr/local/lib/orca-steps`), from Orca's [event log](https://github.com/VirtusLab/orca/blob/v0.2.3/adr/0025-run-event-log.md):

```
::angband-step {"at":"2027-01-02T19:30:39.9Z","state":"running","path":[{"name":"Implement","n":1},{"name":"Review","n":2}]}
```

`state` is `running`, `done`, `failed` or `replayed` (done by an earlier attempt). Nothing else of the log is copied, prompts included.
Any flow has them, yours too. They are for display only: the agent runs as the same user, and could write such a line.

**A flow of your own** may pin another Scala version or add dependencies: what isn't in the image's repository is
downloaded from Maven Central, through Angband's gateway and cache.

**Disk:** a Scala build fills `HOME` with several hundred MB (coursier's cache, sbt's boot and its own cache):
248 MB for a small sbt project with cats and munit. Angband's `orca` profile gives the workspace 10 Gi.

**Versions** are `ARG`s in `orca/Dockerfile`, bumped by Renovate. The scala-cli, cs and sbt downloads are checked
against GitHub's SHA-256 digests, which a version bump must update too.

## Running it on Angband

**The cluster's side** (once, by its admin):
- **The image:** `angband-agent-claude-orca`, built on the cluster's node (OrbStack: the local Docker): it has a harness, so
  it isn't published.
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

## Orca's agent is the image's harness

Orca's default agent is `claude`. A harness that isn't `claude` brings an `orca.properties`, and the `orca` wrapper copies it to
`~/.config/orca/settings.properties` when HOME has none. On `angband-agent-antigravity-orca`, planning, coding and review are
`antigravity`, which Orca runs as `agy` with stream-json.

- **The model** is Orca's own for `agy`, `gemini-4-hydrogen`, and `gemini-4-hydrogen-low` for small tasks (commit messages, choosing
  the reviewers). Google's free tier has both. The model in `agy`'s settings doesn't count here: Orca passes its own.
- **Another model or effort:** `codingAgent = antigravity:gemini-4-carbon-high`, or `antigravity@high`, in that file or in the
  project's `.orca/settings.properties`, which wins. The small tasks' model is fixed in Orca.
- **A project whose `.orca/settings.properties` names an agent** (`codingAgent = claude`) needs that agent's image: a run on another
  one stops at the first call. Leave the agents out of the project's file, and each profile uses its own.

## Flows that run the tests: `quick_tested`, `implement_tested`

**Orca 0.2.3's built-in flows never run a project's tests.** Their review loop runs the `format` and `lint`
commands of `.orca/settings.properties`; the `test` command is only a hint in a prompt (`reproduceBug`). The coding
agent may run the tests on its own, but nothing requires it.

The image adds two flows that do, by name:

```sh
angband exec <agent> -- orca run quick_tested "<task>"        # quick.sc, with the tests as a gate
angband exec <agent> -- orca run implement_tested "<task>"    # implement.sc, the same, for each task and at the end
```

- **The tests run before the review**, so the reviewers see code whose tests pass, **and after it**, since its fixes
  change the code. `implement_tested` also runs them after each task, before the next one builds on it.
- **On a failure,** the coding agent gets the output and fixes the cause, at most 3 times. Each test run and each fix
  turn is its own stage ("Tests", "Fix tests"), committed like Orca's own. The agent may change a test only if it
  contradicts the task. If it changes nothing, it has declined, and the loop stops at once.
- **The PR opens only if the tests pass.** Otherwise the flow stops: the first line says how many test commands fail and,
  if the agent declined, why. The whole output and answer are in the run's trace.
- **A repository without a `test` command** is refused before any work: add it to `.orca/settings.properties`
  (`test = sbt test`).

The flows are in `/usr/share/angband-orca/flows`, with their shared code in `/usr/share/angband-orca/lib`. They're
compiled when the image is built, so they download nothing. The `orca` wrapper links them into Orca's global flows
directory (`~/.config/orca/flows`, in `HOME`), which is how Orca finds them by name; a file of the same name you put
there yourself is left alone.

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

Orca, its built-in flows and their Scala compiler come from the image's repository: a built-in flow on a repository
without dependencies downloads no artifact. It still makes one lookup: coursier asks Maven Central for Scala's latest
version (`scala3-library_3`'s `maven-metadata.xml`), at most once a day per `HOME`, and Angband's cache serves it.
The same check for Orca's own modules is turned off (`--suppress-outdated-dependency-warning`). Otherwise
angband-authz sees only `api.anthropic.com`, `github.com` and `api.github.com`.

**A project's build** (`sbt test`, `scala-cli`, `cs fetch`, `./mvnw`) downloads its dependencies from Maven Central,
through the gateway: angband-authz checks the agent's grant, and angband-cache serves what any agent downloaded before,
fetching the rest once for the cluster. The `orca` profile's grant lists the cached hosts (`repo1.maven.org`,
`repo.maven.apache.org`, `repo.scala-sbt.org`).
