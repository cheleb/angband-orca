// quick.sc with the tests as a gate: implement a task directly (no plan), run the tests, review, run the tests again,
// then open a PR, only if they pass. The tests are the project's `test` commands (.orca/settings.properties), which
// Orca's built-in flows never run.
//> using scala 3.9.0
//> using dep "org.virtuslab::orca:0.2.1"
//> using jvm 21
//> using file /usr/share/angband-orca/lib/TestGate.scala

/** For small, well-scoped changes whose tests must pass:
  *
  * ```bash
  * orca run quick_tested.sc "Add Stats.median"
  * ```
  */

import orca.{*, given}

flow(OrcaArgs(args)):
  TestGate.commands // no test command: stop now, not after the work
  val (openFindings, failures) = stage("Implement"):
    val session = codingAgent.session("implementer", seed = userPrompt)
    session.run("Implement the task from the seed prompt above.")
    // Before the review, so the reviewers see code whose tests pass (or the flow stops here); after it, since its
    // fixes change the code.
    TestGate.require(TestGate.runAndFix(session, maxFixTurns = 3))
    val open = reviewAndFixLoop(
      coderSession = session,
      reviewers = allReviewers(reviewAgent),
      task = Task(Title(userPrompt), ""),
      maxFixTurns = 3
    )
    (open, TestGate.runAndFix(session, maxFixTurns = 3))
  TestGate.require(failures)

  openPrIfGitHub(
    summarisingAgent = codingAgent,
    openFindings = openFindings
  )
