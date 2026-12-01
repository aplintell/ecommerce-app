---
name: quality-01-static-gate
title: Local static gate - Checkstyle, SpotBugs and JaCoCo in verify, plus the CI build job
type: task
status: done
target: other
base_branch: main
base_commit: d108ebb0141cddeb6613fcff4f493e51ed6a81df
branch: feature/quality-01-static-gate
created: 2026-12-01
confidence: 8
series: quality
slice: 01/02
depends_on:
---

# PRP: Local static gate - Checkstyle, SpotBugs and JaCoCo in verify, plus the CI build job

## Goal
Make `.\mvnw.cmd verify` (and therefore CI) fail on any Checkstyle violation or SpotBugs finding, produce a JaCoCo XML coverage report, and add the first CI pipeline to `main`. `main` has no `.github/workflows` today. The CI build job is exactly the `ci.yml` text in Contracts.

To keep CI green from day one, this slice also clears the measured baseline:
- 6 Checkstyle violations (5 in main code, 1 in test code):
  - 4 by documented rule configuration (2 logger names, 2 JPA constructors);
  - 1 by a behaviour-preserving refactor of `CheckoutService.placeOrder`;
  - 1 by a behaviour-preserving refactor of one over-long existing test method (`CheckoutFlowIntegrationTest.cardDataShouldNotAppearInLogsDatabaseSessionOrHtml`).
- 12 SpotBugs findings: 4 fixed in `CartView` (TDD), 8 excluded narrowly with documented reasons.

All of it costs $0. SonarQube Cloud comes in slice 02.

## User stories
- As the maintainer, I want the build and CI to fail on risky or messy code (Checkstyle) and on likely bugs (SpotBugs), so that such code cannot be merged.
- As the maintainer, I want a coverage report produced on every build, so that the SonarQube Cloud slice can use it.

## Acceptance criteria
- **AC1** Given this slice's code, when `.\mvnw.cmd -B -ntp verify` runs, then Checkstyle checks main **and test** Java sources with `checkstyle.xml`, prints `You have 0 Checkstyle violations.`, and the build succeeds. Given one violation (for example a temporary `import java.util.*;` in a main class), the same command ends with `BUILD FAILURE` and names the rule (`AvoidStarImport`).
- **AC2** Given `checkstyle.xml`, then it contains exactly the modules and limits listed in Contracts, and nothing else: no formatting or whitespace modules. It includes the two documented deviations: ConstantName also accepts the name `log`, and ParameterNumber is restricted to `METHOD_DEF`. Each deviation has an XML comment giving the reason.
- **AC3** Given this slice's code, when `.\mvnw.cmd -B -ntp verify` runs, then SpotBugs reports `BugInstance size is 0` and `Error size is 0`, and the build succeeds. Given one unexcluded finding (the CartView compact constructor removed temporarily), the build prints `Total bugs: N` (N >= 1) naming `CartView` and ends with `BUILD FAILURE`.
- **AC4** Given `spotbugs-exclude.xml`, then it contains exactly the 8 Match entries in Contracts: 7 `EI_EXPOSE_REP2` entries on injected fields and 1 `EI_EXPOSE_REP` on `OrderItem.getOrder`. Each has a reason comment. There are no package-wide matches and no CartView entry.
- **AC5** Given a `CartView` built from mutable lists, when the source lists are changed afterwards, then `lines()` and `notices()` are unchanged. Calling `add` on either accessor's result throws `UnsupportedOperationException`. An empty view still reports `isEmpty() == true`.
- **AC6** Given `CheckoutService.placeOrder` after the refactor, then its body has at most 60 lines (Checkstyle `MethodLength` passes) and its behaviour is unchanged:
  - the same validation order (empty cart, then missing/inactive product, then stock) and the same exception types and messages;
  - the gateway is charged the server-computed total before stock is decremented;
  - the same log statements;
  - the same saved order.
  Proof: all existing checkout tests (`CheckoutServiceTest`, `CheckoutFlowIntegrationTest`, `CheckoutConcurrencyTest`, `CheckoutGatewayErrorIntegrationTest`, `CheckoutFormValidationTest`) pass before and after.
- **AC7** Given `.\mvnw.cmd -B -ntp verify` has run with tests, then `target/site/jacoco/jacoco.xml` exists and contains `com/example/ecommerce` classes.
- **AC8** Given `.github/workflows/ci.yml` as staged/committed (LF line endings, ending with exactly one LF), then it is exactly the Contracts text. The Contracts text is authoritative and hashes to `4a3165be7b102798d282631909bb49050989d84f` (LF endings, one trailing LF, one blank line between the steps), so the git blob SHA is that value. If a byte-exact LF copy still hashes differently, execution sets `status: blocked` and reports both SHAs instead of editing further. It runs `bash ./mvnw -B -ntp verify` (tests, Checkstyle, SpotBugs, JaCoCo) on push to `main` and on pull_request to `main` and `feature/**` (actions pinned to commit SHAs, each `main` push has its own concurrency group, so no `main` run is cancelled; review R1/R2), with `permissions: contents: read`, and uploads surefire reports on failure.
- **AC9** Given this slice's code, when `.\mvnw.cmd -B -ntp verify` runs, then all tests pass: the 220 baseline tests plus the new `CartViewTest` tests (at least 224 in total), with 0 failures and 0 errors. Pre-existing test files are unchanged, with one sanctioned exception: the pure refactor of `CheckoutFlowIntegrationTest.java` (T1.6, AC12).
- **AC10** Given the PR diff, then it adds no secret or secret reference and no paid service or action. Only `actions/checkout`, `actions/setup-java` and `actions/upload-artifact` (v4, pinned to commit SHAs) are used, and the Maven plugins are open source.
- **AC11** The CI check is green on this PR: in `gh pr checks <PR>`, the pull_request run of `Build and test (JDK 21)` passes. If a push run is also listed, it passes too. This holds for any branch name.
- **AC12** Given `CheckoutFlowIntegrationTest.cardDataShouldNotAppearInLogsDatabaseSessionOrHtml` after T1.6, then:
  - its body is at most 60 lines (Checkstyle `MethodLength` passes for test sources);
  - it performs the same requests with the same inputs and makes exactly the same assertions, in the same order (HTML, then logs, then database, then session), now through private helpers; no assertion is removed or weakened;
  - the class still reports `Tests run: 14` and passes, before and after the change.

## Out of scope
- Slice 02 (`PRPs/quality-02-sonarcloud.md`): the SonarQube Cloud job, Sonar properties and exclusions, template literal ids, the `ProductSpecifications.escape` rename and the `java:S8786` test-regex rewrites.
- Everything in the roadmap's "Out of scope for the whole series" (AI review, FindSecBugs, formatting rules, branch protection, OSS plan).
- Any login feature work. A new login series will be planned on top of `main` after this slice merges; its slices must pass these gates (rule 13) and CI (rule 12).
- Refactoring the JPA all-args constructors of `Product` and `CustomerOrder` (A2).

