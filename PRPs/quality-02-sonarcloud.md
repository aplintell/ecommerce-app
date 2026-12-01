---
name: quality-02-sonarcloud
title: SonarQube Cloud gate - per-gate CI jobs, secretless Sonar scan with a blocking Quality Gate, and the Sonar baseline fixes
type: task
status: done
target: other
base_branch: main
base_commit: 7fd22048066d027bf1d8bc6d0189c9a74416dd3f
branch: feature/quality-02-sonarcloud
created: 2026-12-01
confidence: 8
series: quality
slice: 02/02
depends_on: quality-01-static-gate
---

# PRP: SonarQube Cloud gate - per-gate CI jobs, secretless Sonar scan with a blocking Quality Gate, and the Sonar baseline fixes

## Goal
Finish the $0 blocking quality pipeline that slice 01 started.

1. **CI split (roadmap D10).** The single `build` job in `.github/workflows/ci.yml` becomes four parallel or chained jobs, each its own check row on the PR:
   - `Tests and coverage`: tests and the JaCoCo report;
   - `Checkstyle`;
   - `SpotBugs`;
   - `SonarQube Cloud analysis`.
   A fifth job keeps the name `Build and test (JDK 21)`. It is the aggregate: it fails unless every gate passed. Branch protection's required check name therefore does not change.
2. **SonarQube Cloud scan.** The Sonar job runs secretless (OIDC through `SonarSource/sonarqube-auth-action`, no `SONAR_TOKEN` secret) on push to `main` and on same-repository PRs into `main`. It reuses the tests job's `jacoco.xml` and waits for the Quality Gate. A failed gate fails the Sonar row and the aggregate.
3. **Sonar baseline (27 issues).** It is cleared so that the gate is green:
   - 11 template inputs get a literal `id` (TDD);
   - three documented exclusions (e1-e3) cover rules that cannot read Thymeleaf;
   - `ProductSpecifications.escape` is renamed (`java:S1845`);
   - six test regexes are rewritten to linear forms (`java:S8786`).

Local `.\mvnw.cmd verify` is unchanged and still runs every gate.

## User stories
- As the maintainer, I want each quality gate (tests, Checkstyle, SpotBugs, SonarQube Cloud) to be its own check row on a PR, so that I see at a glance which gate failed.
- As the maintainer, I want a failed SonarQube Cloud Quality Gate to fail CI on PRs into `main`, so that code-quality problems cannot be merged.
- As the maintainer, I want all of this to cost $0 and need no secrets.

## Acceptance criteria
- **AC1** Given `templates/checkout/form.html` and `templates/products/detail.html`, then every visible `th:field` input carries a literal `id` equal to its field name, and a `<label for="<field>">` exists for it. That is 10 inputs in the checkout form (`fullName`, `email`, `addressLine1`, `addressLine2`, `city`, `postalCode`, `country`, `cardholderName`, `expiryMonth`, `expiryYear`) and `quantity` on the detail page. No template under `templates/` has a visible (non-`hidden`) `th:field` input without a literal `id`.
- **AC2** Given the rendered pages, then every label still points to exactly one element:
  - `GET /checkout` with a non-empty cart: each of the 12 `for` values (the 10 above plus `cardNumber` and `cvv`) matches exactly one rendered ` id="<value>"`;
  - `GET /products/{id}`: `for="quantity"` matches exactly one ` id="quantity"`;
  - `GET /cart` with one line: `for="qty-<productId>"` matches exactly one ` id="qty-<productId>"`.
  There are no duplicate ids, and the rendered `name` attributes are unchanged.
- **AC3** Given `ProductSpecifications`, then the package-private method `escape(String)` is renamed to `escapeLikeTerm(String)`. Its body, its comment and its only caller `matches` are otherwise unchanged, and no member named `escape` remains (`java:S1845`). Search behaviour is unchanged: `ProductRepositoryTest` and `ProductControllerTest` pass with the same test counts before and after.
- **AC4** Given the six `java:S8786` regexes, then each is replaced by the possessive-quantifier helpers in Contracts:
  - `ProductControllerTest.java:167`, `:172`, `:183` and `:217`;
  - `CheckoutFlowIntegrationTest.java:136` and `:139`.
  No `[^>]*href` or `[^>]*name=\"(quantity|cardNumber|cvv)\"` pattern remains in those two files. The rewritten tests assert the same things: the link exists and its href contains the same substrings; the input exists and contains or lacks the same attributes. `ProductControllerTest` (22), `CheckoutFlowIntegrationTest` (14) and `CheckoutGatewayErrorIntegrationTest` (1) pass before and after. `CheckoutFlowIntegrationTest.java` stays at or under 500 lines (Checkstyle `FileLength`).
- **AC5** Given `pom.xml`, then:
  - `<properties>` contains exactly the Sonar properties and the three `sonar.issue.ignore.multicriteria` entries e1-e3 from Contracts, each exclusion with a reason comment;
  - `sonar-maven-plugin` is pinned to `5.9.0.7382` in `<build><pluginManagement>`;
  - there is no `<sonar.qualitygate.wait>` element in the pom. The string appears only in the D3 comment, and CI passes it with `-D`;
  - the existing JaCoCo, Checkstyle and SpotBugs configuration is unchanged.
- **AC6** Given this slice's code, when `.\mvnw.cmd -B -ntp clean verify` runs, then:
  - all tests pass: the 224 baseline tests plus this slice's new tests (at least 230), with 0 failures and 0 errors;
  - Checkstyle prints `You have 0 Checkstyle violations.`;
  - SpotBugs prints `BugInstance size is 0`;
  - `target/site/jacoco/jacoco.xml` exists;
  - the build ends with BUILD SUCCESS.
  Local `verify` still runs every gate.
- **AC7** Given `.github/workflows/ci.yml` as committed (LF line endings, exactly one trailing LF), then it is byte-identical to the Contracts text, which is authoritative. Execution records its blob SHA in the Execution log. In particular:
  - triggers, `permissions: contents: read` and the concurrency group are unchanged from slice 01;
  - jobs `tests` (`Tests and coverage`), `checkstyle` (`Checkstyle`) and `spotbugs` (`SpotBugs`) run in parallel;
  - `sonar` (`SonarQube Cloud analysis`) `needs: tests` and has the D6 condition plus the Dependabot exclusion;
  - `gate` (`Build and test (JDK 21)`) is the only job with that name. It has `needs: [tests, checkstyle, spotbugs, sonar]` and `if: always()`, and it exits non-zero unless `tests`, `checkstyle` and `spotbugs` are `success` and `sonar` is `success` or `skipped`. The local logic check in Commands gives exit 0 only for the two accepted combinations.
- **AC8** Given a throwaway draft PR from `feature/quality-02-negative-check` into this slice's branch, carrying one planted Checkstyle violation (`import java.util.*;` in `EcommerceApplication.java`), then `gh pr checks` shows:
  - `Checkstyle` failing;
  - `Build and test (JDK 21)` failing;
  - `Tests and coverage` and `SpotBugs` passing;
  - `SonarQube Cloud analysis` as `skipping`, which is how `gh pr checks` prints a skipped job (the base is not `main`).
  The throwaway PR is then closed and its branch deleted. Nothing is pushed to `main`.
- **AC9** Given the PR diff, then:
  - it adds no secret and no `secrets.` reference;
  - it adds no paid service;
  - `ci.yml` uses only `actions/checkout`, `actions/setup-java`, `actions/upload-artifact`, `actions/download-artifact` and `SonarSource/sonarqube-auth-action`, each pinned to a full commit SHA with a version comment;
  - only the `sonar` job gets `id-token: write` (together with `contents: read`).
- **AC10** Given this PR (same repository, base `main`), then the SonarQube Cloud Quality Gate for the PR analysis passes:
  - `api/qualitygates/project_status?projectKey=aplintell_ecommerce-app&pullRequest=<N>` returns `"status":"OK"`;
  - `api/issues/search?componentKeys=aplintell_ecommerce-app&pullRequest=<N>&resolved=false` returns `"total":0`;
  - `api/hotspots/search?projectKey=aplintell_ecommerce-app&pullRequest=<N>&status=TO_REVIEW` returns a paging total of 0. Otherwise D6 (roadmap D8) applies: fix the cause in code, or set `status: blocked` and hand the hotspot keys to the user.
- **AC11** The CI check is green on this PR. `gh pr checks <PR>` lists, for the pull_request run, `Tests and coverage`, `Checkstyle`, `SpotBugs`, `SonarQube Cloud analysis` and `Build and test (JDK 21)`, and all five pass. If any other row is listed (for example a push run, or a SonarQube Cloud app check), none of them fails.

## Out of scope
- No later slices: this is the last slice of the `quality` series (02/02).
- `[^>]*` regexes that the baseline did not flag:
  - `ProductControllerTest.java:86`, `:90`, `:109`, `:215`, `:220`, `:231`;
  - `CheckoutFlowIntegrationTest.java:260`, `:261`, `:282`.
  They are unchanged lines, so they cannot fail the new-code gate. If Sonar reports them on `main`, they go to a follow-up (user chose one slice, so this lowest-value cleanup is left out).
- Issues that only the CI-based (bytecode) analysis reports on unchanged code (roadmap "Known facts"). They go to a follow-up PRP.
- A `maven` ecosystem in `.github/dependabot.yml`.
- Everything in the roadmap's "Out of scope for the whole series":
  - AI review;
  - FindSecBugs;
  - formatting rules, Spotless, PMD;
  - branch protection;
  - the OSS-plan application and the `SONAR_BRANCH_ANALYSIS` variable (user actions).
- Any login-series work.

## Decisions and assumptions
- **D1** (user decision, roadmap D1) $0 only. SonarQube Cloud Free plan, public project, free GitHub Actions. No AI review.
- **D2** (user decision, roadmap D2) Blocking. A failed Quality Gate fails CI ("quality check failed must force the ci failed too").
- **D3** (user decision, roadmap D5 and the 2026-12-01 clarifications) SonarQube Cloud:
  - organization `aplintell`, project key `aplintell_ecommerce-app`;
  - secretless analysis (OIDC), no `SONAR_TOKEN` secret ("I skip the secret setup");
  - "Enable secretless analysis for GitHub Actions" is ON in the organization settings;
  - Automatic Analysis is OFF at project level.
