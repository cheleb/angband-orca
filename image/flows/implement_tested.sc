// implement.sc with the tests as a gate: plan the prompt into tasks; each task is implemented, its tests run and
// fixed, then reviewed once; a final review loop checks the whole change, the tests run again, and the PR opens only
// if they pass. The tests are the project's `test` commands (.orca/settings.properties), which Orca's built-in flows
// never run.
//> using scala 3.9.0
//> using dep "org.virtuslab::orca:0.2.1"
//> using jvm 21
//> using file /usr/share/angband-orca/lib/TestGate.scala

/** For a feature or change that needs a plan, and whose tests must pass:
  *
  * ```bash
  * orca run implement_tested.sc "Add a statistics module with mean, median and mode"
  * ```
  */

import orca.{*, given}

flow(OrcaArgs(args)):
  TestGate.commands // no test command: stop now, not after the plan
  val plan = stage("Plan"):
    Plan.autonomous.from(userPrompt, planningAgent).value

  val taskOpenFindings =
    for task <- plan.tasks yield
      stage(s"Task: ${task.title}"):
        val session = codingAgent.session("implementer", seed = plan.brief)
        session.run(task.description)
        TestGate.require(TestGate.runAndFix(session, maxFixTurns = 3)) // the next tasks build on this one
        reviewThenFix(
          coderSession = session,
          reviewers = allReviewers(reviewAgent),
          task = task
        )

  // Nothing reviews after this loop, so it gets more fix turns; the tests run after it, and gate the PR.
  val (openFindings, failures) = stage("Final review"):
    val finalFixer = codingAgent.session("final-fixer", seed = plan.brief)
    val open = reviewAndFixLoop(
      coderSession = finalFixer,
      reviewers = allReviewers(reviewAgent),
      task = Task(Title("The whole planned change"), plan.brief),
      diff = ReviewDiff.WholeRun,
      maxFixTurns = 5,
      priorOpenFindings = taskOpenFindings.flatMap(_.findings)
    )
    (open, TestGate.runAndFix(finalFixer, maxFixTurns = 3))
  TestGate.require(failures)

  openPrIfGitHub(
    summarisingAgent = codingAgent,
    openFindings = openFindings
  )
