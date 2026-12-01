---
series: quality
title: CI quality gates - Checkstyle, SpotBugs, JaCoCo and SonarQube Cloud (blocking)
base_branch: main
created: 2026-12-01
---

# Roadmap: CI quality gates - Checkstyle, SpotBugs, JaCoCo and SonarQube Cloud (blocking)

## Goal
Give `main` (which has no CI today) a blocking, $0 quality pipeline:
- Every push to `main` and every PR builds the app, runs the full test suite, Checkstyle (a lean "risky + messy" ruleset) and SpotBugs, and produces a JaCoCo coverage report. Any finding fails CI.
- Where the SonarQube Cloud Free plan allows it (push to `main`, PRs into `main`), a secretless (OIDC) SonarQube Cloud scan waits for the Quality Gate, and a failed gate fails CI.

Existing findings are fixed, or excluded narrowly with documented reasons where they are tool false positives, so CI is green from day one. The work ships in two trunk slices: first the local static gate with the CI build job, then the SonarQube Cloud job.

## Decisions shared by all slices
- **D1** (user decision) $0 only: Checkstyle, SpotBugs, JaCoCo (open source) and SonarQube Cloud **Free** plan, public project. No AI review in CI (it would need a paid API key).
- **D2** (user decision) Blocking from day one: any Checkstyle violation, any SpotBugs finding or a failed Sonar Quality Gate fails CI. Existing findings are fixed so CI is green.
- **D3** (user decision) Checkstyle: `maven-checkstyle-plugin` 3.6.0, `check` bound so `verify` fails on violations, test sources included, config `checkstyle.xml` at the repository root, with the lean "risky + messy" ruleset (no formatting/whitespace rules). The Checkstyle core is pinned to `com.puppycrawl.tools:checkstyle:10.26.1`, because the bundled 9.3 cannot parse Java 21 patterns (verified: it parses all sources; the baseline with test sources included is 6 violations, 5 main + 1 test). The exact rule list is in slice 01's Contracts.
- **D4** (user decision) SpotBugs: one reviewed `spotbugs-exclude.xml`, limited to EI_EXPOSE_REP / EI_EXPOSE_REP2 on Spring-injected collaborators and the JPA back-reference (exact classes listed, commented). CartView is fixed for real (`List.copyOf`).
- **D5** (user decision) SonarQube Cloud: organization `aplintell`, project key `aplintell_ecommerce-app`, secretless analysis (OIDC via `SonarSource/sonarqube-auth-action`, no `SONAR_TOKEN` secret). Automatic Analysis is **OFF** (confirmed by the user on 2026-12-01).
- **D6** (user decision) The Sonar job runs only on push to `main` and on same-repository PRs whose base is `main`, OR when the repository variable `SONAR_BRANCH_ANALYSIS == 'true'` (set by the user after OSS-plan approval). It never fails CI merely because the plan disallows a branch. Checkstyle, SpotBugs, tests and JaCoCo block on every push/PR to `main` and `feature/**`.
- **D7** (user decision) Sonar Thymeleaf false positives: literal `id` next to `th:field` inputs, plus documented `sonar.issue.ignore.multicriteria` exclusions only for rules that cannot understand Thymeleaf (PageWithoutTitleCheck, the dynamic `th:id` in `cart/view.html`, the masked CVV `Web:S6840`). Real Sonar findings are fixed: `java:S1845` and six `java:S8786` test regexes.
- **D8** (user decision) Security Hotspots: fix the cause in code first. If that is not possible or the hotspot is a false alarm, execution sets `status: blocked` and hands the hotspot keys to the user, who reviews them in the SonarQube Cloud UI. Agents never mark hotspots safe.
- **D9** (user decision) Trunk only (prp-format): each slice branches from `main` (`feature/quality-NN-<slug>`) and is a PR into `main`. A new login series will be planned on top of `main` after slice 01 (`quality-01-static-gate`) merges; its slices must pass these gates (rule 13) and CI (rule 12). Slice 02 (SonarQube Cloud) may be planned in parallel with the login series, but it executes only after slice 01 has merged.
- **A1** (assumption; was A2 before 2026-12-01) Sonar issues that fail a gate are fixed in code. New `sonar.issue.ignore` entries or new SpotBugs/Checkstyle suppressions are added only through `/prp-plan` with a D or A entry (prp-format rule 13). Impact if wrong: none (conservative).
- **D10** (user decision, 2026-12-01) Split CI so each gate is its own check row on the PR. Slice 02 replaces the single `build` job with parallel jobs `Tests and coverage` (`verify` with Checkstyle and SpotBugs skipped, uploads `jacoco.xml` for the Sonar job), `Checkstyle` (`checkstyle:check`) and `SpotBugs` (`compile spotbugs:check`). A final job keeps the name `Build and test (JDK 21)`. It `needs` all three plus the `sonar` job and runs with `if: always()`. It fails unless the three gates are `success` and `sonar` is `success` or `skipped` (amended 2026-12-01, slice 02 A4: `sonar` is skipped only when its D6 condition is false, or when tests already failed). Branch protection's required check therefore stays `Build and test (JDK 21)` and needs no change. Local `.\mvnw.cmd verify` is unchanged and still runs every gate. Skipping a gate in one job is allowed only because another job runs it; no gate may disappear (rule 13). Adds about 2 tasks to slice 02.