- **D4** (user decision, roadmap D6) The Sonar job runs only on push to `main`, and on same-repository PRs whose base is `main`, OR when `vars.SONAR_BRANCH_ANALYSIS == 'true'`. It never fails CI merely because the plan disallows a branch.
- **D5** (user decision, roadmap D7) Thymeleaf false positives are handled two ways:
  - literal `id`s on the `th:field` inputs;
  - documented exclusions only for rules that cannot read Thymeleaf: e1 `Web:PageWithoutTitleCheck` (title from the `head` fragment), e2 `Web:InputWithoutLabelCheck` on `cart/view.html` (dynamic `th:id`/`th:for`), e3 `Web:S6840` on `checkout/form.html` (CVV stays masked `type="password"` with `autocomplete="cc-csc"`).
  Real findings are fixed: `java:S1845` and the six `java:S8786` regexes.
- **D6** (user decision, roadmap D8) Security Hotspots: fix the cause in code first. If that is impossible or the hotspot is a false alarm, execution sets `status: blocked` and hands the hotspot keys to the user. Agents never mark hotspots safe.
- **D7** (user decision, roadmap D9 and prp-format trunk only) The branch is `feature/quality-02-sonarcloud`, created from `main` (7fd2204, slice 01 merged), with the PR into `main`.
- **D8** (user decision, roadmap D10) The CI is split into per-gate jobs plus the aggregate `Build and test (JDK 21)` (`if: always()`, fails unless every gate succeeded). Skipping a gate in one job is allowed only because another job runs it.
- **D9** (user decision, 2026-12-01) This is one slice with at most 12 tasks. The lowest-value item (extra regex cleanup beyond the six flagged lines) goes to Out of scope.
- **D10** (prp-format rule 4) TDD:
  - The template-id change gets a RED task (T1.0). The literal `id` is a source-level property that Sonar reads, so the RED tests read the template sources (A7).
  - The `escapeLikeTerm` rename (T1.3) and the regex rewrites (T1.4, T1.5) are pure refactors without new behaviour. Their RED equivalent is "the same test classes pass with the same counts before and after", recorded in the Execution log.
  - `pom.xml` and `ci.yml` are config without RED tasks. They are proven by commands, the local aggregate-logic check, the negative CI check (AC8) and the PR's CI run.
