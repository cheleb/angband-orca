// The test gate of angband-orca's flows (/usr/share/angband-orca/flows): runs the project's `test` commands, which
// Orca 0.2.1 reads from .orca/settings.properties but never runs itself (its review loop runs `format` and `lint`
// only), and hands a failure to the coding session to fix.
import orca.{*, given}

object TestGate:

  /** How long one test command may run. */
  val Timeout: Long = 30L * 60 * 1000

  /** How much of a failing command's output the coding agent sees: its end, where test runners report. */
  val MaxOutput = 12000

  /** The project's test commands; a flow that gates on them refuses to start without any. */
  def commands(using ctx: FlowContext): List[String] =
    ctx.stackSettings.test match
      case Nil =>
        throw OrcaFlowException(
          "no `test` command in .orca/settings.properties: this flow runs the tests as a gate " +
            "(add e.g. `test = sbt test`), or use the built-in flow without _tested"
        )
      case cs => cs

  /** Each test command, through `bash -c` in the work tree: the failures, each as its command, exit code and the
    * end of its output. Empty when every command passes.
    */
  private def runAll()(using ctx: FlowContext): List[String] =
    commands.flatMap: cmd =>
      val r = os
        .proc("bash", "-c", cmd)
        .call(cwd = ctx.workDir, check = false, mergeErrIntoOut = true, timeout = Timeout)
      Option.when(r.exitCode != 0):
        val out = r.out.text().trim
        val tail = if out.length <= MaxOutput then out else "…\n" + out.takeRight(MaxOutput)
        s"$$ $cmd   (exit ${r.exitCode})\n$tail"

  /** HEAD and the work tree's changes outside .orca/ (Orca's own run files): what a fix turn may have changed. */
  private def state()(using ctx: FlowContext): String =
    def git(args: String*) = os.proc("git" +: args).call(cwd = ctx.workDir, check = false).out.text()
    git("rev-parse", "HEAD") + git("status", "--porcelain", "--", ".", ":!.orca")

  /** Runs the tests, each run its own stage ("Tests"), and while they fail asks `session` to fix them, each turn its
    * own stage ("Fix tests"), at most `maxFixTurns` times. A turn that changes nothing ends the loop: the agent
    * declined, and asking again won't help. Returns what still fails, then the agent's last answer when it declined:
    * empty when the tests pass.
    */
  def runAndFix(session: FlowSession, maxFixTurns: Int)(using FlowContext, FlowControl): List[String] =
    def loop(turn: Int): List[String] =
      val failures = stage("Tests")(runAll())
      if failures.isEmpty || turn >= maxFixTurns then failures
      else
        val (answer, changed) = stage("Fix tests"):
          val before = state()
          val answer = session.run(
            s"""The project's tests fail. Their output:
               |
               |${failures.mkString("\n\n")}
               |
               |Fix the cause so that they pass. Change a test only if it contradicts the task; never skip, disable or
               |delete one to make it pass. If you can't, change nothing and say why.""".stripMargin
          )
          (answer, state() != before)
        if changed then loop(turn + 1)
        else failures :+ (Declined + answer)
    loop(0)

  private val Declined = "The coding agent changed nothing. Its answer:\n"

  /** Stops the flow, before any PR, when the tests still fail. Orca's terminal shows only the message's first line,
    * so it says why; the whole output and answer follow (in the run's trace).
    */
  def require(failures: List[String]): Unit =
    if failures.nonEmpty then
      val (declined, failed) = failures.partition(_.startsWith(Declined))
      val why = declined.headOption
        .map(d => s": the coding agent declined to fix them (${d.stripPrefix(Declined).linesIterator.nextOption.getOrElse("")})")
        .getOrElse(" after the fix turns")
      val first = s"${failed.size} test command(s) still fail$why; no PR opened"
      throw OrcaFlowException((first :: failures).mkString("\n\n"))