## Slices
| # | PRP | Ships (what a user or test can check) | Scope | ~Tasks | Depends on | Status | PR |
|---|---|---|---|---|---|---|---|
| 01 | `PRPs/quality-01-static-gate.md` | `.\mvnw.cmd verify` and CI fail on any Checkstyle or SpotBugs finding and produce `jacoco.xml`. CI (build job, exactly the Contracts text) is green on `main` | `checkstyle.xml`, `spotbugs-exclude.xml`, pom plugins (Checkstyle 3.6.0, SpotBugs 4.8.6.6, JaCoCo 0.8.16), CartView fix (TDD), `CheckoutService.placeOrder` refactor, `CheckoutFlowIntegrationTest` long-method refactor, `ci.yml` build job | 11 | - | merged | https://github.com/aplintell/ecommerce-app/pull/8 |
| 02 | `PRPs/quality-02-sonarcloud.md` | SonarQube Cloud scan with a blocking Quality Gate on push to `main` and PRs into `main`. The 27 baseline Sonar issues are closed | CI split into per-gate jobs plus the `Build and test (JDK 21)` aggregate (D10), Sonar pom properties and exclusions e1-e3, the `sonar` job (OIDC, `qualitygate.wait`, D6 condition, `needs` the tests job and reuses its `jacoco.xml`), template literal ids (TDD), `ProductSpecifications.escape` rename, linear test regexes, Sonar failure procedure | 12 | 01 | merged | https://github.com/aplintell/ecommerce-app/pull/9 |

Status: `planned` -> `draft` -> `approved` -> `in-progress` -> `done` -> `merged` (or `dropped`).