- **A1** (assumption, user-accepted default) `SonarSource/sonarqube-auth-action` is pinned to the v1.2 commit `b372e2c2930aadfcc4f4399446da1e12772709ad` with a `# v1.2` comment, consistent with slice 01 review fix R1 (all actions SHA-pinned). `actions/download-artifact` is pinned to v4.3.0 `d3f86a106a0bac45b974a628896c90dbdf5c8093`, the pair of the already pinned `upload-artifact` v4.6.2. Impact if wrong: a wrong SHA fails the job at "Set up job". Fix the SHA from the action's release page.
- **A2** (assumption, user-accepted default) The Sonar Maven plugin is `5.9.0.7382` (latest on Maven Central; supersedes 5.8.0.7211 in the roadmap's carried-over design). It is pinned in `pluginManagement` and invoked as `org.sonarsource.scanner.maven:sonar-maven-plugin:sonar`. Impact if wrong: CI fails at plugin resolution. Pin the previous version through `/prp-plan`.
- **A3** (assumption, user-accepted default plus a guard) Each job runs its own gate command:
  - SpotBugs: `compile spotbugs:check`. Plain `spotbugs:check` without `target/classes` silently analyses nothing, which the research verified.
  - Checkstyle: `checkstyle:check`. It needs no compile, which the research verified.
  The Checkstyle and SpotBugs steps also `grep -F` their success line (`You have 0 Checkstyle violations.`, `BugInstance size is 0`) under `shell: bash`, so a silent no-op fails the row. `shell: bash` runs with `-eo pipefail`, so the Maven exit code survives the `tee`. Impact if wrong: if a success string changes, the row fails visibly. Adjust the grep through `/prp-plan`.
- **A4** (assumption, orchestrator recommendation) The aggregate also `needs` `sonar`, so the Sonar gate blocks PRs into `main`. `tests`, `checkstyle` and `spotbugs` must be `success`. `sonar` may be `success` or `skipped`, and accepting `skipped` is safe:
  - `sonar` has an implicit `success()` on its `needs: tests`. When `tests` succeeded and the D4 condition holds, it runs and ends in `success`, `failure` or `cancelled`.
  - It is `skipped` only when its condition is false (feature-base PR, fork, Dependabot, non-main push) or when `tests` did not succeed. In the second case the aggregate already fails on `tests`.
  Impact if wrong: none known. A stricter rule would turn every legitimately skipped run red.
- **A5** (assumption) The Sonar job also skips Dependabot PRs (`github.actor != 'dependabot[bot]'`), and the D4 condition skips fork PRs, because neither gets an OIDC `id-token`. Their PRs pass the aggregate without Sonar, and the next push to `main` analyses the merged code. Impact if wrong: if Dependabot could use OIDC, its PRs simply miss a Sonar scan.
- **A6** (assumption) The Sonar job does not re-run tests. It downloads the tests job's `jacoco.xml` artifact (`jacoco-report`) into `target/site/jacoco/` and runs `test-compile`, so that `sonar.java.binaries`/`sonar.java.test.binaries` exist. Then it fetches the token and scans in a separate Maven invocation (the token lives 30 min, so it is fetched right before the scan). Impact if wrong: if coverage shows 0% on the PR, the new-code coverage condition fails. Diagnose with the failure procedure, and do not exclude coverage.
- **A7** (assumption, Thymeleaf behaviour) For `input` elements, `th:field` already renders `id="<field>"` when no `id` is written. With a literal `id`, Thymeleaf keeps the literal value. The rendered HTML is therefore unchanged, and the literal `id` only matters to static analysers (Sonar reads the source template). This is why T1.0's RED tests read template sources and T3.1 proves the rendered output has no duplicate ids. Impact if wrong: a duplicate or missing rendered id fails T3.1's tests, and the fix is in the template.
- **A8** (assumption, roadmap carried-over design, reviewed PASS 2026-11-30) Possessive tag matches (`<a\b([^>]*+)>text`, `\bhref="([^"]*+)"`, `<input\b[^>]*+>` plus a name filter) satisfy `java:S8786`. Impact if wrong: the PR gate reports them as new issues. Fix in code per the failure procedure (for example, `indexOf`-based extraction).
- **A9** (removed in v2, replaced by D11.)
- **A10** (assumption) The negative CI check (AC8) runs on a throwaway draft PR into the slice branch, not into `main`. Its base matches `feature/**`, so CI runs with Sonar skipped. Nothing touches `main`, and SonarQube Cloud gets no extra analysis. Impact if wrong: if CI does not trigger, document the local negative check (T3.2) and record the gap in the Execution log.
- **A11** (assumption) The project is public (D1), so the read-only `api/qualitygates`, `api/issues` and `api/hotspots` calls work without a token. Impact if wrong: read the same values from the PR page in the SonarQube Cloud UI (manual evidence) and record them.
- **A12** (assumption, SonarQube Cloud GitHub Actions docs) The Maven scanner detects the pull-request context (key, branch, base) from the GitHub Actions environment, so no `sonar.pullrequest.*` parameters are passed. Impact if wrong: the PR is analysed as a branch, so `project_status?pullRequest=<N>` returns no data. Follow the failure procedure ("plan disallows the branch -> blocked, ask the user").
- **A13** (roadmap A1) No new `sonar.issue.ignore`, Checkstyle or SpotBugs suppression may be added during execution beyond e1-e3. Any other finding is fixed in code, or goes back through `/prp-plan`.
- **D11** (user decision 1A, review round 1) Rule 13 for the workflow file: actionlint v1.7.12 is the static check for `.github/workflows/ci.yml`. It runs locally as a Verify command (Commands row `actionlint`) in Phase 2 and Phase 3, and the validator reruns it. It is not added to CI and needs no extra task.
  - It is downloaded to a tool directory outside the repository and its sha256 is verified before use.
  - Baseline on `main` 7fd2204 (verified by the orchestrator, 2026-12-01): `actionlint -no-color .github/workflows/ci.yml` -> exit 0, no output.
- **D12** (user decision 2A, review round 1) `main` must be green after merge. If the first push run on `main` after the merge fails `SonarQube Cloud analysis` (or the `main` Quality Gate is not `OK`), `main` is never left red silently. Instead:
  - open a fix-forward PR from `main` that fixes the reported issues in code: TDD where testable, the static checks (rule 13), and the CI gate (rule 12);
  - this includes issues on old code that count as new because of the new-code period (A14);
  - never add exclusions or suppressions (A13), and never change the Sonar new-code setting;
  - if the fix-forward would exceed the prp-format slice limits, set `status: blocked` and ask the user.
- **A14** (assumption) The project's new-code definition is "previous version" (the SonarQube Cloud default), recorded read-only in T3.3. The Maven scanner sends version `0.0.1-SNAPSHOT`, while Automatic Analysis sent none, so the first CI analysis of `main` may treat older code as new. Impact if wrong:
  - if the definition is "number of days" or "reference branch", the first `main` gate only sees genuinely new code and nothing changes;
  - if it is "previous version" and old issues count as new, the `main` gate may fail after merge, and D12 applies (fix forward in code).
- **A15** (assumption, review round 1) setup-java's Maven cache (`cache: maven`) is enabled only in the `tests` job. setup-java saves the cache once per key (a hash of `pom.xml`). Whichever job finishes first would save it, and the short Checkstyle or SpotBugs jobs would store a partial repository that the full `verify` would then miss on every later run. `checkstyle`, `spotbugs` and `sonar` therefore start cold and download their plugins (free minutes on a public repository). Impact if wrong: those three jobs are slower by their dependency download time; correctness is unaffected.

## Context
### Stack
- Spring Boot parent 4.1.2 (`pom.xml:5-10`), Java 21 (`pom.xml:30`). The pom has no `pluginManagement` today. Its properties are at `pom.xml:29-35`, and the plugins (Boot, JaCoCo, Checkstyle with the core pin, SpotBugs) at `pom.xml:109-181`. The pom is indented with tabs.
- Maven wrapper: `mvnw.cmd` on Windows. CI uses `bash ./mvnw`.
- Tests: JUnit 5, AssertJ, MockMvc. 224 tests at base, with 0 Checkstyle violations and 0 SpotBugs findings (slice 01 Execution log). Run them on JDK 21 and always with `clean`.
- Thymeleaf templates live in `src/main/resources/templates/`. Every page uses `<head th:replace="~{fragments/layout :: head('X')}">`, including `error/404.html:3` and `error/error.html:3`. The only `<title>` is in `fragments/layout.html:6`.
- CI: `.github/workflows/ci.yml` (41 lines, one `build` job named `Build and test (JDK 21)`; blob `4a3165be7b102798d282631909bb49050989d84f`). `.github/dependabot.yml` covers only github-actions, weekly, and ignores semver-major.

### Patterns to follow
- `.github/workflows/ci.yml:1-41`: the style for every job: double-quoted `"21"`, `timeout-minutes`, named steps, one blank line between steps, action pins as `@<sha> # vX.Y.Z`, and the `upload-artifact` block.
- `src/test/java/com/example/ecommerce/cart/CartTest.java:1-23`: plain unit-test style (no Spring context, AssertJ) for `TemplateFieldIdsTest`.
- `src/test/java/com/example/ecommerce/checkout/CheckoutFlowIntegrationTest.java:49-53` (class annotations), `:75-79` (`SeedData.idOf` in `setUp`), `:83-89` (`addToCart` with session and `csrf()`), `:126-128` (`body`) and `:151-154` (`GET /checkout` -> `checkout/form`): the MockMvc style for `RenderedFieldIdsTest`.
- `src/test/java/com/example/ecommerce/catalog/ProductControllerTest.java:34-37` (`body` helper) and `:260-268` (private static helper style).
- `src/main/resources/templates/checkout/form.html:82`: the target shape of an input with a literal `id` (`id="cardNumber"`).

### Contracts

**Template literal ids (T1.1, T1.2).** Insert `id="<field>"` directly after `type="..."` in each tag. Change nothing else in the tag; `th:field` stays.

| File | Line | Field | Label line |
|---|---|---|---|
| `templates/checkout/form.html` | 46 | `fullName` | 45 |
| | 50 | `email` | 49 |
| | 54 | `addressLine1` | 53 |
| | 58 | `addressLine2` | 57 |
| | 62 | `city` | 61 |
| | 66 | `postalCode` | 65 |
| | 70 | `country` | 69 |
| | 78 | `cardholderName` | 77 |
| | 88 | `expiryMonth` | 87 |
| | 94 | `expiryYear` | 93 |
| `templates/products/detail.html` | 24 | `quantity` | 23 |

Example: `<input type="text" id="fullName" th:field="*{fullName}" autocomplete="name" maxlength="100">`. Leave these untouched:
- the hidden `productId` input (`detail.html:22`);
- `cardNumber` (`form.html:82`) and `cvv` (`form.html:100`), which already have literal ids;
- `cart/view.html` (e2).

**Style rules for both new test classes (AC10: 0 new Sonar issues).**
- The classes and test methods are package-private: `class TemplateFieldIdsTest`, `class RenderedFieldIdsTest`, `void ...()`.
- Consecutive AssertJ assertions on the same subject are chained into one `assertThat(...)` (`java:S5853`), for example `assertThat(html).contains("for=\"" + field + "\"", "name=\"" + field + "\"")`.
- Pattern constants are `private static final` (no `Pattern.compile` of a constant string inside a method).

**`TemplateFieldIdsTest`** (CREATE `src/test/java/com/example/ecommerce/TemplateFieldIdsTest.java`, package `com.example.ecommerce`, plain JUnit 5 + AssertJ, no Spring context):
- Constants:
  - `private static final Pattern INPUT_TAG = Pattern.compile("<input\\b[^>]*+>");`
  - `private static final Pattern TH_FIELD = Pattern.compile("th:field=\"\\*\\{(\\w++)}\"");`
- Template text comes from `new ClassPathResource("templates/...").getContentAsString(StandardCharsets.UTF_8)` (`org.springframework.core.io.ClassPathResource`).
- `void checkoutFormFieldInputsShouldHaveLiteralIdsMatchingTheirLabels()`: in `templates/checkout/form.html`, check each of the 10 checkout fields of AC1:
  - exactly one input tag contains `th:field="*{<field>}"`;
  - that tag contains ` id="<field>"`;
  - the template contains `<label for="<field>">`.
  Use `SoftAssertions.assertSoftly(softly -> { ... })` so that all missing ids are reported. Never use a bare `SoftAssertions` without `assertAll`.
- `void productDetailQuantityInputShouldHaveLiteralIdMatchingItsLabel()`: the same three checks for `quantity` in `templates/products/detail.html`.
- `void noTemplateShouldHaveAVisibleThFieldInputWithoutLiteralId()`:
  - for every resource from `new PathMatchingResourcePatternResolver().getResources("classpath:templates/**/*.html")`, collect `"<filename>:<field>"` for each input tag that has a `th:field` and no `type="hidden"` and does not contain ` id="<field>"`;
  - assert that the list is empty;
  - also assert that more than 0 templates were scanned, so the test cannot pass vacuously.

**`RenderedFieldIdsTest`** (CREATE `src/test/java/com/example/ecommerce/RenderedFieldIdsTest.java`, package `com.example.ecommerce`, `@SpringBootTest` + `@AutoConfigureMockMvc`, a fresh `MockHttpSession` per test, `laptopId = SeedData.idOf(jdbc, "ELEC-001")`):
- `private static int countIds(String html, String id)`: number of matches of `Pattern.compile("\\sid=\"" + Pattern.quote(id) + "\"")`. The pattern depends on `id`, so it cannot be a constant.
- `void checkoutFormLabelsShouldEachPointToExactlyOneRenderedElement()`: `POST /cart/items` (`productId` = laptopId, `quantity` 1, session, `csrf()`), then `GET /checkout` -> 200. For each of the 12 fields (the 10 of AC1, `cardNumber`, `cvv`), the HTML contains `for="<field>"`, `countIds(html, field) == 1`, and it contains `name="<field>"`.
- `void productDetailQuantityLabelShouldPointToExactlyOneRenderedElement()`: `GET /products/{laptopId}` -> 200. The HTML contains `for="quantity"`, `countIds(html, "quantity") == 1`, and it contains `name="quantity"`.
- `void cartQuantityLabelShouldPointToItsRenderedInput()`: add the laptop as above, then `GET /cart` -> 200. The HTML contains `for="qty-<laptopId>"`, and `countIds(html, "qty-" + laptopId) == 1`.

**`ProductSpecifications` rename (T1.3)**, file `src/main/java/com/example/ecommerce/catalog/ProductSpecifications.java`:
- `:39` `static String escape(String term)` -> `static String escapeLikeTerm(String term)`;
- `:33` `escape(term.toLowerCase(Locale.ROOT))` -> `escapeLikeTerm(term.toLowerCase(Locale.ROOT))`.
- The `ESCAPE` constant (`:12`), the body (`:40-43`) and its comment stay unchanged. No test references `escape` (verified by grep).

**`ProductControllerTest` regex rewrite (T1.4)**, file `src/test/java/com/example/ecommerce/catalog/ProductControllerTest.java`:
- Add two constants after the class's opening line (before `@Autowired private MockMvc`):
  ```java
  private static final Pattern INPUT_TAG = Pattern.compile("<input\\b[^>]*+>");
  private static final Pattern HREF_ATTR = Pattern.compile("\\bhref=\"([^\"]*+)\"");
  ```
- Add two helpers before `countOccurrences` (`:260`):
  ```java
  /** href of the first link whose text starts with {@code text} (linear possessive patterns, java:S8786). */
  private static String hrefOfLink(String html, String text) {
      Matcher link = Pattern.compile("<a\\b([^>]*+)>" + Pattern.quote(text)).matcher(html);
      assertThat(link.find()).as("link %s present", text).isTrue();
      Matcher href = HREF_ATTR.matcher(link.group(1));
      assertThat(href.find()).as("href of link %s", text).isTrue();
      return href.group(1);
  }

  /** First rendered input with the given name (linear possessive pattern, java:S8786). */
  private static String inputTag(String html, String name) {
      Matcher input = INPUT_TAG.matcher(html);
      while (input.find()) {
          if (input.group().contains("name=\"" + name + "\"")) {
              return input.group();
          }
      }
      throw new AssertionError("input " + name + " not rendered");
  }
  ```
- Replacements:
  - `:167-169` -> `assertThat(hrefOfLink(html, "Next")).contains("q=e").contains("page=1");`
  - `:172-174` -> `assertThat(hrefOfLink(page2, "&laquo; Previous")).contains("q=e").contains("page=0");`
  - `:183-185` -> `assertThat(hrefOfLink(html, "Back to first page")).contains("q=o").contains("category=electronics").contains("page=0");`
  - `:217-219` -> `assertThat(inputTag(html, "quantity")).contains("value=\"1\"").contains("min=\"1\"");`
- Every other line stays unchanged (the `String page2 = ...` line at `:171` stays). The imports stay: `Matcher` and `Pattern` are still used.

**`CheckoutFlowIntegrationTest` regex rewrite (T1.5)**, file `src/test/java/com/example/ecommerce/checkout/CheckoutFlowIntegrationTest.java`:
- Add `static final Pattern INPUT_TAG = Pattern.compile("<input\\b[^>]*+>");` on the line directly after `CVV_TOKEN` (`:62`), with no blank line.
- Replace the body of `assertCardInputsHaveNoValue` (`:135-142`). Keep its signature `static void assertCardInputsHaveNoValue(String html)`, because `CheckoutGatewayErrorIntegrationTest.java:7` imports it statically. Add a private helper directly after it:
  ```java
  static void assertCardInputsHaveNoValue(String html) {
      assertThat(inputTag(html, "cardNumber")).doesNotContain("value=");
      assertThat(inputTag(html, "cvv")).doesNotContain("value=");
  }

  /** First rendered input with the given name (linear possessive pattern, java:S8786). */
  private static String inputTag(String html, String name) {
      Matcher input = INPUT_TAG.matcher(html);
      while (input.find()) {
          if (input.group().contains("name=\"" + name + "\"")) {
              return input.group();
          }
      }
      throw new AssertionError("input " + name + " not rendered");
  }
  ```
- Keep the Javadoc `/** Neither card input may carry a value attribute. */` above it.
- The file is 491 lines at base. This change adds 8 lines, giving 499. Add no other blank lines. Checkstyle `FileLength` max is 500.

**`pom.xml` (T2.1)**
- In `<properties>`, after `jacoco-plugin.version` (`pom.xml:34`), keep this order and the tab indentation:
  ```xml
  <sonar-maven-plugin.version>5.9.0.7382</sonar-maven-plugin.version>
  <!-- SonarQube Cloud (quality D3). sonar.qualitygate.wait is passed only by CI. -->
  <sonar.organization>aplintell</sonar.organization>
  <sonar.projectKey>aplintell_ecommerce-app</sonar.projectKey>
  <sonar.host.url>https://sonarcloud.io</sonar.host.url>
  <!-- Never analyse .github: it would raise GitHub Actions hotspots. -->
  <sonar.sources>pom.xml,src/main/java,src/main/resources</sonar.sources>
  <sonar.tests>src/test/java</sonar.tests>
  <sonar.coverage.jacoco.xmlReportPaths>${project.build.directory}/site/jacoco/jacoco.xml</sonar.coverage.jacoco.xmlReportPaths>
  <!-- Rules that cannot read Thymeleaf (quality D5). New entries only through /prp-plan with a D/A entry. -->
  <sonar.issue.ignore.multicriteria>e1,e2,e3</sonar.issue.ignore.multicriteria>
  <!-- e1: every page gets its title element from the fragments/layout head fragment (th:replace), which the rule cannot follow. -->
  <sonar.issue.ignore.multicriteria.e1.ruleKey>Web:PageWithoutTitleCheck</sonar.issue.ignore.multicriteria.e1.ruleKey>
  <sonar.issue.ignore.multicriteria.e1.resourceKey>src/main/resources/templates/**/*.html</sonar.issue.ignore.multicriteria.e1.resourceKey>
  <!-- e2: cart quantity inputs use a per-line dynamic th:id/th:for pair ('qty-' + productId), which the rule cannot evaluate. -->
  <sonar.issue.ignore.multicriteria.e2.ruleKey>Web:InputWithoutLabelCheck</sonar.issue.ignore.multicriteria.e2.ruleKey>
  <sonar.issue.ignore.multicriteria.e2.resourceKey>src/main/resources/templates/cart/view.html</sonar.issue.ignore.multicriteria.e2.resourceKey>
  <!-- e3: the CVV input stays masked (type="password", autocomplete="cc-csc") on purpose; card data must not be shown. -->
  <sonar.issue.ignore.multicriteria.e3.ruleKey>Web:S6840</sonar.issue.ignore.multicriteria.e3.ruleKey>
  <sonar.issue.ignore.multicriteria.e3.resourceKey>src/main/resources/templates/checkout/form.html</sonar.issue.ignore.multicriteria.e3.resourceKey>
  ```
- In `<build>`, before `<plugins>` (`pom.xml:109`):
  ```xml
  <pluginManagement>
      <plugins>
          <plugin>
              <groupId>org.sonarsource.scanner.maven</groupId>
              <artifactId>sonar-maven-plugin</artifactId>
              <version>${sonar-maven-plugin.version}</version>
          </plugin>
      </plugins>
  </pluginManagement>
  ```
- Nothing else in the pom changes.

**`.github/workflows/ci.yml` (T2.2).** Replace the whole file with exactly this text:
- LF line endings and exactly one LF after the last line (`test "$SONAR" = "success" || test "$SONAR" = "skipped"`);
- one blank line between top-level blocks, between jobs and between steps.

The text is authoritative. Execution records the resulting blob SHA in the Execution log. This is the only `yaml` fence in this PRP, which the content check in Commands relies on.
```yaml
name: CI

on:
  push:
    branches: [main]
  pull_request:
    branches: [main, "feature/**"]

permissions:
  contents: read

concurrency:
  group: ci-${{ github.ref == 'refs/heads/main' && github.sha || github.ref }}
  cancel-in-progress: true

jobs:
  tests:
    name: Tests and coverage
    runs-on: ubuntu-latest
    timeout-minutes: 20
    steps:
      - name: Check out
        uses: actions/checkout@11d5960a326750d5838078e36cf38b85af677262 # v4.4.0

      - name: Set up JDK 21
        uses: actions/setup-java@cf277c60eb25467037889841efdb72551f06f6c3 # v4.9.1
        with:
          distribution: temurin
          java-version: "21"
          cache: maven

      - name: Build, run all tests and write the coverage report
        run: bash ./mvnw -B -ntp -Dcheckstyle.skip -Dspotbugs.skip verify

      - name: Upload coverage report
        uses: actions/upload-artifact@ea165f8d65b6e75b540449e92b4886f43607fa02 # v4.6.2
        with:
          name: jacoco-report
          path: target/site/jacoco/jacoco.xml
          if-no-files-found: error
          overwrite: true
          retention-days: 1

      - name: Upload test reports on failure
        if: failure()
        uses: actions/upload-artifact@ea165f8d65b6e75b540449e92b4886f43607fa02 # v4.6.2
        with:
          name: surefire-reports
          path: target/surefire-reports/
          retention-days: 7

  checkstyle:
    name: Checkstyle
    runs-on: ubuntu-latest
    timeout-minutes: 20
    steps:
      - name: Check out
        uses: actions/checkout@11d5960a326750d5838078e36cf38b85af677262 # v4.4.0

      - name: Set up JDK 21
        uses: actions/setup-java@cf277c60eb25467037889841efdb72551f06f6c3 # v4.9.1
        with:
          distribution: temurin
          java-version: "21"

      - name: Run Checkstyle on main and test sources
        shell: bash
        run: |
          bash ./mvnw -B -ntp checkstyle:check | tee checkstyle.log
          grep -F "You have 0 Checkstyle violations." checkstyle.log

  spotbugs:
    name: SpotBugs
    runs-on: ubuntu-latest
    timeout-minutes: 20
    steps:
      - name: Check out
        uses: actions/checkout@11d5960a326750d5838078e36cf38b85af677262 # v4.4.0

      - name: Set up JDK 21
        uses: actions/setup-java@cf277c60eb25467037889841efdb72551f06f6c3 # v4.9.1
        with:
          distribution: temurin
          java-version: "21"

      - name: Compile and run SpotBugs
        shell: bash
        run: |
          bash ./mvnw -B -ntp compile spotbugs:check | tee spotbugs.log
          grep -F "BugInstance size is 0" spotbugs.log

  sonar:
    name: SonarQube Cloud analysis
    needs: tests
    if: github.actor != 'dependabot[bot]' && ((github.event_name == 'push' && (github.ref == 'refs/heads/main' || vars.SONAR_BRANCH_ANALYSIS == 'true')) || (github.event_name == 'pull_request' && github.event.pull_request.head.repo.full_name == github.repository && (github.base_ref == 'main' || vars.SONAR_BRANCH_ANALYSIS == 'true')))
    runs-on: ubuntu-latest
    timeout-minutes: 20
    permissions:
      contents: read
      id-token: write
    steps:
      - name: Check out
        uses: actions/checkout@11d5960a326750d5838078e36cf38b85af677262 # v4.4.0
        with:
          fetch-depth: 0

      - name: Set up JDK 21
        uses: actions/setup-java@cf277c60eb25467037889841efdb72551f06f6c3 # v4.9.1
        with:
          distribution: temurin
          java-version: "21"

      - name: Download coverage report
        uses: actions/download-artifact@d3f86a106a0bac45b974a628896c90dbdf5c8093 # v4.3.0
        with:
          name: jacoco-report
          path: target/site/jacoco/

      - name: Compile main and test classes
        run: bash ./mvnw -B -ntp test-compile

      - name: Get SonarQube Cloud token (OIDC)
        uses: SonarSource/sonarqube-auth-action@b372e2c2930aadfcc4f4399446da1e12772709ad # v1.2

      - name: SonarQube Cloud scan and Quality Gate
        run: bash ./mvnw -B -ntp org.sonarsource.scanner.maven:sonar-maven-plugin:sonar -Dsonar.qualitygate.wait=true -Dsonar.qualitygate.timeout=300

  gate:
    name: Build and test (JDK 21)
    if: always()
    needs: [tests, checkstyle, spotbugs, sonar]
    runs-on: ubuntu-latest
    timeout-minutes: 5
    steps:
      - name: Require every gate to pass
        env:
          TESTS: ${{ needs.tests.result }}
          CHECKSTYLE: ${{ needs.checkstyle.result }}
          SPOTBUGS: ${{ needs.spotbugs.result }}
          SONAR: ${{ needs.sonar.result }}
        run: |
          echo "tests=$TESTS checkstyle=$CHECKSTYLE spotbugs=$SPOTBUGS sonar=$SONAR"
          test "$TESTS" = "success"
          test "$CHECKSTYLE" = "success"
          test "$SPOTBUGS" = "success"
          test "$SONAR" = "success" || test "$SONAR" = "skipped"
```

**Aggregate truth table** (the local logic check in Commands must reproduce it):

| tests | checkstyle | spotbugs | sonar | exit |
|---|---|---|---|---|
| success | success | success | success | 0 |
| success | success | success | skipped | 0 |
| success | failure | success | skipped | 1 |
| success | success | skipped | success | 1 |
| success | success | success | failure | 1 |
| success | success | success | cancelled | 1 |
| failure | success | success | skipped | 1 |

**Sonar failure procedure** (execution follows it whenever the `SonarQube Cloud analysis` row fails):
1. Read the job log: `gh run view --job <job-id> --log`.
2. If the log reports an Automatic Analysis conflict, ask the user to turn Automatic Analysis off, then `gh run rerun <run-id> --failed`. If the download step fails on a partial re-run, re-run the whole workflow: `gh run rerun <run-id>`.
3. If the log reports an OIDC or token error:
   - check the job's `permissions` against the Contracts text;
   - read the action's README and `action.yml` at the pinned commit (`https://github.com/SonarSource/sonarqube-auth-action/blob/b372e2c2930aadfcc4f4399446da1e12772709ad/README.md` and `.../action.yml`) for required inputs or prerequisites the Contracts step lacks. If an input is required, the `ci.yml` change goes back through `/prp-plan`, because the Contracts text is frozen;
   - if both match, set `status: blocked` and ask the user to check the organization's secretless setting and the GitHub binding.
4. Diagnose with the read-only calls (PowerShell: `curl.exe -s "<url>"`):
   - `https://sonarcloud.io/api/qualitygates/project_status?projectKey=aplintell_ecommerce-app&pullRequest=<N>`
   - `https://sonarcloud.io/api/issues/search?componentKeys=aplintell_ecommerce-app&pullRequest=<N>&resolved=false`
   - `https://sonarcloud.io/api/hotspots/search?projectKey=aplintell_ecommerce-app&pullRequest=<N>&status=TO_REVIEW`
5. Act on the cause:
   - issues -> fix in code (A13);
   - hotspots -> D6;
   - new-code coverage below 80% -> add tests;
   - new-code duplication above 3% -> refactor, never exclude;
   - the plan disallows the branch, or the PR is analysed as a branch (A12) -> `status: blocked`, ask the user.
6. Pre-PR step: the user confirmed on 2026-12-01 that Automatic Analysis is OFF. Record that confirmation in the Execution log before opening the PR.

### Gotchas
- **Thymeleaf ids (A7):** `th:field` on an `input` writes `id="<field>"` itself unless a literal `id` is present. So the rendered HTML does not change, and a rendered-HTML test cannot be RED for T1.1/T1.2. That is why T1.0 reads the template source. Source: Thymeleaf + Spring `th:field` processing (`AbstractSpringFieldTagProcessor`), and T3.1 verifies it.
- **PowerShell `-D` flags:** quote every `-D` argument (`"-Dcheckstyle.skip"`, `"-Dspotbugs.skip"`, `"-Dtest=..."`). Unquoted, PowerShell can split them at the dot. Git Bash and CI need no quotes.
- **`spotbugs:check` without classes is a silent no-op** (research, verified at 7fd2204): after `clean`, plain `spotbugs:check` prints BUILD SUCCESS with no `BugInstance size` line. The CI step therefore runs `compile spotbugs:check` and greps `BugInstance size is 0`.
- **`shell: bash` and pipefail:** a step with an explicit `shell: bash` runs `bash --noprofile --norc -eo pipefail {0}`. Without it, the default is `bash -e {0}`, and `mvn ... | tee` would hide a Maven failure. Source: https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax#jobsjob_idstepsshell
- **Aggregate trap:** without `if: always()`, a failed need makes the aggregate `skipped`, and a skipped required check counts as passing. Only `gate` may carry the name `Build and test (JDK 21)`. Do not add path filters: a workflow skipped by a path filter leaves required checks pending. Source: https://docs.github.com/en/pull-requests/collaborating-with-pull-requests/collaborating-on-repositories-with-code-quality-features/troubleshooting-required-status-checks
- **Cancelled runs and `if: always()`:** because the gate job runs with `if: always()`, a PR run cancelled by the concurrency group (superseded by a newer push) shows a red `Build and test (JDK 21)` row on the old commit. This is harmless: the new run on the new head replaces it.
- **Sonar needs classes and coverage:** a separate scanner invocation needs `target/classes` and `target/test-classes`, so the job runs `test-compile` first. `download-artifact` with `name:` extracts the file straight into `path`, without an artifact-name folder, so `jacoco.xml` lands at `target/site/jacoco/jacoco.xml`, the path in `sonar.coverage.jacoco.xmlReportPaths`. Source: https://github.com/actions/download-artifact
- **OIDC token:** `sonarqube-auth-action` exports `SONAR_TOKEN` to later steps of the same job. The token is valid for 30 minutes, which is why it is fetched directly before the scan step. It needs `id-token: write`. Fork PRs (and most likely Dependabot PRs) get no id-token, so both are excluded (A5). Source: https://github.com/SonarSource/sonarqube-auth-action
- **Free plan:** only `main` and PRs into `main` are analysed. The `if:` condition (D4) keeps the job off other branches, so it never fails on plan limits. Automatic Analysis must stay OFF, or the CI scan fails. Source: https://docs.sonarsource.com/sonarqube-cloud/advanced-setup/ci-based-analysis/github-actions-for-sonarcloud/
- **Exclusion syntax:** `sonar.issue.ignore.multicriteria` keys live in the root pom `<properties>`. Resource keys are paths relative to the project base. Wildcards are `*`, `**` and `?`, with no braces. Source: https://docs.sonarsource.com/sonarqube-cloud/advanced-setup/analysis-scope/
- **FileLength:** `CheckoutFlowIntegrationTest.java` is 491 lines at base, and T1.5 brings it to 499. Checkstyle `FileLength` max is 500 (slice 01 Contracts). Add no extra blank lines or comments. If it ends above 500, remove the helper's Javadoc line.
- **Pure refactors:** do not change any assertion target in T1.4/T1.5 beyond the Contracts replacements. The `.as(...)` texts of the replaced lines move into the helpers.
- **CI file line endings:** `core.autocrlf=true` on this machine, and `.gitattributes` has no `*.yml` rule. Write `ci.yml` with LF and exactly one trailing LF. Compare the **index blob** after `git add` (Commands "ci.yml content check"). The warning `LF will be replaced by CRLF` is expected and harmless.
- **`gh pr checks`:** the slice branch gets only pull_request runs, because push runs only on `main`. Expect 5 rows. The SonarQube Cloud GitHub app may add its own row. If it is listed, it must not fail.
- **Roadmap "Known facts":**
  - The Maven scanner sends project version `0.0.1-SNAPSHOT`, while Automatic Analysis sent none. Under a "previous version" new-code definition, the first CI analysis of `main` may move `main`'s new-code period. That affects only the post-merge `main` check, not the PR gate.
  - CI-based analysis with bytecode may report issues on unchanged code. They do not fail the new-code gate, and they go to a follow-up (Out of scope).
- **Maven cache (A15):** only the `tests` job has `cache: maven`. Do not add it to the other jobs. setup-java saves a cache key once, and a short job finishing first would store a partial repository. Source: https://github.com/actions/setup-java#caching-packages-dependencies
- **`overwrite: true`** on the `jacoco-report` upload lets a re-run of the `tests` job replace the artifact instead of failing on a name conflict (upload-artifact v4.2.0 and later). Source: https://github.com/actions/upload-artifact
- **actionlint (D11):** it runs only locally, from a tool directory outside the repository (never commit the binary). It reads `.github/workflows/ci.yml` as written in the working tree. It also checks the shell scripts inside `run:` only if shellcheck is installed; that part is not required here.
- **Local JDK:** run with `$env:JAVA_HOME="C:\Program Files\Java\jdk-21"` (PowerShell) or `export JAVA_HOME="C:\Program Files\Java\jdk-21"` (Git Bash). Always use `clean`: stale surefire reports inflated the count once (slice 01 Execution log).
- **Test plan cells:** in the Test plan table, `\|` is a Markdown escape. Type a plain `|` in PowerShell.

## Commands
| Purpose | Command | Baseline |
|---|---|---|
| build + all gates | PowerShell: `$env:JAVA_HOME="C:\Program Files\Java\jdk-21"; .\mvnw.cmd -B -ntp clean verify`. Git Bash: `export JAVA_HOME="C:\Program Files\Java\jdk-21"; ./mvnw.cmd -B -ntp clean verify` | passes: 224 tests, 0 failures, `You have 0 Checkstyle violations.`, `BugInstance size is 0` (7fd2204) |
| static | `.\mvnw.cmd -B -ntp compile checkstyle:check spotbugs:check` (Git Bash/CI form: `bash ./mvnw -B -ntp compile checkstyle:check spotbugs:check`) | passes: BUILD SUCCESS (slice 01 Execution log) |
| actionlint (static, workflow) | PowerShell, once per machine: `$d="$env:TEMP\actionlint-1.7.12"; New-Item -ItemType Directory -Force $d \| Out-Null; Invoke-WebRequest https://github.com/rhysd/actionlint/releases/download/v1.7.12/actionlint_1.7.12_windows_amd64.zip -OutFile "$d\actionlint.zip"; (Get-FileHash -Algorithm SHA256 "$d\actionlint.zip").Hash` -> must equal `6E7241B51E6817EA6A047693D8E6FED13B31819C9A0DD6C5A726E1592D22F6E9` (if not: delete the zip and stop); then `Expand-Archive -Force "$d\actionlint.zip" $d`. Run from the repository root: `& "$env:TEMP\actionlint-1.7.12\actionlint.exe" -no-color .github\workflows\ci.yml; $LASTEXITCODE` -> no findings, `0`. (Linux asset `actionlint_1.7.12_linux_amd64.tar.gz`, sha256 `8aca8db96f1b94770f1b0d72b6dddcb1ebb8123cb3712530b08cc387b349a3d8`) | passes: exit 0, no output on `main` 7fd2204 (orchestrator, 2026-12-01) |
| CI tests job, locally | `.\mvnw.cmd -B -ntp clean "-Dcheckstyle.skip" "-Dspotbugs.skip" verify` | passes: 224 tests, no Checkstyle/SpotBugs output, about 37 s (research, 7fd2204) |
| CI Checkstyle job, locally | `.\mvnw.cmd -B -ntp checkstyle:check` | passes: `You have 0 Checkstyle violations.`, about 10 s, needs no compile (research) |
| CI SpotBugs job, locally | `.\mvnw.cmd -B -ntp compile spotbugs:check` | passes: `BugInstance size is 0`, about 18 s (research). Plain `spotbugs:check` after `clean` analyses nothing |
| focused tests | `.\mvnw.cmd -B -ntp test "-Dtest=TemplateFieldIdsTest"`, `.\mvnw.cmd -B -ntp test "-Dtest=ProductControllerTest,ProductRepositoryTest"`, `.\mvnw.cmd -B -ntp test "-Dtest=ProductControllerTest,CheckoutFlowIntegrationTest,CheckoutGatewayErrorIntegrationTest"`, `.\mvnw.cmd -B -ntp test "-Dtest=RenderedFieldIdsTest"` | not run. Expected at base: `ProductControllerTest` 22, `CheckoutFlowIntegrationTest` 14, `CheckoutGatewayErrorIntegrationTest` 1 (`@Test` count). Record the actual numbers before and after |
| ci.yml content check | Git Bash, from the repository root, after `git add .github/workflows/ci.yml`: `tr -d '\r' < PRPs/quality-02-sonarcloud.md \| sed -n '/^```yaml$/,/^```$/p' \| sed '1d;$d' > "$TEMP/ci.expected.yml"; git hash-object --no-filters "$TEMP/ci.expected.yml"; MSYS_NO_PATHCONV=1 git rev-parse :.github/workflows/ci.yml` -> both print the same SHA. Record it in the Execution log | not run (file is rewritten in T2.2) |
| aggregate logic check | Git Bash: `for c in "success success success success" "success success success skipped" "success failure success skipped" "success success skipped success" "success success success failure" "success success success cancelled" "failure success success skipped"; do set -- $c; TESTS=$1 CHECKSTYLE=$2 SPOTBUGS=$3 SONAR=$4 bash -e -c 'test "$TESTS" = "success"; test "$CHECKSTYLE" = "success"; test "$SPOTBUGS" = "success"; test "$SONAR" = "success" \|\| test "$SONAR" = "skipped"'; echo "$c -> $?"; done` -> exit codes exactly as the Contracts truth table (0, 0, 1, 1, 1, 1, 1) | not run (logic is new) |
| PR checks | `gh pr checks <PR>` | n/a (PR does not exist yet). At base, CI has the single `Build and test (JDK 21)` row |
| Sonar status (read-only) | PowerShell: `curl.exe -s "https://sonarcloud.io/api/qualitygates/project_status?projectKey=aplintell_ecommerce-app&pullRequest=<N>"`, plus the issues and hotspots URLs from the Sonar failure procedure | not run (no CI-based analysis yet) |
| Sonar `main` state before merge (read-only) | PowerShell: `curl.exe -s "https://sonarcloud.io/api/qualitygates/project_status?projectKey=aplintell_ecommerce-app&branch=main"` and `curl.exe -s "https://sonarcloud.io/api/new_code_periods/show?project=aplintell_ecommerce-app"` | not run. If a call returns an authentication error, read the same values in the SonarQube Cloud UI (project overview and Administration > New Code) and record them (manual) |

## Run the app
Not needed. AC2 checks the rendered HTML through MockMvc integration tests, and every other AC is a build, static, CI or read-only SonarQube Cloud check. Nothing writes to a shared backend; the SonarQube Cloud API calls are GET-only.

## Phases

### Phase 1: Sonar baseline fixes in code and tests
**Agent:** backend-developer (T1.0 by test-writer). T1.4 and T1.5 are behaviour-preserving test refactors done exactly as in Contracts.
**Depends on:** none
**Red:** T1.0 (test-writer). The 3 `TemplateFieldIdsTest` tests compile and **fail on assertions**: no literal `id` on the 10 checkout inputs and the quantity input; the scan test lists 11 offenders. The pure refactors have RED equivalents (D10):
- T1.3: `ProductControllerTest` and `ProductRepositoryTest` pass with the same counts before and after;
- T1.4/T1.5: `ProductControllerTest`, `CheckoutFlowIntegrationTest` and `CheckoutGatewayErrorIntegrationTest` pass with the same counts before and after.
Record all before/after summaries in the Execution log.
**Verify:**
1. `.\mvnw.cmd -B -ntp test "-Dtest=TemplateFieldIdsTest"` -> `Tests run: 3, Failures: 0, Errors: 0`.
2. `.\mvnw.cmd -B -ntp clean verify` -> BUILD SUCCESS, at least 227 tests, 0 failures/errors, `You have 0 Checkstyle violations.`, `BugInstance size is 0`.
3. `.\mvnw.cmd -B -ntp compile checkstyle:check spotbugs:check` -> BUILD SUCCESS.
4. `Select-String -Path src\main\java\com\example\ecommerce\catalog\ProductSpecifications.java -Pattern '\bescape\('` -> no output.
5. `Select-String -Path src\test\java\com\example\ecommerce\catalog\ProductControllerTest.java,src\test\java\com\example\ecommerce\checkout\CheckoutFlowIntegrationTest.java -Pattern '\[\^>\]\*href|\[\^>\]\*name=\\"(quantity|cardNumber|cvv)\\"'` -> no output.
6. `(Get-Content src\test\java\com\example\ecommerce\checkout\CheckoutFlowIntegrationTest.java).Count` -> at most 500.
7. Commit only the Phase 1 paths, staged by path: the two templates, `ProductSpecifications.java`, the two modified tests, `TemplateFieldIdsTest.java`, plus this PRP and the roadmap.

- [x] **T1.0** TEST `src/test/java/com/example/ecommerce/TemplateFieldIdsTest.java`: CREATE with the three tests from Contracts "TemplateFieldIdsTest". Pattern: `src/test/java/com/example/ecommerce/cart/CartTest.java:1-23`. Run `.\mvnw.cmd -B -ntp test "-Dtest=TemplateFieldIdsTest"`. Expected red: `Tests run: 3, Failures: 3`, all AssertJ assertion failures (missing ` id="fullName"` and the rest; missing ` id="quantity"`; 11 offenders listed), with no compilation errors. Covers: AC1
- [x] **T1.1** MODIFY `src/main/resources/templates/checkout/form.html`: add the 10 literal ids from Contracts "Template literal ids" (lines 46-94). Do not touch `cardNumber`, `cvv` or any label. Covers: AC1, AC2
- [x] **T1.2** MODIFY `src/main/resources/templates/products/detail.html`: add `id="quantity"` to line 24 per Contracts. The hidden `productId` input stays without an id. T1.0's tests turn green after this task. Covers: AC1, AC2
- [x] **T1.3** MODIFY `src/main/java/com/example/ecommerce/catalog/ProductSpecifications.java`: rename `escape` to `escapeLikeTerm` (lines 33 and 39) per Contracts. Run `.\mvnw.cmd -B -ntp test "-Dtest=ProductControllerTest,ProductRepositoryTest"` before and after. Both runs must pass with identical counts. Covers: AC3
- [x] **T1.4** MODIFY `src/test/java/com/example/ecommerce/catalog/ProductControllerTest.java`: add the `INPUT_TAG`/`HREF_ATTR` constants and the `hrefOfLink`/`inputTag` helpers, and replace lines 167-169, 172-174, 183-185 and 217-219, all exactly per Contracts. Change no other line. Run `.\mvnw.cmd -B -ntp test "-Dtest=ProductControllerTest,CheckoutFlowIntegrationTest,CheckoutGatewayErrorIntegrationTest"` before T1.4 and record it as the baseline for T1.4 and T1.5. Covers: AC4
- [x] **T1.5** MODIFY `src/test/java/com/example/ecommerce/checkout/CheckoutFlowIntegrationTest.java`: add the `INPUT_TAG` constant after line 62, and replace the body of `assertCardInputsHaveNoValue` plus add the `inputTag` helper, exactly per Contracts. Keep the signature. The file must stay at or under 500 lines. Re-run the T1.4 focused command: the same counts as the baseline, 0 failures. Covers: AC4

### Phase 2: Sonar configuration and the per-gate CI pipeline
**Agent:** general-developer
**Depends on:** Phase 1
**Red:** none. This is a config-only phase: pom properties and a workflow file have no unit-testable behaviour. They are proven by the commands below, the aggregate logic check, the negative CI check (T3.4) and the PR's CI and Sonar runs (T3.3).
**Verify:**
1. `.\mvnw.cmd -B -ntp clean verify` -> BUILD SUCCESS, at least 227 tests, `You have 0 Checkstyle violations.`, `BugInstance size is 0`.
2. `.\mvnw.cmd -B -ntp compile checkstyle:check spotbugs:check` -> BUILD SUCCESS.
3. Run the three CI job commands locally (Commands rows "CI ... job, locally"):
   - the tests job -> BUILD SUCCESS, `Test-Path .\target\site\jacoco\jacoco.xml` -> `True`, and the output has no `Checkstyle violations` and no `BugInstance` line;
   - `checkstyle:check` -> `You have 0 Checkstyle violations.`;
   - `compile spotbugs:check` -> `BugInstance size is 0`.
4. Pom checks:
   - `(Select-String -Path pom.xml -Pattern '<sonar\.').Count` -> `13`: the organization, projectKey, host.url, sources, tests, coverage xmlReportPaths and multicriteria lines, plus the 6 e1-e3 ruleKey/resourceKey lines. `<sonar-maven-plugin.version>` does not match, because of the hyphen;
   - `Select-String -Path pom.xml -Pattern '<sonar\.qualitygate'` -> no output (the string appears only in the D3 comment);
   - `Select-String -Path pom.xml -Pattern '5\.9\.0\.7382'` -> one match.
5. ci.yml content check (Commands) -> the two SHAs are equal. Record the SHA in the Execution log. If they differ, compare once and fix the file byte for byte (LF, one trailing LF). If a byte-exact copy still differs, set `status: blocked` and report both SHAs.
6. actionlint (Commands row `actionlint`, D11) -> no output, exit `0`. Fix any finding in this phase, in line with the Contracts text: if the finding is in the Contracts text itself, set `status: blocked` and re-plan, because the text is frozen.
7. Aggregate logic check (Commands) -> `0, 0, 1, 1, 1, 1, 1`.
8. Commit `pom.xml` and `.github/workflows/ci.yml`.

- [x] **T2.1** MODIFY `pom.xml`: add the `sonar-maven-plugin.version` property, the Sonar properties, the e1-e3 exclusions with their reason comments, and the `pluginManagement` block, exactly per Contracts "pom.xml". Use tab indentation as in the existing file. Pattern: `pom.xml:29-35`, `pom.xml:108-113`. Covers: AC5, AC6
- [x] **T2.2** MODIFY `.github/workflows/ci.yml`: replace the whole file with exactly the Contracts text, with LF endings, one trailing LF and no secrets. Pattern: `.github/workflows/ci.yml:1-41`. Covers: AC7, AC9, AC11

### Phase 3: Rendered-output tests, regression and CI evidence
**Agent:** test-writer
**Depends on:** Phase 2
**Red:** none (final test-writer phase; the T3.1 tests are regression tests expected to pass at once, A7).
**Verify:**
1. `.\mvnw.cmd -B -ntp clean verify` -> BUILD SUCCESS, at least 230 tests, 0 failures/errors, `You have 0 Checkstyle violations.`, `BugInstance size is 0`.
2. `.\mvnw.cmd -B -ntp compile checkstyle:check spotbugs:check` -> BUILD SUCCESS.
3. actionlint (Commands, D11) -> no output, exit `0`.
4. ci.yml content check (Commands) -> `MSYS_NO_PATHCONV=1 git rev-parse HEAD:.github/workflows/ci.yml` equals the blob SHA recorded in Phase 2 (the file is unchanged since then).

- [x] **T3.1** TEST `src/test/java/com/example/ecommerce/RenderedFieldIdsTest.java`: CREATE with the three tests from Contracts "RenderedFieldIdsTest". Pattern: `CheckoutFlowIntegrationTest.java:49-53`, `:75-89`, `:126-128`. They should pass at once, because they are edge and regression tests for A7 and e2. If one fails, the template is wrong: fix the template in this phase, and never weaken the test. Covers: AC2, AC6
- [x] **T3.2** RUN the local regression and negative checks:
  1. Run the Phase Verify. Capture the test summary, `You have 0 Checkstyle violations.`, `BugInstance size is 0` and `Test-Path .\target\site\jacoco\jacoco.xml` -> `True`.
  2. Gate separation: add `import java.util.*;` to `src/main/java/com/example/ecommerce/EcommerceApplication.java`. Then:
     - `.\mvnw.cmd -B -ntp checkstyle:check` -> `AvoidStarImport`, BUILD FAILURE;
     - `.\mvnw.cmd -B -ntp clean "-Dcheckstyle.skip" "-Dspotbugs.skip" verify` -> BUILD SUCCESS, which shows the tests job does not run Checkstyle.
     Restore with `git checkout -- src/main/java/com/example/ecommerce/EcommerceApplication.java`.
  3. SpotBugs no-op proof: `.\mvnw.cmd -B -ntp clean spotbugs:check` -> output has no `BugInstance size` line, which is why CI uses `compile` and the grep guard. Then `.\mvnw.cmd -B -ntp compile spotbugs:check` -> `BugInstance size is 0`.
  4. Run the aggregate logic check (Commands) -> `0, 0, 1, 1, 1, 1, 1`.
  5. Re-run the Phase Verify.

  Covers: AC6, AC7
- [x] **T3.3** RUN the PR evidence, after the PR into `main` is open:
  1. Record in the Execution log the user's confirmation (2026-12-01) that Automatic Analysis is OFF.
  2. `gh pr checks <PR> --watch` -> `Tests and coverage`, `Checkstyle`, `SpotBugs`, `SonarQube Cloud analysis` and `Build and test (JDK 21)` all pass, and no other listed row fails.
  3. Run the three read-only Sonar calls (Commands "Sonar status") for `pullRequest=<PR>`:
     - project_status -> `"status":"OK"`;
     - issues -> `"total":0`;
     - hotspots `TO_REVIEW` -> total 0.
  4. `Select-String -Path .github\workflows\ci.yml -Pattern 'secrets\.'` -> no output. `Select-String -Path .github\workflows\ci.yml -Pattern 'uses:'` -> only the five actions of AC9, each `@<40-hex SHA> # v...`. `Select-String -Path .github\workflows\ci.yml -Pattern 'id-token'` -> one match, in the `sonar` job.
  5. If any row fails, follow the Sonar failure procedure (Contracts), or read `gh run view --job <job-id> --log` for the other jobs. Fix in code and push.
  6. Before merge, record the `main` state (Commands "Sonar `main` state before merge"):
     - the `main` Quality Gate status;
     - the new-code definition (`new_code_periods/show`), which checks A14.
     Record both raw JSON answers in the Execution log, or the UI values if a call needs authentication (manual). If the definition is "previous version", add a note to the Execution log that D12 may apply after merge.

  Covers: AC9, AC10, AC11
- [x] **T3.4** RUN the negative CI check (A10), once the slice branch is pushed:
  0. On `feature/quality-02-sonarcloud`, `git status --porcelain` must print nothing. If it does, commit the PRP and Execution log changes first; never stash or discard them. Record the slice head with `git log -1 --format=%H` in the Execution log.
  1. `git switch -c feature/quality-02-negative-check`.
  2. Add `import java.util.*;` to `src/main/java/com/example/ecommerce/EcommerceApplication.java`.
  3. `git add src/main/java/com/example/ecommerce/EcommerceApplication.java`, then `git commit -m "test: planted Checkstyle violation (do not merge)"`. Stage only that path.
  4. `git push -u origin feature/quality-02-negative-check`.
  5. `gh pr create --draft --base feature/quality-02-sonarcloud --head feature/quality-02-negative-check --title "DO NOT MERGE: quality-02 negative CI check" --body "Planted Checkstyle violation to prove per-gate rows. Closed after the check."`
  6. `gh pr checks <N2> --watch` -> `Checkstyle` fail, `Build and test (JDK 21)` fail, `Tests and coverage` pass, `SpotBugs` pass, `SonarQube Cloud analysis` `skipping`. Capture the output in the Execution log.
  7. Clean up:
     - `git switch feature/quality-02-sonarcloud` first;
     - then `gh pr close <N2> --delete-branch`;
     - then, only if `git branch --list feature/quality-02-negative-check` prints something, `git branch -D feature/quality-02-negative-check`.
  8. Assert the slice branch is intact: `git status --porcelain` prints nothing, and `git log -1 --format=%H` equals the head recorded in step 0. Record both results in the Execution log.

  Never push this commit to `main` or to the slice branch.

  Covers: AC8, AC7

## Test plan
| AC | Test type | Test file | What it proves | Evidence | Evidence steps and expected result |
|---|---|---|---|---|---|
| AC1 | unit (template source) | `src/test/java/com/example/ecommerce/TemplateFieldIdsTest.java` | Literal ids on all visible `th:field` inputs, matching labels | tests-only (source-level property read by static analysis; the rendered output is covered by AC2) | `.\mvnw.cmd -B -ntp test "-Dtest=TemplateFieldIdsTest"` -> 3/3 pass. T1.0 showed 3 assertion failures before T1.1/T1.2 (Execution log) |
| AC2 | integration (MockMvc) | `src/test/java/com/example/ecommerce/RenderedFieldIdsTest.java` | Rendered labels each point to exactly one element; no duplicate ids | cli-output | `.\mvnw.cmd -B -ntp test "-Dtest=RenderedFieldIdsTest"` -> `Tests run: 3, Failures: 0, Errors: 0` |
| AC3 | unit + integration (existing) | `ProductRepositoryTest`, `ProductControllerTest` | Rename is behaviour-neutral; no `escape` member | cli-output | Before/after counts identical (Execution log). `Select-String -Path src\main\java\com\example\ecommerce\catalog\ProductSpecifications.java -Pattern '\bescape\('` -> no output |
| AC4 | integration (existing, refactored) | `ProductControllerTest`, `CheckoutFlowIntegrationTest`, `CheckoutGatewayErrorIntegrationTest` | Linear regexes, same assertions, FileLength respected | cli-output | Focused run before/after: 22 / 14 / 1, 0 failures (Execution log). Phase 1 Verify step 5 -> no output. `(Get-Content src\test\java\com\example\ecommerce\checkout\CheckoutFlowIntegrationTest.java).Count` -> at most 500 |
| AC5 | config review | `pom.xml` | Sonar properties, exclusions with reasons, plugin pin | cli-output | `Select-String -Path pom.xml -Pattern 'multicriteria\.e[123]\.(ruleKey\|resourceKey)'` -> 6 lines matching Contracts. `Select-String -Path pom.xml -Pattern '<!-- e[123]:'` -> 3 lines. `Select-String -Path pom.xml -Pattern '5\.9\.0\.7382'` -> 1. `Select-String -Path pom.xml -Pattern '<sonar\.qualitygate'` -> no output. `git diff main -- pom.xml` shows only additions |
| AC6 | full suite | all tests (T3.2) | No regressions; local verify still runs every gate | cli-output | `.\mvnw.cmd -B -ntp clean verify` -> `Tests run: N, Failures: 0, Errors: 0` with N >= 230, `You have 0 Checkstyle violations.`, `BugInstance size is 0`, `jacoco.xml` present, BUILD SUCCESS |
| AC7 | CI config + logic | `.github/workflows/ci.yml` | Exact Contracts text; strict aggregate | cli-output | ci.yml content check -> equal SHAs, recorded in the Execution log, unchanged in Phase 3. actionlint (D11) -> no output, exit 0. Aggregate logic check -> `0, 0, 1, 1, 1, 1, 1`. `(Select-String -Path .github\workflows\ci.yml -Pattern 'name: Build and test \(JDK 21\)').Count` -> 1 |
| AC8 | CI negative check | throwaway draft PR (T3.4) | One failing gate turns only its row and the aggregate red; Sonar skipped off `main` | cli-output | `gh pr checks <N2>` -> Checkstyle fail, Build and test (JDK 21) fail, Tests and coverage pass, SpotBugs pass, SonarQube Cloud analysis skipping. PR closed, branch deleted |
| AC9 | config review | `.github/workflows/ci.yml`, `pom.xml` | $0, no secrets, SHA pins, least privilege | cli-output | T3.3 step 4 commands -> no `secrets.`; only the 5 actions, all SHA-pinned; one `id-token` match, in `sonar` |
| AC10 | CI + SonarQube Cloud | PR analysis | Quality Gate passes; no open issues or unreviewed hotspots | http | `curl.exe -s ".../api/qualitygates/project_status?projectKey=aplintell_ecommerce-app&pullRequest=<PR>"` -> `"status":"OK"`. Issues `resolved=false` -> `"total":0`. Hotspots `status=TO_REVIEW` -> total 0. GET-only, public project (A11); fallback is the SonarQube Cloud UI PR page (manual) |
| AC11 | CI | `.github/workflows/ci.yml` | CI green on this PR, five rows | cli-output | `gh pr checks <PR>` -> the five named rows pass; no listed row fails |

**Post-merge check (not an AC; it can only run after the PR merges into `main`).** It is done by the user or the next `/prp-plan` session:
- `curl.exe -s "https://sonarcloud.io/api/qualitygates/project_status?projectKey=aplintell_ecommerce-app&branch=main"`;
- `curl.exe -s "https://sonarcloud.io/api/issues/search?componentKeys=aplintell_ecommerce-app&branch=main&resolved=false"`.
The 27 baseline issues should be closed:
- 19 Thymeleaf: `Web:PageWithoutTitleCheck` x7 by e1; `Web:InputWithoutLabelCheck` x12, of which 11 by literal ids and 1 by e2;
- 6 `java:S8786`;
- 1 `java:S1845`;
- 1 `Web:S6840` by e3.
New issues on unchanged code that do not fail the `main` gate go to a follow-up (Out of scope). Note any new-code-period shift (Gotchas, Known facts, A14). If the first `main` push run fails `SonarQube Cloud analysis`, or the `main` gate is not `OK`, D12 applies at once (fix-forward PR).

## Edge cases and errors
- `tests` fails -> `sonar` is skipped and the aggregate fails on `tests` (AC7 truth table, row 7).
- The first push run on `main` after the merge fails `SonarQube Cloud analysis`, for example because the new-code period now counts old code as new (A14). Then `main` is never left red silently. Apply D12:
  - report it to the user;
  - open a fix-forward PR from `main` that fixes the reported issues in code, with TDD where testable, the static checks and the CI gate;
  - add no exclusions or suppressions, and do not change the new-code setting;
  - if the fix would exceed the slice limits, set `status: blocked` and ask the user.
- `sonar` is cancelled or times out (300 s gate wait, 20 min job) -> the aggregate fails (truth table row 6). Re-run per the failure procedure.
- Dependabot, fork or feature-base PR -> `sonar` is skipped and the aggregate passes on the other three gates (A4, A5; AC8 shows the feature-base case).
- `jacoco.xml` is missing in the tests job -> `if-no-files-found: error` fails `Tests and coverage`, so the Sonar job never runs without coverage (AC7).
- `spotbugs:check` analyses nothing -> the grep for `BugInstance size is 0` fails the row (A3; T3.2 step 3).
- A Sonar issue on this PR's new code (for example in the new tests or helpers) -> fix it in code (A13). It is never excluded.
- A Security Hotspot on the PR -> D6: `status: blocked`, hand over the keys.
- The rendered page shows a duplicate id or the label is lost -> `RenderedFieldIdsTest` fails, and the template is fixed in Phase 3 (T3.1).
- `CheckoutFlowIntegrationTest.java` goes above 500 lines -> Checkstyle `FileLength` fails. Remove the helper Javadoc (Gotchas).
- A partial re-run cannot download `jacoco-report` -> re-run the whole workflow (failure procedure step 2).
- The OIDC token step fails -> failure procedure step 3. Never add a `SONAR_TOKEN` secret (D3).

## Rollback
Revert the PR's merge commit on `main`. That restores the single-job `ci.yml`, removes the Sonar pom properties and the plugin pin, and reverts the template ids, the rename and the test rewrites. All of it is behaviour-neutral, with no data migration. Analyses already uploaded to SonarQube Cloud stay there; they are harmless and can be deleted in the UI by the user. If CI-based analysis is dropped for good, the user may re-enable Automatic Analysis at project level. Nothing is irreversible.

A red `SonarQube Cloud analysis` on the first `main` push is not a rollback trigger. The preferred path is D12 (fix forward in code). Reverting is the fallback only if the user decides so when the fix-forward is blocked. `main` is never left red silently.

## Revision log
- v1 2026-12-01: initial draft against `main` 7fd2204 (slice 01 merged). It follows the roadmap D1-D10, A1, the carried-over design and the 2026-12-01 clarifications:
  - secretless ON, Automatic Analysis OFF;
  - one slice with at most 12 tasks;
  - auth-action pinned to the v1.2 SHA, Sonar plugin 5.9.0.7382, `compile spotbugs:check`.
  It deviates from the carried-over design as follows:
  - `sonar` `needs: tests`, not `build`, and reuses `jacoco.xml` through an artifact instead of re-running `verify`;
  - auth-action is SHA-pinned instead of `@v1`;
  - Dependabot is excluded;
  - grep guards are added to the Checkstyle and SpotBugs steps.
  Research line numbers for `ProductSpecifications` were corrected: `ESCAPE` is at `:12`, `matches` at `:32-37`, `escape` at `:39`.
  Layout: 12 tasks (Phase 1: 6, Phase 2: 2, Phase 3: 4).
- v2 2026-12-01: prp-reviewer round 1 (NEEDS_CHANGES, 7/10). All points applied; still 12 tasks with the same layout.
  - B1: AC5, the Phase 2 Verify and the AC5 Test plan row now check that there is no `<sonar.qualitygate.wait>` element (`Select-String -Pattern '<sonar\.qualitygate'` -> no output).
  - B2: T3.4 now protects the slice branch:
    - step 0 requires a clean tree and records the slice head;
    - the commit stages only `EcommerceApplication.java` (no `-am`);
    - step 8 asserts a clean tree and the same head after cleanup.
  - B3: `main` stays green after merge:
    - T3.3 step 6 records the `main` gate status and the new-code definition before merge (read-only API, or the UI as manual evidence);
    - new D12 (user decision 2A): fix forward in code, no exclusions, no new-code setting change, blocked if over the slice limits;
    - new A14 (new-code definition and its impact);
    - D12 is also referenced in the Edge cases, the Rollback and the post-merge check.
  - B4: new D11 (user decision 1A): actionlint v1.7.12 runs as a local Verify command, with a sha256-checked download outside the repository, in Phase 2 and Phase 3 (Commands row `actionlint`; baseline exit 0 on 7fd2204). A9 removed.
  - Non-blocking points:
    - N5: `cache: maven` is kept only in the `tests` job and removed from `checkstyle`, `spotbugs` and `sonar` (A15 and a Gotcha);
    - N6: `overwrite: true` added to the `jacoco-report` upload;
    - N7: style rules for the new test classes (package-private, chained AssertJ, `java:S5853`, constant patterns);
    - N8: the roadmap D10 text and Log are updated (the aggregate also needs `sonar`, success or skipped);
    - N9: the failure procedure reads the auth-action README and `action.yml` at the pinned SHA before blocking;
    - N10: AC8 says `skipping`;
    - N11: the Phase 3 Verify re-checks the `ci.yml` blob recorded in Phase 2.
  - The Contracts `ci.yml` text changed (cache lines removed, `overwrite: true` added), so the blob is computed during execution, as before.
- v3 2026-12-01: prp-reviewer round 2 PASS (8/10), non-blocking edits applied. Same 12 tasks, `ci.yml` Contracts text unchanged, `confidence: 8`.
  - T3.4 cleanup order: switch to the slice branch first, then close the PR; delete the local branch only if it still exists.
  - `SoftAssertions.assertSoftly` is required in `TemplateFieldIdsTest`.
  - Phase 2 Verify expects exactly 13 `<sonar.` lines (recounted against Contracts; the review suggested 12).
  - The e1 pom comment has no angle brackets.
  - Phase 3 has an explicit Red line.
  - New Gotcha: a cancelled, superseded run shows a red gate row on the old commit.

## Execution log
(Written by /prp-execution only.)
- 2026-12-01: execution started. Branch `feature/quality-02-sonarcloud` from `origin/main` 7fd2204 (= base_commit, no drift).
- 2026-12-01: refactor baselines (D10 RED equivalents) `mvnw clean test -Dtest=ProductControllerTest,ProductRepositoryTest,CheckoutFlowIntegrationTest,CheckoutGatewayErrorIntegrationTest` -> 22 / 15 / 14 / 1 = 52 tests, 0 failures, BUILD SUCCESS.
- 2026-12-01: RED T1.0: 3 tests failing - assertion failures only (10 checkout inputs and the quantity input lack a literal id; scan lists 11 offenders); no compile errors. Command: `mvnw test -Dtest=TemplateFieldIdsTest` -> Tests run: 3, Failures: 3, Errors: 0.
- 2026-12-01: Phase 1 verified by the orchestrator: clean verify -> 227 tests, 0 failures, 0 Checkstyle, BugInstance size 0, BUILD SUCCESS. Refactor counts unchanged (22/15/14/1). TemplateFieldIdsTest 3/3 green. `\bescape\(` and old regexes: no matches. CheckoutFlowIntegrationTest 499 lines. Deviation (process only): developer restored CRLF line endings after a sed edit; diff shows only intended lines.
- 2026-12-02: Phase 2 verified by the orchestrator (no RED: config-only): clean verify -> 227 tests, 0 Checkstyle, BugInstance size 0, BUILD SUCCESS; 13 `<sonar.` pom lines; actionlint 1.7.12 -> exit 0, no output; aggregate logic check 0,0,1,1,1,1,1 (developer). ci.yml blob `bf49c951c922c8fa4c8457410ff129246e0944bf` = Contracts text (AC7).
- 2026-12-02: Phase 3 T3.1/T3.2 verified: clean verify -> 230 tests, 0 Checkstyle, BugInstance size 0; RenderedFieldIdsTest 3/3 green at once (A7). Negative checks: planted star import -> checkstyle:check AvoidStarImport BUILD FAILURE while `-Dcheckstyle.skip -Dspotbugs.skip verify` -> SUCCESS; `clean spotbugs:check` -> no BugInstance line (no-op proven), `compile spotbugs:check` -> BugInstance size is 0; aggregate logic 0,0,1,1,1,1,1; actionlint exit 0; ci.yml blob unchanged bf49c951.
- 2026-12-02: draft PR #9 opened (https://github.com/aplintell/ecommerce-app/pull/9). T3.3 step 1: Automatic Analysis OFF confirmed by the user on 2026-12-01; secretless analysis ON (screenshot 2026-12-01).
- 2026-12-02: T3.3 step 2: `gh pr checks 9` at bf393ea (run 46700295838) -> Tests and coverage pass 45s, Checkstyle pass 15s, SpotBugs pass 31s, SonarQube Cloud analysis pass 1m4s, Build and test (JDK 21) pass 4s; also listed: SonarCloud Code Analysis (SonarQube Cloud's own PR check) pass.
- 2026-12-02: T3.3 step 3 (pullRequest=9): project_status -> "status":"OK" (new reliability/security/maintainability 1, new coverage 100.0, duplication 0.0, hotspots reviewed 100.0); issues -> "total":0; hotspots TO_REVIEW -> total 0.
- 2026-12-02: T3.3 step 6 (main before merge): project_status branch=main -> {"projectStatus":{"status":"NONE","conditions":[],"periods":[]}} (no CI-based analysis on main yet). new_code_periods/show -> {"errors":[{"msg":"Unknown url : /api/new_code_periods/show"}]}: the endpoint is not public on SonarQube Cloud, so the new-code definition is a MANUAL check in the UI (Administration > New Code); A14 unverified; D12 applies if main's first analysis fails.
- 2026-12-02: T3.4 negative CI check. Step 0: tracked tree clean (`git status --porcelain --untracked-files=no` empty; the only untracked file is `PRPs/login-roadmap.md`, not part of this slice, never staged), slice head 04c14c1a9ed0b7f9e1a92c45a16cd6e6060d18e6. Draft PR #10 (`feature/quality-02-negative-check` -> `feature/quality-02-sonarcloud`, planted `import java.util.*;`): Build and test (JDK 21) fail, Checkstyle fail, SonarQube Cloud analysis skipping, SpotBugs pass, Tests and coverage pass (AC8). Cleanup: switched back, `gh pr close 10 --delete-branch` (local + remote branch deleted), tracked tree clean, head still 04c14c1a9ed0b7f9e1a92c45a16cd6e6060d18e6.
- 2026-12-02: PR #9 at 04c14c1: all 5 rows pass again (plus SonarCloud Code Analysis).
- 2026-12-02: prp-validator PASS at 04c14c1: AC1-AC11 MET (230 tests, 0 Checkstyle, 0 SpotBugs, actionlint clean, ci.yml blob bf49c951, PR #9 5 rows green, Sonar gate OK / 0 issues / 0 hotspots, negative PR #10 as expected). Post-merge main check and A14 MANUAL by design. Status done.
