# Review rules

How a change is reviewed. The rules apply to every agent that implements or reviews a change.
[tools/impl-review-test](../tools/impl-review-test) runs the process automatically.

## Process

1. **Regular review:** Codex reviews the change, for at most three rounds. It comes from a different
   model family than the implementer, Claude Opus. If Codex has reached its usage limit and it is
   not lifted within 30 minutes, Claude Fable takes over the regular review.
2. **Security review:** Afterwards Claude Fable reviews the resulting state for security only, for
   at most two rounds.
3. **Final review:** If the security review led to new commits, Codex reviews these commits in a
   single round, with the same substitute as in the regular review. The implementer answers the
   findings once. Fixes are not reviewed again but listed in the report. Rejected blocking findings
   are open and decided by the developer.

In the first two reviews, a round starts with a review. The implementer then answers every open
finding, and the next round checks the answers. Such a review ends as soon as no blocking finding is
open, or with the review in the last round. Findings that are still open then are decided by the
developer. Open findings of the regular review do not prevent the security review.

A user story is ticked off only after all reviews have ended without open blocking findings. That a
story is not ticked off yet is therefore not a finding. If the developer has decided on the findings
that remained open, the developer ticks it off.

## Severity

- **must-change** (blocking): wrong behaviour, a violated requirement or acceptance criterion, a
  security problem, a missing test that the Definition of Done demands.
- **should-change** (blocking): a real disadvantage that is worth fixing now, for example code that
  is hard to maintain or a violated convention.
- **nice-to-have** (not blocking): everything else. The implementer may leave it as it is.

## Rules for reviewers

- Review the commits of the change, and the surrounding code as far as it is needed to judge them.
  The task, the plan and the answers of the developer in the plan define what was asked for.
- Check against the documents listed in [CONTRIBUTING.md](../CONTRIBUTING.md#documents) and the
  [Definition of Done](../CONTRIBUTING.md#definition-of-done). The point "Review" of the Definition
  of Done is fulfilled by this process and is not a finding.
- Check whether the tests would fail if the behaviour were wrong. Pay special attention to existing
  tests that were changed or removed.
- Check the assumptions of the implementer. A wrong assumption is a finding.
- Report only problems that you can substantiate: location, what happens, and in which situation.
  Try it out if in doubt. No praise, no summaries of the code.
- The system is deliberately minimal. Do not ask for features, abstractions or safeguards that
  neither the documents nor the task demand.
- Do not change anything, neither code nor commits. Report findings only.
- From the second round on:
  - Decide on every earlier finding: resolved or still open. Accept a rejection if its reason is
    sound. If you maintain the finding, respond to the reason.
  - Report new findings only if a fix caused them or if they are must-change.

## Additional rules for the security review

- The threats and the measures against them are listed in
  [architecture, section 8.6](architecture.md#86-sicherheit), the permissions in
  [requirements, section 2.2](requirements.md#22-rechte). Check whether the change implements them
  and whether it opens a new way around them.
- Describe for each finding who could exploit it and how. Without a realistic attack it is at most
  nice-to-have.
- Report only security problems. That includes the protection of personal data.

## Rules for the implementer

- Check every finding before you act on it. The reviewer can be wrong.
- Fix a justified finding, or reject it with a reason that the reviewer can verify. Do not make a
  change that you consider wrong only to end the discussion.
- Bugs get a test first that fails without the fix.
- Fix the cause, also in other places with the same problem, but do not extend the task.
- Commit fixes as new commits. Do not rewrite commits that have been reviewed.

## Questions during the implementation

All questions are asked while planning. If a new one comes up later, the implementer chooses the
simplest solution that is consistent with the documents and reports it as an assumption. It stops
only if the documents contradict each other in a way that affects the result, if something external
is missing, or if a step is reserved for the developer.