### Carried-over design for slice 02 (from `ci-quality-gates` v3, reviewed PASS on 2026-11-30)
Slice 02 may be planned in detail in parallel with the login series, against the base after slice 01 has merged. Reuse these reviewed decisions. Re-check the line numbers against the new base.
- **Sonar job** (appended to `ci.yml` after `build`, in the same style as slice 01's Contracts text: double quotes, `timeout-minutes: 20`, named steps, and **one blank line between steps** inside `steps:`): name `SonarQube Cloud analysis`, `needs: build`, `timeout-minutes: 20`, job `permissions: contents: read, id-token: write`, the `if:` expression `(github.event_name == 'push' && (github.ref == 'refs/heads/main' || vars.SONAR_BRANCH_ANALYSIS == 'true')) || (github.event_name == 'pull_request' && github.event.pull_request.head.repo.full_name == github.repository && (github.base_ref == 'main' || vars.SONAR_BRANCH_ANALYSIS == 'true'))`. Steps: "Check out" (`fetch-depth: 0`), "Set up JDK 21", "Build, test and coverage report" (`bash ./mvnw -B -ntp verify`), "Upload test reports on failure" (artifact `sonar-job-surefire-reports`), "Get SonarQube Cloud token (OIDC)" (`SonarSource/sonarqube-auth-action@v1`, no inputs: all are optional), "SonarQube Cloud scan and Quality Gate" (`bash ./mvnw -B -ntp org.sonarsource.scanner.maven:sonar-maven-plugin:sonar -Dsonar.qualitygate.wait=true -Dsonar.qualitygate.timeout=300`). Sonar Maven plugin 5.8.0.7211 (on Maven Central) is pinned in `pluginManagement`.
- **Sonar properties**: `sonar.organization=aplintell`, `sonar.projectKey=aplintell_ecommerce-app`, `sonar.host.url=https://sonarcloud.io`, `sonar.sources=pom.xml,src/main/java,src/main/resources` (never `.github`, which raises Actions hotspots), `sonar.tests=src/test/java`, `sonar.coverage.jacoco.xmlReportPaths=${project.build.directory}/site/jacoco/jacoco.xml`. Exclusions: e1 `Web:PageWithoutTitleCheck` on `src/main/resources/templates/**/*.html` (title comes from the `head` fragment), e2 `Web:InputWithoutLabelCheck` on `templates/cart/view.html` (dynamic `th:id`/`th:for`), e3 `Web:S6840` on `templates/checkout/form.html` (CVV stays masked `type=password` with `autocomplete=cc-csc`). Each has a reason comment. `sonar.qualitygate.wait` is passed only by CI.
- **Code fixes**: literal `id` on the 10 `th:field` inputs of `checkout/form.html` and on the quantity input of `products/detail.html`. Rename `ProductSpecifications.escape` to `escapeLikeTerm`. Rewrite the `java:S8786` regexes (ProductControllerTest 167/172/183/217, CheckoutFlowIntegrationTest 135/138 at 9f5fa53, application code unchanged at d108ebb) to possessive tag matches (`<a\\b([^>]*+)>Next`, then `\\bhref=\"([^\"]*+)\"`; `<input\\b[^>]*+>` plus a name filter helper).
- **Sonar failure procedure**:
  - Read the job log: `gh run view --job <id> --log`.
  - If the log reports an Automatic Analysis error, the user turns it off, then `gh run rerun <run-id> --failed`.
  - Diagnose with the read-only calls `api/qualitygates/project_status?projectKey=aplintell_ecommerce-app&pullRequest=<N>`, `api/issues/search?componentKeys=aplintell_ecommerce-app&pullRequest=<N>&resolved=false` and `api/hotspots/search?projectKey=aplintell_ecommerce-app&pullRequest=<N>`.
  - Issues -> fix in code. Hotspots -> D8. Coverage on new code below 80% -> add tests. Duplication on new code above 3% -> refactor, never exclude. Plan disallows the branch -> blocked, ask the user.
  - Keep a pre-PR step: confirm Automatic Analysis is OFF (confirmed 2026-12-01).
- **Known facts**:
  - `gh pr checks` lists both push and pull_request runs. The push run's Sonar entry shows "skipping".
  - OIDC does not work for fork or Dependabot PRs.
  - Automatic Analysis sent no project version, while the Maven scanner sends `0.0.1-SNAPSHOT`. Under a "previous version" new-code definition, the first CI analysis may move `main`'s new-code period. This affects the post-merge `main` gate check, not the PR gate.
  - CI-based analysis with bytecode may report issues on unchanged code that Automatic Analysis did not. They do not fail the new-code gate and go to a follow-up.

## Out of scope for the whole series
- AI code review in CI (D1).
- FindSecBugs or other extra SpotBugs plugins; SpotBugs effort/threshold beyond the defaults.
- Formatting/whitespace Checkstyle rules, Spotless, PMD.
- Branch protection rules (required checks) on GitHub.
- The SonarQube Cloud OSS-plan application and the `SONAR_BRANCH_ANALYSIS` variable (user actions).

## Log
- 2026-12-01: roadmap created. It replaces the standalone `PRPs/ci-quality-gates.md` (v3), which no longer fits the slice limits after the Checkstyle and TDD requirements (it would need about 16 tasks). Slice 01 drafted, slice 02 planned.
- 2026-12-01: slice 01 revised to v2 after review round 1. The roadmap now records the Checkstyle core pin 10.26.1 (D3), the login-series merge note (D9) and the blob-identical `ci.yml` check (A1).
- 2026-12-01: repository cleaned by the user. PR #7 is closed and every non-main branch is deleted. `main` is now d108ebb (only `PRPs/ecommerce-web-app.md` removed; application code is identical to 9f5fa53). The `delivery`/`integration_branch` fields are removed (prp-format "Branching: trunk only"). D9 is rewritten. A1 (merge into the login branches) and the login merge out-of-scope line are removed. Slice 01 goes first, and a new login series will be planned on top of `main` afterwards. Slice 01 is revised to v4.
- 2026-12-01: slice 01 revised to v5. The `ci.yml` Contracts text now has the blank lines between steps that the blob `50a77013...` contains. The carried-over Sonar job notes require the same blank-line style. D9 now states the timing (login after slice 01 merges; slice 02 may be planned in parallel but executes after slice 01).
- 2026-12-01: slice 01 approved by the user.
- 2026-12-01: slice 01 back to draft (v6) after a PLAN_DEFECT during execution: a 6th baseline Checkstyle violation in test code (`CheckoutFlowIntegrationTest` MethodLength). New task T1.6, re-phased to 11 tasks. D3 baseline corrected to 6.
- 2026-12-01: slice 01 v7 approved by the user; execution resumed.
- 2026-12-01: slice 01 done; draft PR #8 into main; CI green.
- 2026-12-01: D10 added (user decision): CI split into one check row per gate, with an aggregate job that keeps the required-check name. Slice 02 grows to about 12 tasks (at the limit; the planner may move the regex cleanup to a slice 03 if it overflows).
- 2026-12-01: slice 01 merged into main (PR #8, rebase merge, main at 7fd2204). Slice 02 planning started (order 1A: before login slice 01).
- 2026-12-01: slice 02 clarifications (user): secretless analysis is ON in the SonarQube Cloud organization settings (screenshot), and Automatic Analysis stays OFF at project level. Slice 02 stays one slice (~12 tasks, user chose B over a 02/03 split). Defaults taken: pin `SonarSource/sonarqube-auth-action` to the v1.2 commit SHA, Sonar Maven plugin 5.9.0.7382, the SpotBugs job runs `compile spotbugs:check` (plain `spotbugs:check` silently analyses nothing without classes).
- 2026-12-01: slice 02 drafted (v1, 12 tasks), then revised to v2 after review round 1. D10 is amended: the aggregate `Build and test (JDK 21)` now also needs the `sonar` job (`success` or `skipped`, slice 02 A4), so the Sonar gate blocks PRs into `main`. User decisions taken in the review: actionlint v1.7.12 is a local Verify command for `ci.yml` (slice 02 D11), and `main` must be green after merge, with a red first `main` Sonar run fixed forward in code (slice 02 D12).
- 2026-12-01: slice 02 v3 approved by the user (review round 2 PASS, confidence 8/10).
- 2026-12-02: slice 02 done; draft PR #9 into main; CI green (5 rows) and Sonar gate OK. Series complete once #9 merges.
- 2026-12-02: slice 02 merged (PR #9, main 3a5cc11). Post-merge check: main CI run 46711570866 all 5 jobs success; main Quality Gate OK (new coverage 100.0, duplication 0.0); main open issues 0 (the 27 baseline issues are closed); new-code definition `previous_version` (2026-11-30), read from project_status periods, which verifies A14. D12 not needed. Quality series complete.