## Decisions and assumptions
- **D1** (user decision, roadmap D1) $0 only: open-source Maven plugins, free GitHub Actions.
- **D2** (user decision, roadmap D2) Blocking from day one. Existing findings are fixed so CI is green.
- **D3** (user decision, roadmap D3) Checkstyle `maven-checkstyle-plugin` 3.6.0, `check` bound to `verify`, `includeTestSourceDirectory` true, `checkstyle.xml` at the repository root, with the lean "risky + messy" ruleset from the orchestrator's draft (Contracts).
- **D4** (user decision, roadmap D4) SpotBugs exclusions limited to the 8 listed false positives. CartView is fixed for real. Verified: the only producers are `CartService.java:83` (`List.of()`) and `CartService.java:118` (already `List.copyOf`). No code mutates the lists: the consumers are `CartController.java:31`, `CheckoutController.java:52`, the templates and `CartServiceTest` reads.
- **D5** (user decision, roadmap D9) Trunk only: the branch starts from `main` (d108ebb) and the PR goes into `main`. The CI build job is exactly the Contracts text. `main` d108ebb differs from 9f5fa53 only by the deleted `PRPs/ecommerce-web-app.md`, so all baselines and line references measured at 9f5fa53 still hold.
- **D6** (user decision) TDD per prp-format rule 4. The CartView change gets a RED task. The `placeOrder` change is a pure refactor with no new behaviour, so its RED equivalent is "the existing checkout tests pass before and after" (stated in Phase 1's Red line). T1.6 is a pure refactor of an existing test, so its RED equivalent is "`CheckoutFlowIntegrationTest` passes with 14 tests before and after". Config files (`pom.xml`, `checkstyle.xml`, `spotbugs-exclude.xml`, `ci.yml`) have no RED task.
- **A1** (assumption, orchestrator proposal) **ConstantName** accepts `^log$|^[A-Z][A-Z0-9]*(_[A-Z0-9]+)*$`, so `private static final Logger log` (the SLF4J convention used in `CheckoutService.java:35` and `FakePaymentGateway.java:22`) is allowed. Reason: a logger is not a value constant. Renaming to `LOG` in every class would be churn. Impact if wrong: a stricter user preference means renaming 2 fields and removing the alternative.
- **A2** (assumption, orchestrator proposal) **ParameterNumber** (max 7) uses `tokens = METHOD_DEF`, so constructors are exempt. Reason: JPA entities use all-args constructors by project convention (`Product.java:56` has 8 parameters, `CustomerOrder.java:89` has 16), and Spring constructor injection is also a constructor. Methods stay limited. Impact if wrong: a builder/parameter object refactor of both entities, which is not in this slice.
- **A3** (assumption, orchestrator proposal) **MethodLength** on `CheckoutService.placeOrder` (77 lines at `CheckoutService.java:66-143`) is fixed by extracting private methods (Contracts), not by raising the limit or suppressing. It is behaviour-preserving and guarded by the existing checkout tests. Impact if wrong: none functionally.
- **A4** (assumption) Checkstyle checks Java files only: `includeResources`/`includeTestResources` are `false`, and the Checker property is `fileExtensions = java`. Templates, SQL and properties are not Java style concerns, and `FileLength`/`LineLength` on resources would add noise that the Java-only baseline (6 violations) did not measure. Impact if wrong: resource files are not length-checked (accepted).
- **A5** (assumption, partly verified) Plugin versions:
  - Checkstyle plugin 3.6.0 (user choice) with the Checkstyle core **pinned to `com.puppycrawl.tools:checkstyle:10.26.1`** as a plugin dependency. The bundled core 9.3 cannot parse Java 21 pattern matching for switch or record patterns. The orchestrator verified that 3.6.0 + 10.26.1 with this ruleset parses all sources. Its run printed `You have 5 Checkstyle violations.` for main code only, because its `-Dcheckstyle.includeTestSourceDirectory=true` flag did not take effect. With the pom configuration (`includeTestSourceDirectory` true), the baseline is 6 (Contracts). Newer majors exist on Central (11.1.0, 12.3.1, 13.11.0, 14.5.0); 10.26.1 is chosen because it is the one verified here.
  - SpotBugs plugin 4.8.6.6 (the research baseline ran it on JDK 21).
  - JaCoCo 0.8.16 (on Central, but it has not run against this project yet; Phase 1's Verify checks `jacoco.xml`).

  Impact if wrong: see Gotchas (argLine).
- **A6** (assumption) SpotBugs runs with default effort and threshold, the configuration that produced the 12-finding baseline. FindSecBugs is not added. Impact if wrong: fewer patterns are checked.
- **A7** (assumption) The plugin configuration sits at **plugin level**, not only inside the execution, so the CLI `static` command (`checkstyle:check spotbugs:check`) uses the same config files as `verify`. Impact if wrong: the CLI would use the default Sun checks or no exclude filter and report spurious findings.
- **A8** (assumption; superseded by review fix R2 on 2026-12-01: `ci.yml` now runs push only on `main`, so feature branches get only pull_request runs) The branch is `feature/quality-01-static-gate`, following the prp-format naming rule `<prefix>/<series>-NN-<slug>`. The orchestrator uses this name when it creates the branch in Step 1, and the `branch:` frontmatter stays empty until `/prp-execution` sets it. The `feature` prefix (rather than `chore`) is chosen because `ci.yml` runs on push only for `main` and `feature/**`, so the branch also gets push runs that catch failures before the PR exists. No AC depends on the branch name. AC11 only requires the pull_request run. Impact if wrong: no push runs, and the PR run still proves AC11.

## Context
### Stack
- Spring Boot parent `4.1.2` (`pom.xml:5-10`), Java 21 (`pom.xml:30`). `pom.xml:104-111` has only `spring-boot-maven-plugin`. The Boot parent manages none of the Checkstyle, SpotBugs or JaCoCo plugin versions, so pin them. Pin the Checkstyle core too: plugin 3.6.0 with core `10.26.1` (A5).
- Maven wrapper: `mvnw.cmd` on Windows. CI uses `bash ./mvnw` because `mvnw` has file mode 644, and `.gitattributes:1` keeps it LF.
- Tests: JUnit 5, AssertJ, MockMvc. 220 tests, about 30 s on JDK 21.
- No `.github/` on `main`.

### Patterns to follow
- `src/test/java/com/example/ecommerce/cart/CartTest.java:1-23`: plain unit-test style (no Spring context, AssertJ `assertThat`/`assertThatThrownBy`) for `CartViewTest`.
- `src/main/java/com/example/ecommerce/cart/CartLine.java:5-6`: the record components needed to build `CartLine` values in tests (`productId, name, unitPrice, quantity, lineTotal, availableStock, insufficientStock`).
- `src/main/java/com/example/ecommerce/cart/CartView.java:9-15`: the record that gets the compact constructor.
- `src/main/java/com/example/ecommerce/checkout/CheckoutService.java:53-150`: `placeOrder` and the existing private static helper `blankToNull` (lines 145-150), the style for the new private helpers.
- `src/test/java/com/example/ecommerce/checkout/CheckoutFlowIntegrationTest.java:402-475`: the over-long test method refactored by T1.6. Its sections are already marked by the comments `// HTML` (423), `// Logs` (432), `// Database` (441) and `// Session` (455). The existing private static helpers `outputSince` and `body` (lines 120-127) show the helper style.

### Contracts

**CartView**
```java
public record CartView(List<CartLine> lines, BigDecimal subtotal, BigDecimal total, int itemCount,
                       List<String> notices, boolean checkoutAllowed) {
    public CartView {
        lines = List.copyOf(lines);
        notices = List.copyOf(notices);
    }
    public boolean isEmpty() { return lines.isEmpty(); } // unchanged
}
```
`List.copyOf` returns the same instance for an already-unmodifiable list. `CartService` never passes null.

Contingency: if SpotBugs still reports `EI_EXPOSE_REP` on the accessors, add `public List<CartLine> lines() { return List.copyOf(lines); }` and `public List<String> notices() { return List.copyOf(notices); }`. Never exclude CartView. If the contingency is used:
- AC5's expectations still hold: the source is not mirrored, the result is unmodifiable, and an empty view is empty.
- No test may assert instance identity between two `lines()` calls.
- Record the contingency in the Execution log.

**CartViewTest** (`src/test/java/com/example/ecommerce/cart/CartViewTest.java`, package `com.example.ecommerce.cart`)
- `viewShouldNotChangeWhenSourceListsChange()`: build from `new ArrayList<>(List.of(line))` and `new ArrayList<>(List.of("n"))`, then `clear()` both sources. Assert `lines()` has size 1 and `notices()` contains `"n"`.
- `listsShouldBeUnmodifiable()`: `assertThatThrownBy(() -> view.lines().add(line)).isInstanceOf(UnsupportedOperationException.class)`, and the same for `notices().add("x")`.
- Phase 3 adds `emptyViewShouldBeEmpty()` (`List.of()` inputs -> `isEmpty()` true, both lists empty) and `immutableInputsShouldKeepTheirContent()` (`List.of(a, b)` inputs -> same elements in the same order).
- A test `CartLine`: `new CartLine(1L, "Mug", new BigDecimal("5.00"), 2, new BigDecimal("10.00"), 10, false)`.

**CheckoutService.placeOrder refactor** (same class, same public signature, same Javadoc including the TODO; behaviour unchanged):
```java
@Transactional
public CustomerOrder placeOrder(CheckoutForm form, Map<Long, Integer> lines) {
    if (lines == null || lines.isEmpty()) {
        throw new EmptyCartException();
    }
    Map<Long, Product> products = lockProducts(lines);
    List<OrderItem> items = priceAndCheckStock(lines, products);   // all stock checks before any charge
    BigDecimal subtotal = subtotalOf(items);
    BigDecimal total = subtotal.setScale(2, RoundingMode.HALF_UP);
    String orderNumber = UUID.randomUUID().toString();
    PaymentResult result = charge(orderNumber, total, form);       // throws PaymentProcessingException / PaymentDeclinedException
    decrementStock(lines, products);
    CustomerOrder order = newPaidOrder(orderNumber, form, subtotal, total, result);
    items.forEach(order::addItem);
    return orderRepository.save(order);
}
private Map<Long, Product> lockProducts(Map<Long, Integer> lines)                       // body of lines 72-73
private static List<OrderItem> priceAndCheckStock(Map<Long, Integer> lines, Map<Long, Product> products) // loop of lines 76-94, same messages and order
private static BigDecimal subtotalOf(List<OrderItem> items)                              // ZERO.setScale(2, HALF_UP) + sum of getLineTotal()
private PaymentResult charge(String orderNumber, BigDecimal total, CheckoutForm form)    // lines 98-118: CardDetails, PaymentRequest, try/catch, both log statements verbatim, decline check
private static void decrementStock(Map<Long, Integer> lines, Map<Long, Product> products) // lines 120-122
private CustomerOrder newPaidOrder(String orderNumber, CheckoutForm form, BigDecimal subtotal,
                                   BigDecimal total, PaymentResult result)              // constructor call of lines 124-140
```
Keep the comment "Never log the exception message or stack trace..." on the catch block. The `subtotalOf` sum equals the original running sum, because each `lineTotal` already has scale 2.

**checkstyle.xml** (repository root; DOCTYPE `-//Checkstyle//DTD Checkstyle Configuration 1.3//EN`, `https://checkstyle.org/dtds/configuration_1_3.dtd`):
- `Checker`: properties `severity=error` and `fileExtensions=java`. Children `FileLength` (max 500) and `LineLength` (max 160).
- `TreeWalker` children:
  - Imports and empty code: `AvoidStarImport`, `RedundantImport`, `UnusedImports`, `EmptyBlock`, `EmptyCatchBlock`.
  - Logic and control flow: `EqualsHashCode`, `MissingSwitchDefault`, `FallThrough`, `InnerAssignment`, `ModifiedControlVariable`, `StringLiteralEquality`, `SimplifyBooleanExpression`, `SimplifyBooleanReturn`.
  - Statements and braces: `OneStatementPerLine`, `MultipleVariableDeclarations`, `NeedBraces`.
  - Size and complexity: `MethodLength` (max 60), `ParameterNumber` (max 7, `ignoreOverriddenMethods=true`, `tokens=METHOD_DEF`, with the A2 comment), `NestedIfDepth` (max 3), `NestedTryDepth` (max 2), `CyclomaticComplexity` (max 12).
  - Naming: `TypeName`, `MethodName`, `ConstantName` (`format=^log$|^[A-Z][A-Z0-9]*(_[A-Z0-9]+)*$`, with the A1 comment), `MemberName`, `ParameterName`, `LocalVariableName`, `StaticVariableName`, `PackageName`.
- No other modules.

**Checkstyle baseline at 9f5fa53 / d108ebb (plugin 3.6.0 + core 10.26.1, Contracts ruleset, main + test sources)**: exactly 6 violations, 5 in main code and 1 in test code. The orchestrator's original run printed `You have 5 Checkstyle violations.` because its CLI test-source flag did not take effect. The 6th was found during execution with the pom configuration and verified.
- `catalog/Product.java:56` ParameterNumber (8): fixed by A2.
- `order/CustomerOrder.java:89` ParameterNumber (16): fixed by A2.
- `checkout/CheckoutService.java:35` ConstantName `log`: fixed by A1.
- `payment/FakePaymentGateway.java:22` ConstantName `log`: fixed by A1.
- `checkout/CheckoutService.java:66` MethodLength (77): fixed by A3 (T1.2).
- `src/test/java/com/example/ecommerce/checkout/CheckoutFlowIntegrationTest.java:404` MethodLength (71) on `cardDataShouldNotAppearInLogsDatabaseSessionOrHtml`: fixed by T1.6.

**CheckoutFlowIntegrationTest refactor (T1.6)**: change only this file and only this method, plus new private helpers in the same class.
- The test method keeps the same name, the `CapturedOutput output` parameter, the `secrets` list, the setup (`addToCart(laptopId, 1)`) and the three requests (invalid, declined, successful, then the confirmation GET), in the same order.
- It then calls these helpers, in this order:
```java
private static void assertNoSecretsInHtml(List<String> secrets, String invalid, String declined, String confirmation) // body of lines 424-430
private static void assertNoSecretsInLogs(String logs, List<String> secrets)  // body of lines 434-439 (incl. contains("Fake charge") and CVV_TOKEN)
private void assertNoSecretsInDatabase(List<String> secrets)                  // body of lines 442-453 (uses jdbc)
private void assertNoSecretsInSession(List<String> secrets) throws IOException // body of lines 456-474 (uses session, CVV_TOKEN)
```
- `java.io.IOException` is not yet imported (only `ByteArrayOutputStream` and `ObjectOutputStream`, lines 15-16). Add `import java.io.IOException;` in the `java.io` group. That is the only import change.
- The test method computes `String logs = outputSince(output, logOffset);` after the `assertNoSecretsInHtml(...)` call and before `assertNoSecretsInLogs(logs, secrets)`, exactly where line 433 computes it today.
- Every `assertThat` line, every `.as(...)` description and both explanatory comments ("Boundary-aware ...") move unchanged into the helpers.
- Each section comment (`// HTML`, `// Logs`, `// Database`, `// Session: Java-serialize every attribute and scan the bytes.`) moves into its helper as the helper's first line.
- No new assertions. No change to any other test method, to the class annotations or to `setUp`.
- The class keeps 14 `@Test` methods.
- Helper names may differ only if Checkstyle naming requires it, which it should not.

**SpotBugs exclude file** (`spotbugs-exclude.xml`, repository root, `<FindBugsFilter>`). A header comment says new entries need a D/A entry via /prp-plan and must never match whole packages. Each Match is `<Bug pattern/>` + `<Class name/>` + `<Field name/>` (rows 1-7) or `<Method name="getOrder"/>` (row 8), preceded by its reason comment:

| # | Pattern | Class | Field / Method | Reason |
|---|---|---|---|---|
| 1 | EI_EXPOSE_REP2 | `com.example.ecommerce.cart.CartController` | `cartService` | Spring-injected singleton collaborator; sharing the reference is the point of DI |
| 2 | EI_EXPOSE_REP2 | `com.example.ecommerce.cart.CartService` | `cart` | Spring-injected session-scoped `Cart` proxy |
| 3 | EI_EXPOSE_REP2 | `com.example.ecommerce.checkout.CheckoutController` | `cart` | as 2 |
| 4 | EI_EXPOSE_REP2 | `com.example.ecommerce.checkout.CheckoutController` | `cartService` | as 1 |
| 5 | EI_EXPOSE_REP2 | `com.example.ecommerce.checkout.CheckoutController` | `placedOrders` | Spring-injected session-scoped `PlacedOrders` proxy |
| 6 | EI_EXPOSE_REP2 | `com.example.ecommerce.config.GlobalModelAdvice` | `cart` | as 2 |
| 7 | EI_EXPOSE_REP2 | `com.example.ecommerce.order.OrderService` | `placedOrders` | as 5 |
| 8 | EI_EXPOSE_REP | `com.example.ecommerce.order.OrderItem` | method `getOrder` | JPA bidirectional back-reference to the managed parent; copying would break the persistence context |

If a `<Field>` element does not suppress its finding, drop that row's Field element (class + pattern only) and note it in the Execution log.

SpotBugs baseline at 9f5fa53 (research, 4.8.6.6, JDK 21): 12 findings, all Medium. That is the 8 above plus CartView's 4: EI_EXPOSE_REP2 on the `lines`/`notices` constructor parameters and EI_EXPOSE_REP on `lines()`/`notices()`.

**pom.xml additions**
- `<properties>`: `checkstyle-plugin.version` 3.6.0, `checkstyle.version` 10.26.1, `spotbugs-plugin.version` 4.8.6.6, `jacoco-plugin.version` 0.8.16.
- `<build><plugins>`, after `spring-boot-maven-plugin` (`pom.xml:106-109`), in this order:
  1. `org.jacoco:jacoco-maven-plugin`: executions `prepare-agent` (goal `prepare-agent`) and `report` (goal `report`, phase `verify`).
  2. `org.apache.maven.plugins:maven-checkstyle-plugin`: plugin-level `<configuration>` with `configLocation` `${project.basedir}/checkstyle.xml`, `includeTestSourceDirectory` true, `includeResources` false, `includeTestResources` false, `consoleOutput` true, `failOnViolation` true, `violationSeverity` error. Plugin `<dependencies>`: `com.puppycrawl.tools:checkstyle:${checkstyle.version}` (the core pin, A5). Execution `checkstyle-check`, goal `check`, phase `verify`.
  3. `com.github.spotbugs:spotbugs-maven-plugin`: plugin-level `<configuration>` with `excludeFilterFile` `${project.basedir}/spotbugs-exclude.xml` and `failOnError` true. Execution `spotbugs-check`, goal `check` (default phase `verify`).

**`.github/workflows/ci.yml`**: write exactly this text (authoritative; blob SHA `4a3165be7b102798d282631909bb49050989d84f` when written as specified) with blank lines between top-level blocks and one blank line between the steps, LF line endings, and exactly one LF after the last line (`retention-days: 7`):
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
  build:
    name: Build and test (JDK 21)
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

      - name: Build and run all tests
        run: bash ./mvnw -B -ntp verify

      - name: Upload test reports on failure
        if: failure()
        uses: actions/upload-artifact@ea165f8d65b6e75b540449e92b4886f43607fa02 # v4.6.2
        with:
          name: surefire-reports
          path: target/surefire-reports/
          retention-days: 7
```

### Gotchas
- **Phase builds green (v6 layout):** Phase 1 commits only code and test fixes (T1.0, T1.1, T1.2, T1.6). Phase 2 commits the gate (T1.3, T1.4, T1.5) and `ci.yml` (T2.1).
  - The gate therefore lands only on top of all six baseline fixes, so neither commit is red.
  - The first execution attempt already left T1.3-T1.5 in the working tree, uncommitted. That is why Phase 1's Verify runs with the gate active: it proves Phase 1's code passes the gate before Phase 1 is committed.
  - At commit time, stage only the Phase 1 paths (`git add <paths>`), never `git add -A`.
- **Plugin order:** `verify` runs the plugins in declaration order: JaCoCo report, then Checkstyle, then SpotBugs. The first failing check stops the build, so fix the findings and re-run.
- **JaCoCo argLine:** `prepare-agent` sets the `argLine` property that surefire uses. If the Boot 4.1.2 parent sets its own surefire `<argLine>`, the agent is ignored and `jacoco.xml` is missing (Phase 1 Verify catches this). Diagnose with `.\mvnw.cmd help:effective-pom`, then set surefire `<argLine>@{argLine} <existing value></argLine>`. With `-DskipTests` the JaCoCo report is skipped ("missing execution data file"). That is expected.
- **Checkstyle core version:** `maven-checkstyle-plugin` 3.6.0 bundles Checkstyle core 9.3, which cannot parse Java 21 pattern matching for switch or record patterns. So T1.5 pins core `10.26.1` as a plugin dependency (verified: it parses all sources; the baseline is 6 violations, see Contracts). Never exclude files to dodge parse errors.
- **Console strings:** Checkstyle prints `You have N Checkstyle violations.` (format verified with N=5), so success is `You have 0 Checkstyle violations.`. SpotBugs success prints `BugInstance size is 0` and `Error size is 0`. Failure prints `Total bugs: N` and then `BUILD FAILURE`. Fallback evidence, if a success string is not printed:
  - Checkstyle (AC1): `BUILD SUCCESS` plus no `[ERROR]` or `[WARN]` lines from `maven-checkstyle-plugin`.
  - SpotBugs (AC3): `BUILD SUCCESS` plus no `Total bugs` line.
  - Record the fallback used in the Execution log.
- **Test plan cells:** in the Test plan table, `\|` is a Markdown escape. Type it as a plain `|` in the actual PowerShell regex.
- **CI file line endings and the blob check:**
  - `.gitattributes` has rules only for `mvnw` and `*.cmd` (`.gitattributes:1-2`), not for `*.yml`, and `core.autocrlf=true` on this machine.
  - Write `ci.yml` with LF line endings and exactly one trailing LF.
  - AC8 compares the **index blob**: `git add .github/workflows/ci.yml`, then `git rev-parse :.github/workflows/ci.yml`. That blob is exactly what gets committed. With `core.autocrlf=true`, `git add` normalises CRLF to LF, so the index blob does not depend on how the working file is checked out later (Git may check it out as CRLF).
  - The Contracts text is authoritative and hashes to `4a3165be7b102798d282631909bb49050989d84f` (was `50a77013...` before review fix R1/R2). It has one blank line between the steps inside `steps:`; v5 fixed this after the orchestrator compared the real blob.
  - Pre-add check: `git hash-object .github/workflows/ci.yml` applies the same autocrlf conversion and must print the same SHA.
  - If the SHA differs, compare the file with the Contracts text once and fix it byte for byte (LF endings, one trailing LF). If a byte-exact LF copy still differs, do not keep editing: set `status: blocked` and report both SHAs.
  - `git config core.safecrlf` is unset on this machine (verified by the orchestrator). The `LF will be replaced by CRLF` warning on `git add` is expected and harmless. If `core.safecrlf` were `true`, stage with `git -c core.safecrlf=false add .github/workflows/ci.yml`.
- **LineLength placement:** `LineLength` and `FileLength` must be direct children of `Checker`, not `TreeWalker` (Checkstyle 8.24 and later). Source: https://checkstyle.org/checks/sizes/linelength.html
- **SpotBugs check:** `check` runs the analysis itself; the research baseline ran `...:4.8.6.6:check` directly. It analyses main classes only (`includeTests` defaults to false).
- **CI file:** `ci.yml` must be exactly the Contracts text (AC8). Do not add or rename anything; slice 02 appends the Sonar job.
- **Login work:** a new login series will be planned on top of `main` after this slice merges. Its slices must pass these gates (rule 13) and CI (rule 12).
- **Local JDK:** local runs need JDK 21: `$env:JAVA_HOME = "C:\Program Files\Java\jdk-21"` (PowerShell). Flyway "401" repository warnings in the test log are noise.
- **`gh pr checks`:** it always lists the pull_request run of `Build and test (JDK 21)`. Since review fix R2, push runs only on `main`, so a PR lists just the pull_request run. Every listed run must pass.

## Commands
| Purpose | Command | Baseline |
|---|---|---|
| build + tests (+ Checkstyle, SpotBugs, JaCoCo after T1.5) | `.\mvnw.cmd -B -ntp verify` (CI: `bash ./mvnw -B -ntp verify`) | passes: 220 tests, 0 failures (research run, JDK 21). No static checks wired yet |
| static | `.\mvnw.cmd -B -ntp compile checkstyle:check spotbugs:check` (Git Bash/CI: `bash ./mvnw -B -ntp compile checkstyle:check spotbugs:check`) | not runnable before T1.5 (plugins not in the pom). Baselines: Checkstyle plugin 3.6.0 + core 10.26.1 with the Contracts ruleset, main + test sources -> 6 violations (Contracts); `.\mvnw.cmd -DskipTests compile com.github.spotbugs:spotbugs-maven-plugin:4.8.6.6:check` finds 12 (research) |
| focused tests | `.\mvnw.cmd -B -ntp test "-Dtest=Checkout*"`, `.\mvnw.cmd -B -ntp test "-Dtest=CartViewTest"` and `.\mvnw.cmd -B -ntp test "-Dtest=CheckoutFlowIntegrationTest"` (quoted for PowerShell) | run during execution: `Checkout*` 80/80 before and after T1.2; CartViewTest 2 failures at RED (Execution log). `CheckoutFlowIntegrationTest` has 14 `@Test` methods |
| coverage file | `Test-Path .\target\site\jacoco\jacoco.xml` | not run (no JaCoCo at base) |
| ci.yml content check (blob-exact) | `git add .github/workflows/ci.yml`; `git rev-parse :.github/workflows/ci.yml` (after the commit: `git rev-parse HEAD:.github/workflows/ci.yml`) must print `4a3165be7b102798d282631909bb49050989d84f` (Git Bash: prefix with `MSYS_NO_PATHCONV=1`) | expected SHA computed earlier from an identical file. The file is created in T2.1 |
| PR checks | `gh pr checks <PR>` | n/a (no CI at base) |

## Run the app
Not needed: no AC uses runtime evidence of the running app. Every check is a build, a test, a static check or a CI read.

## Phases

Layout since v6: task numbers T1.0-T1.5 are kept from v5 because they were already implemented in the working tree. T1.3-T1.5 now belong to Phase 2, and T1.6 is new. Total: 11 tasks.

### Phase 1: Code and test fixes for the baseline findings
**Agent:** backend-developer (T1.0 by test-writer). T1.6 is a behaviour-preserving refactor of an existing test, done by backend-developer under the explicit rules in Contracts "CheckoutFlowIntegrationTest refactor": no assertion removed, weakened or reordered.
**Depends on:** none
**Red:** T1.0 (test-writer) -> `CartViewTest.viewShouldNotChangeWhenSourceListsChange` and `CartViewTest.listsShouldBeUnmodifiable` compile and **fail on assertions**: the source mutation is visible, and `add` does not throw on an `ArrayList`. The two refactors have no new behaviour, so their RED equivalents are:
- T1.2: the existing checkout tests pass before the change (baseline 220 green) and again after it.
- T1.6: `CheckoutFlowIntegrationTest` passes with 14 tests before and after.
**Verify:** run on the working tree, which already holds T1.3-T1.5 uncommitted, so the gate is active.
0. Confirm the gate is present.
   - `git status --porcelain -- pom.xml checkstyle.xml spotbugs-exclude.xml` must show ` M pom.xml`, `?? checkstyle.xml` and `?? spotbugs-exclude.xml`.
   - `Select-String pom.xml '<includeTestSourceDirectory>true'` must match.
   - If not, do T1.3-T1.5 per Contracts first (uncommitted), then continue.
1. `.\mvnw.cmd -B -ntp test "-Dtest=CheckoutFlowIntegrationTest"` -> `Tests run: 14, Failures: 0, Errors: 0`.
2. `.\mvnw.cmd -B -ntp verify` -> BUILD SUCCESS, at least 222 tests, 0 failures/errors, `You have 0 Checkstyle violations.` (test sources included), `BugInstance size is 0`. Log the Checkstyle line in the Execution log.
3. `.\mvnw.cmd -B -ntp compile checkstyle:check spotbugs:check` -> BUILD SUCCESS.
4. Commit **only** `src/test/java/com/example/ecommerce/cart/CartViewTest.java`, `src/main/java/com/example/ecommerce/cart/CartView.java`, `src/main/java/com/example/ecommerce/checkout/CheckoutService.java` and `src/test/java/com/example/ecommerce/checkout/CheckoutFlowIntegrationTest.java`, staged by path.
5. Prove the commit alone is green: `git worktree add ..\qa-p1 HEAD`; in `..\qa-p1` run `.\mvnw.cmd -B -ntp test` -> 222 tests, 0 failures, 0 errors; then `git worktree remove ..\qa-p1`. Record the result in the Execution log.

- [x] **T1.0** TEST `src/test/java/com/example/ecommerce/cart/CartViewTest.java`: CREATE with the two tests from Contracts "CartViewTest" (`viewShouldNotChangeWhenSourceListsChange`, `listsShouldBeUnmodifiable`). Pattern: `src/test/java/com/example/ecommerce/cart/CartTest.java:1-23`. Run `.\mvnw.cmd -B -ntp test "-Dtest=CartViewTest"`. Expected red: `Tests run: 2, Failures: 2`, both AssertJ assertion failures (`AssertionError`; the ArrayList is passed through unchanged), with no compilation errors. Covers: AC5
- [x] **T1.1** MODIFY `src/main/java/com/example/ecommerce/cart/CartView.java`: add the compact constructor from Contracts and keep `isEmpty()`. T1.0's tests turn green. Covers: AC5, AC3
- [x] **T1.2** MODIFY `src/main/java/com/example/ecommerce/checkout/CheckoutService.java`: extract the private methods from Contracts "CheckoutService.placeOrder refactor" so `placeOrder` is at most 60 lines. Keep the Javadoc, the TODO, both log statements verbatim, exception types and messages, and the order of side effects. Run `.\mvnw.cmd -B -ntp test "-Dtest=Checkout*"` before and after the change; all checkout tests must pass both times (record both summaries in the Execution log). Covers: AC6, AC1
- [x] **T1.6** MODIFY `src/test/java/com/example/ecommerce/checkout/CheckoutFlowIntegrationTest.java`: split `cardDataShouldNotAppearInLogsDatabaseSessionOrHtml` (line 404, 71 lines) into the four private helpers from Contracts "CheckoutFlowIntegrationTest refactor", so the method is at most 60 lines.
  - Same inputs and requests; identical assertions, descriptions and order. Change nothing else in the file.
  - Run `.\mvnw.cmd -B -ntp test "-Dtest=CheckoutFlowIntegrationTest"` before and after; both must show `Tests run: 14, Failures: 0, Errors: 0`. Record both summaries in the Execution log, together with the final `You have 0 Checkstyle violations.` (tests included) from the Phase Verify.
  - This is the only sanctioned edit to a pre-existing test file in this slice.

  Covers: AC12, AC1, AC9

### Phase 2: Static gate wiring and the CI pipeline
**Agent:** general-developer
**Depends on:** Phase 1
**Red:** none (config-only phase: Checkstyle/SpotBugs/JaCoCo configuration and a workflow file have no unit-testable behaviour; they are proven by the build output, the negative checks in T3.2, the CI run and the blob check against the Contracts text).
**Existing files:** `spotbugs-exclude.xml`, `checkstyle.xml` and the `pom.xml` changes (T1.3-T1.5) already exist, uncommitted, from the first attempt. Check them against Contracts and change only what deviates, then run Verify. Do not recreate them and do not add the plugins a second time. T2.1 (`ci.yml`) is new.
**Verify:**
1. `.\mvnw.cmd -B -ntp verify` -> BUILD SUCCESS, at least 222 tests, `You have 0 Checkstyle violations.`, `BugInstance size is 0`.
2. `.\mvnw.cmd -B -ntp compile checkstyle:check spotbugs:check` -> BUILD SUCCESS.
3. `Test-Path .\target\site\jacoco\jacoco.xml` -> `True`.
4. `git hash-object .github/workflows/ci.yml` -> `4a3165be7b102798d282631909bb49050989d84f`. Then `git add .github/workflows/ci.yml`; `git rev-parse :.github/workflows/ci.yml` -> the same SHA (Git Bash: prefix with `MSYS_NO_PATHCONV=1`). The Contracts text is authoritative. If a byte-exact LF copy of it still hashes differently, do not keep editing: set `status: blocked` and report both SHAs (Gotchas).
5. Commit `spotbugs-exclude.xml`, `checkstyle.xml`, `pom.xml` and `.github/workflows/ci.yml`.

- [x] **T1.3** CREATE `spotbugs-exclude.xml` (repository root): the header comment plus the 8 commented Match entries from Contracts. Covers: AC4, AC3
- [x] **T1.4** CREATE `checkstyle.xml` (repository root): exactly the modules and properties from Contracts "checkstyle.xml". The A1 reason comment sits on the line **directly above** the ConstantName `<property name="format" .../>` line, and the A2 reason comment directly above the ParameterNumber `<property name="tokens" value="METHOD_DEF"/>` line, so that `-Context 3,0` shows them. Write one `<module>` element per line (never two on one line), so the AC2 per-line `Select-String` lists every module. Covers: AC2, AC1
- [x] **T1.5** MODIFY `pom.xml`: add the four version properties and the JaCoCo, Checkstyle (with the `com.puppycrawl.tools:checkstyle:${checkstyle.version}` plugin dependency) and SpotBugs plugins as in Contracts "pom.xml additions" (plugin-level configuration, A7). Run the Phase Verify. If `jacoco.xml` is missing, apply the argLine fix (Gotchas). If any Checkstyle or SpotBugs finding remains, fix it in this phase: use the CartView contingency or the Field-less Match. Never add a new rule exception or exclusion without a D/A entry via /prp-plan. Covers: AC1, AC3, AC7, AC10
- [x] **T2.1** CREATE `.github/workflows/ci.yml`: exactly the text in Contracts "`.github/workflows/ci.yml`", character for character, with LF line endings, exactly one trailing LF and no secrets. Covers: AC8, AC10, AC11

### Phase 3: Edge cases, regression and evidence
**Agent:** test-writer
**Depends on:** Phase 2
**Verify:** `.\mvnw.cmd -B -ntp verify` -> BUILD SUCCESS, at least 224 tests, 0 failures/errors, 0 Checkstyle violations, `BugInstance size is 0`. `.\mvnw.cmd -B -ntp compile checkstyle:check spotbugs:check` -> BUILD SUCCESS.

- [x] **T3.1** MODIFY `src/test/java/com/example/ecommerce/cart/CartViewTest.java`: add `emptyViewShouldBeEmpty` and `immutableInputsShouldKeepTheirContent` (Contracts). Covers: AC5, AC9
- [x] **T3.2** RUN the local regression and negative checks:
  1. Run the Phase Verify and capture the test summary, `You have 0 Checkstyle violations.`, `BugInstance size is 0` / `Error size is 0`, and `Test-Path .\target\site\jacoco\jacoco.xml` plus `Select-String -Path .\target\site\jacoco\jacoco.xml -Pattern 'com/example/ecommerce' -Quiet` (both `True`).
  2. Checkstyle negative check: add `import java.util.*;` to `src/main/java/com/example/ecommerce/EcommerceApplication.java`, run `.\mvnw.cmd -B -ntp -DskipTests verify` (expect `AvoidStarImport` and BUILD FAILURE), then restore with `git checkout -- src/main/java/com/example/ecommerce/EcommerceApplication.java`.
  3. SpotBugs negative check: delete the CartView compact constructor, run `.\mvnw.cmd -B -ntp -DskipTests verify` (expect `Total bugs: N` naming CartView and BUILD FAILURE), then restore with `git checkout -- src/main/java/com/example/ecommerce/cart/CartView.java`.
  4. Re-run the Phase Verify.

  The restore targets (`EcommerceApplication.java`, `CartView.java`) are committed at this point (Phases 1-2). `git checkout -- <file>` resets only those two files, and T3.1's uncommitted `CartViewTest.java` changes are not touched.

  Covers: AC1, AC3, AC6, AC7, AC9
- [x] **T3.3** RUN the CI evidence after the PR is opened:
  1. `gh pr checks <PR>`: the pull_request run of `Build and test (JDK 21)` passes. A push run, if listed, also passes.
  2. `git rev-parse HEAD:.github/workflows/ci.yml` prints `4a3165be7b102798d282631909bb49050989d84f` (Git Bash: prefix with `MSYS_NO_PATHCONV=1`). If not, fix the file to match the Contracts text (LF) and push.
  3. `Select-String -Path .github\workflows\ci.yml -Pattern 'secrets\.'`: no output. `Select-String -Path .github\workflows\ci.yml -Pattern 'uses:'`: only the three actions in AC10.
  4. Static review of the config files with the AC2 and AC4 commands from the Test plan.
  5. If CI fails: read `gh run view --job <job-id> --log`, fix in code, push.

  Covers: AC2, AC4, AC8, AC10, AC11

## Test plan
| AC | Test type | Test file | What it proves | Evidence | Evidence steps and expected result |
|---|---|---|---|---|---|
| AC1 | build check | `checkstyle.xml`, `pom.xml` (via T3.2) | Checkstyle runs in verify on main and test sources and blocks | cli-output | `.\mvnw.cmd -B -ntp verify` -> `You have 0 Checkstyle violations.` (or the Gotchas fallback), BUILD SUCCESS. Test sources are in scope: `Select-String -Path pom.xml -Pattern '<includeTestSourceDirectory>true'` -> one match. Negative: temporary `import java.util.*;` -> `AvoidStarImport`, BUILD FAILURE. File restored |
| AC2 | config review | `checkstyle.xml` | Lean ruleset exactly as contracted | cli-output | `Select-String -Path checkstyle.xml -Pattern '<module name="(\w+)"' -AllMatches \| ForEach-Object { $_.Matches.Groups[1].Value }` -> exactly `Checker`, `FileLength`, `LineLength`, `TreeWalker` and the 29 TreeWalker modules of Contracts, nothing else. `Select-String -Path checkstyle.xml -Pattern 'METHOD_DEF\|\^log\$' -Context 3,0` -> both deviations, each with a comment above |
| AC3 | build check | `pom.xml`, `spotbugs-exclude.xml` (via T3.2) | SpotBugs clean and blocking | cli-output | Verify output has `BugInstance size is 0` and `Error size is 0` (or the Gotchas fallback: BUILD SUCCESS and no `Total bugs`). Negative: compact constructor removed -> `Total bugs: N` naming CartView, BUILD FAILURE. File restored |
| AC4 | config review | `spotbugs-exclude.xml` | Exclusions narrow and documented | cli-output | `(Select-String -Path spotbugs-exclude.xml -Pattern '<Match>').Count` -> `8`. `Select-String -Path spotbugs-exclude.xml -Pattern '<Bug pattern=\|<Class name=\|<Field name=\|<Method name='` -> exactly the Contracts table (7x EI_EXPOSE_REP2, 1x EI_EXPOSE_REP). `Select-String -Path spotbugs-exclude.xml -Pattern 'CartView'` -> no output. `(Select-String -Path spotbugs-exclude.xml -Pattern '<!--').Count` -> at least 9 |
| AC5 | unit | `src/test/java/com/example/ecommerce/cart/CartViewTest.java` | Defensive copies, unmodifiable lists, empty view | tests-only (internal value object; no user-visible change) | The 4 tests pass. T1.0 showed the first two failing before T1.1 (recorded in the Execution log) |
| AC6 | unit + integration (existing) | `CheckoutServiceTest`, `CheckoutFlowIntegrationTest`, `CheckoutConcurrencyTest`, `CheckoutGatewayErrorIntegrationTest`, `CheckoutFormValidationTest` | Refactor preserves behaviour; MethodLength satisfied | tests-only (pure refactor; behaviour proven by unchanged existing tests) | Those tests pass before T1.2 and after it. Checkstyle reports no `MethodLength` |
| AC7 | build check | `pom.xml` (via T3.2) | JaCoCo XML produced | cli-output | `Test-Path .\target\site\jacoco\jacoco.xml` -> `True`. `Select-String ... -Pattern 'com/example/ecommerce' -Quiet` -> `True` |
| AC8 | CI config | `.github/workflows/ci.yml` | Exactly the Contracts text; runs verify | cli-output | `git rev-parse HEAD:.github/workflows/ci.yml` -> `4a3165be7b102798d282631909bb49050989d84f` (Git Bash: `MSYS_NO_PATHCONV=1` prefix) |
| AC9 | full suite | all tests (via T3.2) | No regressions | cli-output | `Tests run: N, Failures: 0, Errors: 0` with N >= 224, BUILD SUCCESS |
| AC10 | config review | `.github/workflows/ci.yml`, `pom.xml` | $0, no secrets | cli-output | `Select-String -Path .github\workflows\ci.yml -Pattern 'secrets\.'` -> no output. `Select-String -Path .github\workflows\ci.yml -Pattern 'uses:'` -> only `actions/checkout`, `actions/setup-java`, `actions/upload-artifact`, each pinned to a commit SHA |
| AC11 | CI | `.github/workflows/ci.yml` | CI green on this PR | cli-output | `gh pr checks <PR>` -> the pull_request run of `Build and test (JDK 21)` passes. |
| AC12 | integration (existing, refactored) | `src/test/java/com/example/ecommerce/checkout/CheckoutFlowIntegrationTest.java` | Test refactor keeps coverage; MethodLength satisfied for test sources | cli-output | `.\mvnw.cmd -B -ntp test "-Dtest=CheckoutFlowIntegrationTest"` -> `Tests run: 14, Failures: 0, Errors: 0`, before and after T1.6 (Execution log). `Compare-Object ((git show main:src/test/java/com/example/ecommerce/checkout/CheckoutFlowIntegrationTest.java) -match 'assertThat' \| % Trim) (Select-String -Path src\test\java\com\example\ecommerce\checkout\CheckoutFlowIntegrationTest.java -Pattern 'assertThat' \| % { $_.Line.Trim() }) -SyncWindow 0` -> no output (the same `assertThat` lines in the same order). `git diff --stat main -- src/test` -> only `CheckoutFlowIntegrationTest.java` and `CartViewTest.java`. Verify reports no `MethodLength` |

## Edge cases and errors
- A Checkstyle violation or SpotBugs finding in this slice's own new code (CartViewTest, the refactored CheckoutService, the new test helpers) -> fix it in the same phase (rule 13), never suppress it (T1.5, A3).
- `CyclomaticComplexity` or `NestedIfDepth` flags a new helper -> split it further. The limits stay (D3).
- `jacoco.xml` is missing -> argLine fix (Gotchas, T1.5).
- A `<Field>` filter does not match -> Field-less Match for that row (Contracts).
- SpotBugs still flags CartView accessors -> explicit copying accessors (Contracts). No exclusion.
- A tests-included Checkstyle run flags test code -> fix the test code by a behaviour-preserving refactor. The baseline has exactly 1 test-code violation, handled by T1.6. Any further test-code finding is a PLAN_DEFECT: stop and re-plan, and never edit other pre-existing tests ad hoc.
- CI fails while local passes (line endings, `bash ./mvnw`) -> read `gh run view --job <job-id> --log`. `.gitattributes:1` keeps `mvnw` LF, and CI calls it through `bash`.
- `List.copyOf` receives a null element -> NPE. This cannot happen, because `CartService` builds both lists from non-null values (`CartService.java:83`, `:118`).

## Rollback
Revert the PR's merge commit on `main`. That removes the plugins, the config files, `ci.yml`, the CartView constructor and the refactor. All of it is behaviour-neutral, with no data migration and nothing irreversible.

## Revision log
- v1 2026-12-01: initial draft. Created from the standalone `PRPs/ci-quality-gates.md` v3 (reviewed PASS) when the new Checkstyle requirement, TDD (rule 4) and static checks (rule 13) pushed it over 12 tasks. The SpotBugs, JaCoCo and CI-build parts are carried over. Checkstyle (D3, A1-A4), the placeOrder refactor (A3) and the RED task (T1.0) are added. The Sonar parts move to slice 02.
- v2 2026-12-01: prp-reviewer round 1 (NEEDS_CHANGES).
  - B1: AC11, the `gh pr checks` Gotcha, T3.3 and the Test plan now require only the pull_request run (a push run, if listed, also passes). A8 records the `feature/quality-01-static-gate` branch name and why, with no AC depending on it.
  - B2: AC8, the Phase 2 Verify, T3.3, the Commands row and the Test plan now use a blob-exact check (`git add` + `git rev-parse :path` / `HEAD:path` vs `git rev-parse origin/feature/login-01-signup:path`). The index blob was chosen because `core.autocrlf=true` normalises on add (Gotcha). T2.1 requires LF and exactly one trailing LF.
  - Non-blocking: Gotcha that `\|` in Test plan cells means `|`; focused-test commands for T1.0 (RED: 2 assertion failures) and T1.2 (before/after); Checkstyle core 10.26.1 pinned in T1.5, Stack, A5 and Contracts (bundled 9.3 cannot parse Java 21 patterns); login-merge note (feature/login == main, later login slices need the static row); CartView contingency effect on AC5 tests; the console-string format marked verified.
  - Task count unchanged (10).
- v3 2026-12-01: prp-reviewer round 2 (PASS, 8), non-blocking fixes.
  1. AC8, the Commands row, the Phase 2 Verify, T3.3 and the Test plan pin the canonical blob SHA `50a77013f7471626a94a99531e8e0fa9aa655f00`, with blocked + ask the user if PR #7's blob differs or the branch is gone (never chase it).
  2. Console-string fallbacks added (Gotchas, AC1/AC3 rows).
  3. T1.4 puts each reason comment directly above the deviating `<property>` line.
  4. The AC1 row checks `<includeTestSourceDirectory>true` in `pom.xml`.
  5. A8 says the orchestrator uses the branch name in Step 1; `branch:` stays empty.
  - `confidence: 8`. Task count unchanged (10).
- v4 2026-12-01: repository cleaned (PR #7 closed, all non-main branches deleted), and prp-format now uses "Branching: trunk only".
  - `base_commit` is d108ebb (application code identical to 9f5fa53, so the baselines and line references still hold, D5). `confidence` is cleared.
  - AC8, the Phase 2 Verify, T3.3, the Commands row and the Test plan now check only that the committed blob equals `50a77013f7471626a94a99531e8e0fa9aa655f00` (the Contracts text with LF). On mismatch, fix the file. The PR #7 fetch/compare and the "blocked if PR #7 differs" rule are removed. AC8 now says "exactly the Contracts text".
  - All login/PR #7 merge notes are replaced by one line: a new login series is planned on top of `main` after this slice and must pass these gates and CI.
  - A8 is aligned with the `<prefix>/<series>-NN-<slug>` naming rule (`feature/quality-01-static-gate`).
  - Task count unchanged (10).
- v5 2026-12-01: review of v4 PASS 8, plus a defect found by the orchestrator.
  - Defect: the Contracts `ci.yml` block lacked the 3 blank lines between steps (after `uses: actions/checkout@v4`, after `cache: maven`, and after `run: bash ./mvnw -B -ntp verify`); its LF hash was b0c1f97c..., not `50a77013...`. The lines are inserted, and the text now matches blob `50a77013f7471626a94a99531e8e0fa9aa655f00`.
  - Non-blocking:
    1. AC8, the Phase 2 Verify and the Gotchas say the Contracts text is authoritative, add the `git hash-object` pre-add check, and add "a byte-exact copy still differs -> blocked, report both SHAs".
    2. Gotcha: `core.safecrlf` is unset; the `LF will be replaced by CRLF` warning is expected; the `git -c core.safecrlf=false add` fallback.
    3. T1.4 requires one `<module>` element per line.
    4. Roadmap D9 timing.
    5. T3.2 note on the restore targets.
  - `confidence: 8`. Task count unchanged (10).
- v6 2026-12-01: re-plan after a PLAN_DEFECT during execution. `branch:` and the Execution log are kept, and T1.0-T1.5 keep their numbers and content.
  - Defect: with `includeTestSourceDirectory` true, Checkstyle finds a 6th baseline violation, `CheckoutFlowIntegrationTest.java:404` MethodLength 71. The orchestrator's CLI baseline flag had not included test sources.
  - The Checkstyle baseline is corrected to 6 (5 main, 1 test) in the Goal, A4, A5, Contracts, Gotchas and Commands. "0 test-code violations" is removed.
  - New T1.6: a pure refactor of that test method into 4 private helpers, with the same assertions and 14 tests before and after. Its rules are in the Contracts. New AC12 and Test plan row. AC9 names T1.6 as the only sanctioned edit to a pre-existing test. D6 states T1.6's RED equivalent.
  - Phase layout, so that every commit is green and every phase has at most 6 tasks:
    - Phase 1 (backend-developer): T1.0, T1.1, T1.2, T1.6. Code and test fixes only.
    - Phase 2 (general-developer, config-only): T1.3, T1.4, T1.5, T2.1. Gate wiring plus `ci.yml`.
    - Phase 3 (test-writer): T3.1-T3.3.
    - The gate lands only on top of all six fixes. Phase 1's Verify runs with the gate active, because T1.3-T1.5 are already in the working tree, and Phase 1 commits only its four paths.
  - Total 11 tasks. `confidence` cleared.
- v7 2026-12-01: review of v6 PASS 8, non-blocking items.
  1. Phase 1 Verify step 0 checks that the gate files are present (git status and the `includeTestSourceDirectory` match), otherwise do T1.3-T1.5 first.
  2. Phase 2 checks the existing T1.3-T1.5 files against Contracts and changes only deviations (no recreating or double-adding).
  3. Phase 1 step 5 proves the Phase 1 commit alone is green in a `git worktree`.
  4. The AC12 evidence uses `Compare-Object` on the `assertThat` lines plus `git diff --stat main -- src/test`.
  5. T1.6 Contracts: where `logs` is computed, and the section comments become the helpers' first lines.
  6. AC12 and its row moved after AC11.
  7. Reminder to log the before/after `Tests run: 14` and the final `You have 0 Checkstyle violations.`
  - `confidence: 8`. Task count unchanged (11).

## Execution log
(Written by /prp-execution only.)
- 2026-12-01: execution started. Branch `feature/quality-01-static-gate` created from `origin/main` (d108ebb); status in-progress.
- 2026-12-01: baseline measured with JDK 21 after `clean` (`.\mvnw.cmd clean test`): 220 tests, 0 failures, 0 errors, 15 test classes. (A first run without `clean` showed 241 from stale surefire reports of a deleted branch; always measure with `clean`.)
- 2026-12-01: RED T1.0: 2 tests failing (verified by the orchestrator) - `.\mvnw.cmd -B -ntp test "-Dtest=CartViewTest"` -> Tests run: 2, Failures: 2, Errors: 0. CartViewTest#viewShouldNotChangeWhenSourceListsChange: "Expected size: 1 but was: 0" (no defensive copy); CartViewTest#listsShouldBeUnmodifiable: "Expecting code to raise a throwable" (list mutable). Assertion failures only, compilation OK. Not committed (committed with GREEN).
- 2026-12-01: PLAN_DEFECT in Phase 1 GREEN: Checkstyle (tests included) finds a 6th baseline violation not in the plan - CheckoutFlowIntegrationTest.java:404 cardDataShouldNotAppearInLogsDatabaseSessionOrHtml MethodLength 71 > 60 (orchestrator's baseline run did not actually include test sources). T1.1-T1.5 implemented and uncommitted (222 tests pass; SpotBugs 0; 5 main-code Checkstyle findings fixed; jacoco.xml OK). User chose re-plan (/prp-plan revise); status back to draft.
- 2026-12-01: v7 approved by the user; execution resumed in Phase 1 at T1.6 (T1.0-T1.5 present in the working tree from the first attempt).
- 2026-12-01: T1.6 done: CheckoutFlowIntegrationTest before 14/14, after 14/14; assertThat lines identical to main (63, same order, verified by the orchestrator).
- 2026-12-01: Phase 1 Verify (gate present uncommitted in the working tree): `clean verify` -> Tests run: 222, 0 failures; `You have 0 Checkstyle violations.` (test sources included); `BugInstance size is 0`; jacoco.xml 120 KB; static command BUILD SUCCESS. Earlier: Checkout* 80/80 before and after the placeOrder refactor; CartView contingency not used.
- 2026-12-01: Phase 1 committed 9ab3c73 (CartViewTest, CartView, CheckoutService, CheckoutFlowIntegrationTest + PRP/roadmap). Commit-alone check in a temporary worktree (no gate in its pom): clean test -> 222 tests, 0 failures, 0 errors.
- 2026-12-01: Phase 2 (config) verified by the orchestrator: clean verify -> 222 tests, 0 failures, You have 0 Checkstyle violations., BugInstance size is 0, BUILD SUCCESS; ci.yml index blob 50a77013f7471626a94a99531e8e0fa9aa655f00 (AC8). checkstyle.xml / spotbugs-exclude.xml / pom.xml from the first attempt matched Contracts unchanged.
- 2026-12-01: Phase 3 done: T3.1 two edge-case tests (CartViewTest 4/4); T3.2 negative checks - planted `import java.util.*;` -> AvoidStarImport, "You have 1 Checkstyle violation.", BUILD FAILURE; removed CartView compact constructor -> "Total bugs: 4" (EI_EXPOSE_REP/REP2 on CartView), BUILD FAILURE; both restored with git checkout, tree clean. Final clean verify (re-run by the orchestrator): 224 tests, 0 failures, 0 Checkstyle, BugInstance size 0, BUILD SUCCESS. AC12 note: the PowerShell 5 Compare-Object shows a false diff on the non-ASCII "VISA •••• 4242" line (console encoding); the byte-level Git Bash diff of the 63 assertThat lines is identical and is the authoritative check. CI items (AC11) pending push.
- 2026-12-01: prp-validator PASS: AC1-AC10 and AC12 MET, AC11 MANUAL (CI gate after push); reran clean verify (224 tests, 0 Checkstyle, BugInstance size 0), static command, AC8 blob SHA and the byte-level AC12 check; RED proof precedes 9ab3c73 and RED tests not weakened. T3.3 left unticked until the CI gate passes. Status done.
- 2026-12-01: draft PR https://github.com/aplintell/ecommerce-app/pull/8 into main. CI gate GREEN on 6039866: Build and test (JDK 21) passed for push (run 46494923563) and pull_request (run 46494988365); on GitHub 224 tests, 0 Checkstyle violations, BugInstance size 0. AC11 MET; T3.3 ticked.
- 2026-12-01: /review-fix round 1 on PR #8 (user asked to fix all findings): R1 actions pinned to commit SHAs + `.github/dependabot.yml` (github-actions, weekly); R2 push trigger `main` only, `cancel-in-progress` false on `main`; R3 redundant `List.copyOf` removed in `CartService.view`. Contracts `ci.yml` text, AC8 blob (now `9b26ef68b2b7fde940accd596f1776b138e902c9`), AC10 and the CI gotcha updated to match. A8 (feature push runs) no longer applies.
- 2026-12-01: /review-fix review 2 (delta): R1-R3 verified. R2 reopened (a pending `main` run could still be cancelled): each `main` push now gets its own concurrency group (`github.sha`), `cancel-in-progress: true`. R5 stale A8/AC11 text updated. R6 Dependabot ignores major bumps. AC8 blob now `4a3165be7b102798d282631909bb49050989d84f`.
