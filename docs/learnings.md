# Lessons

What building the Orca image taught, in the style of Angband's `docs/learnings.md`.

## Step 1: the image

- **A native binary's home comes from `/etc/passwd`, not `$HOME`.** scala-cli (GraalVM) and the JVM's `user.home` read the user's entry. Angband sets `HOME=/workspace/home`, so the image's user has that home in `/etc/passwd` too; with `/home/agent`, read-only at run time, scala-cli failed before doing anything.
- **Wrap the tool the application spawns, not only the application.** Orca's shell starts `scala-cli run <flow>` itself, from `PATH`; options given to the `orca` launcher never reach it.
- **`--offline` is a scala-cli power option.** Power mode can come from its settings, but scala-cli refuses a settings directory it doesn't own with mode 700, so a shared read-only file can't hold it: the wrapper passes `--power` and suppresses the experimental warning.
- **A read-only coursier cache works.** The worry was lock files next to the cache; offline, with the cache read-only and owned by root, nothing was written there.
- **Warm from the real thing.** Compiling the built-in flows extracted from the shell's jar, and running a script with one flow's `//> using` lines, follows Orca's versions with no edit; a hand-written header would go stale.
- **Make the smoke test fail once.** With an empty cache, every flow fails to resolve: the test does exercise the offline cache.

## Step 3: the real run

- **A shell builtin isn't a program.** `command -v kill` answered `kill` (the shell's builtin), but Orca starts `kill -INT <pid>` from the JVM after every agent turn, which needs `/usr/bin/kill`. The first real run failed on the first turn; Debian's slim bases have no `procps`. The smoke tests now check the file.
- **A token can only do what its App was granted.** The first complete run pushed its branch and failed at `gh pr create` (`Resource not accessible by integration`): Angband's read-write token had `contents: write` only. The App, its installation and Angband's catalog each need the new permission, in that order; the catalog first makes GitHub refuse every token for that secret.
- **Native binaries don't read `JAVA_TOOL_OPTIONS`.** The scala-cli launcher is a GraalVM native image: the variable reaches the JVMs it starts, not the binary itself, which does the downloading. Offline that doesn't matter; online, it fails TLS against Angband's CA unless the wrapper passes `-Djavax.net.ssl.trustStore=…` on its command line. `angband check`'s `trust: java` probe runs a real JVM, so it doesn't see this.
- **The control showed something other than planned.** Decision 5 expected the online run to try Maven Central and be refused. By the time of the run, Angband's gateway served Maven Central through its artifact cache (7f): the online download, once trusted, worked and was cached. The proof that the image connects nowhere is the offline run: a missing library fails at once, with no request in angband-authz's log.
- **Orca commits its settings file.** A repository's first run writes `.orca/settings.properties` and commits it with the change, so the first PR has one file more than asked for.
- **Worktrees need nothing from Angband.** They live under the workspace (`.orca/worktrees/`), use the same `.git`, the same injected token and the same proxy: two flows at once in one agent each opened their PR.

## Angband's 7f stage 2: builds through the cache

- **A coursier cache is a Maven repository.** Its `https/repo1.maven.org/maven2/` is laid out like the server, so the image's read-only cache works as a `file:` repository listed first in `COURSIER_REPOSITORIES`. Orca and every built-in flow resolve from it with no network, and coursier reads it in place: nothing is copied into `HOME`'s cache. Without that variable, the same run with no network fails.
- **Native launchers trust the CAs built into them.** A GraalVM native binary carries the JDK's CAs from its build, so an empty Java trust store in the image changes nothing for it, and a public download works with no option at all. That hides a missing option on a laptop; behind Angband's gateway, it fails. The test is the reverse: given a trust store with no CA, a launcher that took it fails on the certificate.
- **Each native launcher takes Java options its own way.** scala-cli takes `-D…` before its command; cs takes `-J-D…` there, and prints its usage for a bare `-D`. Each was checked against a trust store with no CA.
- **Offline, a trust test proves nothing.** With no network, the name lookup fails before TLS starts, so that check needs the network (`make trust`), apart from the offline smoke tests.
- **`--quiet` hides scala-cli's resolution errors.** A failed download printed nothing at all with it.
- **An sbt 2 runner builds sbt 1 projects.** The runner script reads the project's `project/build.properties` and downloads that version on first use: an sbt 1.11 project built and tested with the 2.1 runner. A small project with cats and munit left 248 MB in `HOME`.
- **"Downloads nothing" isn't "connects nowhere".** With everything in the image's repository, scala-cli still asked Maven Central for `maven-metadata.xml`: to warn about newer versions of the pinned `orca` and `orca-shell` (turned off with `--suppress-outdated-dependency-warning`), and for Scala's latest version (`scala3-library_3`), which stays. coursier keeps that answer 24 hours per `HOME`; on Angband the cache serves it.

## Flows that run the tests

- **Orca's settings name a `test` command its flows never run.** `reviewAndFixLoop` and `reviewThenFix` read `format` and `lint` only. `test` is a hint in `reproduceBug`'s prompt, and its design record says so: it's "exposed for flows to use in their own verification stages". A test run in a PR's log may be the coding agent's own choice, not a gate: check Orca's trace (`orca.proc - exec`) for what Orca itself ran.
- **Putting the tests in `lint` works, but bends the gate.** Orca intends lint to be cheap, and its output goes through an LLM summary. A flow of our own that runs `stackSettings.test` keeps each setting meaning what it says.
- **A flow has no public way to report a step** (`ctx.emit` is private to Orca), but stages are shown and committed. A stage per test run and per fix turn makes the gate visible in the log and in git.
- **An agent told when it may change a test will decline otherwise, and say so.** Given a deliberately wrong test unrelated to its task, the agent changed nothing and explained why, naming the commit that broke it. Asking again only repeated that: six identical turns. A fix turn that changes nothing (HEAD and the work tree outside `.orca/`) now ends the loop.
- **Orca's terminal shows only the first line of a failure.** The rest is in the run's trace. The first line has to say why.
- **Orca's "incompatible version" question after a failure is a false alarm in 0.2.1.** Its compile check passes `--java-prop` to `scala-cli compile`, which refuses it, so every failed flow gets it, built-in ones included.
- **`COPY --chmod` on a directory sets the directory's mode too.** With 644 it can't be entered: copy directories without it.
- **A `-` in a script's name makes a Scala warning** (`quick$minustested_sc`): scala-cli turns the file name into an object name. The flows use `_`.
