---
name: new-feature
description: Take a GitHub Issue for Queue from requirement to a reviewed pull request - spec, approval, plan, build, tests and security scans. Use when the user asks to start, build or pick up a feature or issue.
---

# New feature

Follows the OO Studio framework: Claude Code builds, independent tools check,
GitHub coordinates, and the user approves.

1. **Get the issue.** Ask for its number if not given, then `gh issue view <n> --comments`.
   If there is no issue, draft one from the feature template and ask before creating it.
2. **Read the context.** `CLAUDE.md`, the design, the current plan, and the code the issue touches.
3. **Analyse.** Which modules change, what existing behaviour could break, and which
   design rules apply. Note anything the issue leaves open.
4. **Spec.** Use superpowers:brainstorming to settle open questions with the user, one at a
   time. Small changes get a short spec; larger ones extend the design document.
5. **Wait for approval.** Nothing is built until the user approves the spec.
6. **Plan.** Use superpowers:writing-plans. Tests that prove permissions get `@Tag("access")`.
7. **Build.** On branch `issue-<n>-short-name`, following the plan test-first.
8. **Test.** `cd backend && ./gradlew build`, plus `npx jest` and Playwright if `client/` changed.
   Read the output; don't assume.
9. **Independent checks.** Run TestSprite if it's set up and the change has a screen.
10. **Security checks.** Betterleaks over the branch, and Semgrep if it's installed locally
    (otherwise its CI job is the check). A new public endpoint gets a ZAP run in CI.
11. **Pull request.** Ask before pushing. Then `gh pr create`, filling in every section of
    `.github/pull_request_template.md` with real results, and `Closes #<n>`.
12. **Report.** Summarise what was built, the results, and anything left for later.
    The user decides when to merge.
