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
