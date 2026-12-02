---
name: login-01-account-store
title: "Login series 01: account store - user_account table, bcrypt encoder bean and AccountService.register (no UI)"
type: feature
status: done
target: backend
base_branch: main
base_commit: 3a5cc11ad33bd221e7cff5718eb85e5a89368d4c
branch: feature/login-01-account-store
created: 2026-12-02
confidence: 8
series: login
slice: 01/05
depends_on: quality-01-static-gate
---

# PRP: Login series 01: account store - user_account table, bcrypt encoder bean and AccountService.register (no UI)

## Goal
First slice of the `login` series (`PRPs/login-roadmap.md`, row 01). It is an **enabling slice**: it adds the account store that sign-up (slice 02) and login (slice 03) build on, and proves it with tests only. Nothing changes for users: no route, template, CSS, README or security-chain change.

It delivers:
1. Flyway `V3__create_user_account.sql`: table `user_account` with a unique key on the normalised email.
2. JPA entity `UserAccount` with the domain rules as static helpers (email normalisation, printable-ASCII email, password length in characters and UTF-8 bytes), and `UserAccountRepository`.
3. `LengthLimitedPasswordEncoder`: bcrypt through Spring Security's delegating encoder (`{bcrypt}` prefix), whose `matches` refuses null input and passwords over 72 UTF-8 bytes. This is a security control: bcrypt silently compares only the first 72 bytes (A1).
4. A `PasswordEncoder` bean in `SecurityConfig`. The filter chain, the empty `InMemoryUserDetailsManager` and the class javadoc stay unchanged.
5. `AccountService.register(email, rawPassword)`: it enforces the domain invariants itself (defence in depth), stores a normalised ASCII email with a `{bcrypt}` hash and a `created_at` from the application `Clock`, and rejects duplicates with the top-level `DuplicateEmailException`. That includes a concurrent duplicate that only the unique key catches.

## User stories
- As the developer of the sign-up and login slices, I want a tested account store (table, entity, repository, encoder, register service), so that slices 02 and 03 only add web behaviour on top of proven persistence and hashing.
- As a shopper (indirectly), I want my password stored only as a salted bcrypt hash and never matched by a longer password that shares its first 72 bytes, so that my account cannot be opened with a near-miss password.

## Acceptance criteria
- **AC1** Given the application starts on the H2 test database, then:
  - Flyway has applied version `3` successfully, with description `create user account`;
  - table `user_account` is queryable;
  - the context starts with `spring.jpa.hibernate.ddl-auto=validate`, so the entity matches V3;
  - `V1__create_schema.sql` and `V2__seed_catalog.sql` are unchanged.
  `EcommerceApplicationTests` (unchanged) still passes; its query on versions `('1', '2')` still returns 2.
- **AC2** Given `UserAccountRepository`, then:
  - `findByEmail(email)` returns the saved account for a stored email and is empty for an unknown one;
  - `existsByEmail(email)` is `true` for a stored email and `false` otherwise;
  - saving a second `UserAccount` with exactly the same email throws `org.springframework.dao.DataIntegrityViolationException` (unique key `uk_user_account_email`).
- **AC3** Given the static helpers of `UserAccount`, then every case listed in Contracts "UserAccountTest" holds:
  - `normalizeEmail` returns `null` for `null`, otherwise `trim()` then `toLowerCase(Locale.ROOT)`;
  - `passwordTooLong` is `false` for `null` and for at most 72 UTF-8 bytes, and `true` above 72 bytes;
  - `isAcceptableEmail` is `true` only for a non-null, non-empty value of at most 254 characters made only of printable ASCII without spaces (`!` to `~`, D4);
  - `isAcceptablePassword` is `true` only for a non-null value of at least 8 characters and at most 72 UTF-8 bytes. The password is never trimmed.
- **AC4** Given `LengthLimitedPasswordEncoder`, then:
  - `encode` returns a salted hash starting with `{bcrypt}$2a$` (two encodings of the same value differ);
  - `matches` is `true` for the right value, including exactly 72 bytes;
  - `matches` is `false` for a wrong value, for a `null` raw value and for a `null` hash, without an exception;
  - `matches` is `false` for a value over 72 UTF-8 bytes, even when its first 72 bytes equal the stored password (`"a"` x 73, and `"a"` x 72 + `"b"`, against the hash of `"a"` x 72; `"€"` x 25 against the hash of `"€"` x 24);
  - `upgradeEncoding` of a fresh hash is `false`.
- **AC5** Given the application context, then:
  - there is exactly one `PasswordEncoder` bean, and it is a `LengthLimitedPasswordEncoder`;
  - `SecurityConfig` differs from `base_commit` only by the `passwordEncoder()` bean method, its javadoc and two imports (the filter chain, the `InMemoryUserDetailsManager` bean and the class javadoc are unchanged). The `git diff` shows only `+` lines and 0 `-` lines, apart from the `--- a/` header;
  - the unchanged `EcommerceApplicationTests.shouldNotGenerateDefaultSecurityPassword` still passes: exactly one `UserDetailsService`, which is the empty `InMemoryUserDetailsManager`, and no `Using generated security password` in the log.
- **AC6** Given no account exists for the address, when `AccountService.register("  Mixed.Case-<uuid>@Example.COM ", "s3cret-pass")` is called, then:
  - exactly one `user_account` row exists for `mixed.case-<uuid>@example.com`;
  - its `password_hash` starts with `{bcrypt}`, differs from the raw value and matches it through the `PasswordEncoder` bean;
  - its `created_at` is not null; in the unit test with a fixed `Clock`, it equals `Instant.now(clock)` exactly;
  - the returned account has a non-null id;
  - the raw password reaches the encoder untrimmed (`"  pass word  "` is encoded as is).
- **AC7** Given an account exists for `mixed.case-<uuid>@example.com`, when `register(" MIXED.case-<uuid>@example.com", <any valid password>)` is called, then:
  - it throws `DuplicateEmailException` with the message `Email already registered`, which does not contain the email;
  - the row count for that email stays 1 and the stored hash is unchanged;
  - in the unit test (existing email), neither the encoder nor `saveAndFlush` is called.
- **AC8** Given a concurrent duplicate (two registrations both pass `existsByEmail` and the second insert violates the unique key), then the loser gets `DuplicateEmailException`. This is proven deterministically in three parts:
  - AC2's unique-key test shows that the database rejects the second row with `DataIntegrityViolationException`;
  - a unit test shows that `register` maps a `DataIntegrityViolationException` from `saveAndFlush` (after `existsByEmail` returned `false`) to `DuplicateEmailException`;
  - an integration test over the **real** repository and database (`AccountRegistrationEdgeCaseTest.uniqueKeyViolationThroughTheRealRepositoryShouldMapToDuplicate`) does the same. It uses a delegating Mockito mock whose `existsByEmail` returns `false` for an already registered email, so the real `saveAndFlush` hits the unique key. It proves that a real unique-key violation from the real Spring Data repository is translated to `DataIntegrityViolationException` and mapped by `register` to `DuplicateEmailException("Email already registered")`. The row count stays 1 and the stored hash is unchanged.
- **AC9** Given invalid input, when `register` is called, then it throws `IllegalArgumentException`, never reaches the repository or the encoder, and creates no row:
  - an email that is not acceptable after normalisation: `null`, empty, blank, 255 characters, an inner space, non-ASCII such as `josé@example.com`. The message is exactly `Email is invalid`;
  - a password that is not acceptable: `null`, empty, 7 characters, 73 ASCII characters, 30 x `é€` (60 characters, 150 bytes). The message is exactly `Password is invalid`;
  - the email is checked first, so with both invalid the message is `Email is invalid`;
  - no message contains the submitted email or password. Besides the exact-message assertions, the edge-case test asserts `doesNotContain` with distinctive inputs: `"josé-" + id + "@example.com"` and the 7-character raw value `"Zq" + id.substring(0, 5)`.
  The boundary values are accepted: 8 characters, 72 ASCII characters, `"€"` x 24 (72 bytes), and a 254-character email. The 254-character email also persists in the real `VARCHAR(254)` column and reads back through `findByEmail`.
- **AC10** Given this slice is invisible to users and changes no existing test, then:
  - `.\mvnw.cmd -B -ntp clean verify` runs the 238 baseline tests plus this slice's new tests (at least 315 in total), with 0 failures and 0 errors;
  - `git diff --name-status <base_commit> -- src/test` lists only added (`A`) files under `src/test/java/com/example/ecommerce/account/`;
  - nothing under `src/main/resources/templates`, `src/main/resources/static`, `README.md` or the V1/V2 migrations changed.
- **AC11** Given this slice's code, then:
  - Checkstyle prints `You have 0 Checkstyle violations.` and SpotBugs prints `BugInstance size is 0`;
  - in `target/site/jacoco/jacoco.csv`, every class of package `com.example.ecommerce.account` has `BRANCH_MISSED` = 0 and `LINE_MISSED` = 0, and `SecurityConfig` has `LINE_MISSED` = 0.
  Any `spotbugs-exclude.xml` change is limited to the A9 contingency.
- **AC12** The CI check is green on this PR: `gh pr checks <PR>` lists `Tests and coverage`, `Checkstyle`, `SpotBugs`, `SonarQube Cloud analysis` and `Build and test (JDK 21)`, and all five pass. Any other listed row (for example `SonarCloud Code Analysis`) does not fail.
- **AC13** Given this PR (same repository, base `main`), then the SonarQube Cloud Quality Gate for the PR passes:
  - `project_status` is `"status":"OK"`, which covers new-code coverage of at least 80% (branches included), duplication of at most 3%, and hotspots reviewed;
  - open issues `"total":0`;
  - `TO_REVIEW` hotspots total 0.

## Out of scope
- Later slices of this series (`PRPs/login-roadmap.md`):
  - 02 `PRPs/login-02-signup.md`: `SignUpForm` (with `@Email`, `@Size` and the UI messages), `AccountController` `GET/POST /signup`, `account/signup.html`, `.account-form` CSS, the generic duplicate error (roadmap D5);
  - 03 `PRPs/login-03-login-logout.md`: `AccountUserDetailsService`, form login, removing the `InMemoryUserDetailsManager` (and updating `EcommerceApplicationTests`), cart-preserving logout, README and `SecurityConfig` javadoc;
  - 04 `PRPs/login-04-accounts-visible.md`: header links, `AccountSession.currentEmail`, redirects for signed-in users;
  - 05 `PRPs/login-05-checkout-requires-login.md`: the `/checkout` gate and auto-login after sign-up.
- Email **format** validation (`@Email`: an `@`, a valid domain and so on). `register` only enforces the storage invariants (A2). The format check belongs to slice 02's form.
- A real two-thread race test through `register` (A7).
- Guarding `LengthLimitedPasswordEncoder.encode` against over-long input. `register` never passes one (AC9), and `encode` keeps the library behaviour.
- Everything in the roadmap's "Out of scope for the whole series", for example roles, the `enabled` column, lockout, password reset and non-ASCII emails.

## Decisions and assumptions
- **D1** (user decision, roadmap D1) Users and bcrypt password hashes are stored in the database: Flyway `V3__create_user_account.sql` creates table `user_account`, mapped by the JPA entity `UserAccount`. The HTTP-session login comes in later slices.
- **D2** (user decision, roadmap D6, prp-format trunk only) The branch is `feature/login-01-account-store`, created from `main` at `base_commit` (3a5cc11, both quality slices merged), with the PR into `main`. After merge, `main` shows nothing new to users (roadmap A18 "After 01").
- **D3** (user decision, roadmap D7) TDD: a RED task `T<n>.0` per behaviour phase. The `static` Commands row runs in every phase Verify with 0 findings. The AC "CI green on this PR" (AC12) applies, and so does the SonarQube Cloud Quality Gate (AC13). This slice adds no CI task, because the pipeline exists on `main` (`.github/workflows/ci.yml`, quality slices 01 and 02).
- **D4** (user decision, roadmap D9) Emails are printable ASCII without spaces (`!` 0x21 to `~` 0x7E). With lowercase ASCII values, MySQL's `utf8mb4_0900_ai_ci` and H2 compare equal values the same way, so the H2 tests prove the real uniqueness behaviour. The V3 DDL has no `COLLATE` clause.
- **D5** (user decision, roadmap D8) This is the enabling slice of the 5-slice cut: data, encoder and service, proven by tests. The sign-up page is slice 02.
- **A1** (assumption, roadmap A1, wording corrected by research on 2026-12-02, see the roadmap Log) Password policy:
  - 8 to 72 characters and at most 72 UTF-8 bytes;
  - no composition rules;
  - never trimmed.
  Verified against Spring Security 7.1.2:
  - `DelegatingPasswordEncoder.encode` throws `IllegalArgumentException("password cannot be more than 72 bytes")` above 72 bytes;
  - `matches` does **not** throw above 72 bytes. It silently compares only the first 72 bytes, so `"a"` x 73 matches the hash of `"a"` x 72.
  The `matches` guard in `LengthLimitedPasswordEncoder` is therefore a security control against prefix matches. Slice 03's login outcome (`/login?error`) is unchanged.
  Impact if wrong: change `UserAccount.MIN_PASSWORD_LENGTH` / `MAX_PASSWORD_BYTES` and the AC9 cases. No schema change.
- **A2** (assumption, roadmap A2) Emails are normalised with `trim()` then `toLowerCase(Locale.ROOT)`, at most 254 characters. Uniqueness (`uk_user_account_email`) applies to the normalised value. `register` checks only non-empty, the length and D4's character set, not the email format. `@Email` comes with slice 02's `SignUpForm`, the only caller of `register` in this series.
  Impact if wrong: a direct caller could store a syntactically invalid address. Add a format check to `UserAccount.isAcceptableEmail` (no schema change).
- **A3** (assumption, orchestrator default) `register` enforces the domain invariants itself, as defence in depth before slice 02's form validation exists. It throws `IllegalArgumentException` with the fixed messages `Email is invalid` / `Password is invalid`, which never echo the input. It checks the email before the password, so the library's over-72-byte `encode` exception can never be reached.
  Impact if wrong: slice 02 must still validate first (it does, by design). These exceptions would then only matter for other callers.
- **A4** (assumption, roadmap A4) Table `user_account` (`user` is reserved). There is no role column and no `enabled` column. Every account later gets `ROLE_USER` (slice 03).
  Impact if wrong: a later migration adds columns.
- **A5** (assumption, roadmap A17) `DuplicateEmailException` is a top-level public class in `com.example.ecommerce.account`, unlike the deleted series' nested class. Its message is fixed (`Email already registered`). The `DataIntegrityViolationException` is **not** chained as the cause, because its message contains the SQL statement with the email (H2 and MySQL both print the duplicate value). A logged stack trace would otherwise leak the address.
  Verified by the orchestrator on 2026-12-02 through the read-only SonarQube Cloud API: the project's Java profile is the built-in "Sonar way core" (key `AaIrsrEztKbJNLyCtVC6`, 316 active rules). In it, `java:S1166` (preserve the original exception), `java:S2139` and `java:S1192` are **inactive**, and `java:S2068` (hard-coded credentials) is **active**. So the unchained catch is not expected to raise an issue.
  Impact if wrong: if a cause-preservation issue is raised on the catch block anyway, the executor must **not** chain the `DataIntegrityViolationException`, because that would trade privacy for a gate rule. Instead, set `status: blocked` and ask the user, quoting the issue key. Never add an exclusion.
- **A6** (assumption, design carried over from the deleted slice 01) `AccountService.register` is **not** `@Transactional`, because it needs no atomic multi-statement work. `existsByEmail` and `saveAndFlush` each run in their own repository transaction. The window between the check and the insert is closed by the unique key, and `register` maps the translated `DataIntegrityViolationException` to `DuplicateEmailException` (AC8). Adding `@Transactional` would not change the outcome of the duplicate path: the mapped `RuntimeException` would roll the outer transaction back and pass through unchanged.
  Impact if wrong: none functionally. Do not add `@Transactional` without re-planning. That is a simplicity rule (no transaction the method does not need), not a correctness rule.
- **A7** (assumption, orchestrator default) A real two-thread race through `register` is **out of scope**. The losing thread's path depends on timing and on H2 MVStore internals:
  - it may see the row in the existence check;
  - it may hit the unique key after the winner commits;
  - it may wait on the uncommitted index entry under `LOCK_TIMEOUT=10000` (`src/test/resources/config/application.properties:1`) and then fail with a lock or "concurrent update" error that is not a `DataIntegrityViolationException`.
  So the exception type is not guaranteed and the test could be flaky. AC8 proves the path deterministically instead: the unique key, the mocked mapping, and the real-repository mapping with a forced `existsByEmail = false`.
  Impact if wrong: none. A future MySQL-backed test could add the race.
- **A8** (assumption, roadmap A15) No pre-existing test file changes in this slice. `EcommerceApplicationTests.java:44-47` (Flyway versions in `('1', '2')` = 2) and `:62-69` (exactly one `UserDetailsService`, the `InMemoryUserDetailsManager`) stay valid unchanged.
  Impact if wrong: AC10 fails. Re-plan, and do not edit the existing test.
- **A9** (assumption, roadmap A16, SpotBugs contingency) The expectation is no `EI_EXPOSE_REP2` finding for `AccountService`, which stores `UserAccountRepository`, `PasswordEncoder` and `Clock`. Evidence: `CheckoutService` (`src/main/java/com/example/ecommerce/checkout/CheckoutService.java:37-50`) stores `Clock`, two repositories and the `PaymentGateway` interface without any exclusion, and `main` has 0 findings.
  - If SpotBugs nevertheless reports `EI_EXPOSE_REP2` on an `AccountService` field, T2.2 adds one exact `Match` per reported field (`<Bug pattern="EI_EXPOSE_REP2"/>`, `<Class name="com.example.ecommerce.account.AccountService"/>`, `<Field name="<field>"/>`). Each `Match` gets the comment `<!-- Spring-injected singleton collaborator; sharing the reference is the point of DI -->`, the same reason as `spotbugs-exclude.xml:8-13`. The executor records it in the Execution log.
  - Any other finding, or a package-wide match, is not allowed. Fix it in code or re-plan.
  Impact if wrong: none (no finding, no entry).
- **A10** (assumption, roadmap A18) `SecurityConfig`'s class javadoc (`SecurityConfig.java:10-13`, "there is no login and there are no users") stays unchanged. Accounts exist only as data and nobody can log in until slice 03, which rewrites the javadoc together with the chain. `README.md` is unchanged for the same reason.
  Impact if wrong: a documentation-only follow-up in slice 03, as planned.
- **A11** (assumption, roadmap A17) The names `UserAccount`, `MAX_PASSWORD_BYTES`, `normalizeEmail`, `passwordTooLong`, `UserAccountRepository` (`findByEmail`, `existsByEmail`), `LengthLimitedPasswordEncoder`, `DuplicateEmailException` and `AccountService.register` in package `com.example.ecommerce.account` are fixed for later slices. This slice adds `MAX_EMAIL_LENGTH`, `MIN_PASSWORD_LENGTH`, `isAcceptableEmail` and `isAcceptablePassword`.
  Impact if wrong: later slices rename on top of merged code.
- **A12** (assumption) The minimum length counts `String.length()` (UTF-16 code units), the same unit as Bean Validation `@Size` in slice 02, so the form and the service agree. There is no separate 72-character maximum check, because the 72-byte check implies it: every UTF-16 unit is at least 1 UTF-8 byte, and a surrogate pair is 2 units and 4 bytes. A separate check would be an unreachable branch and fail the branch-coverage target.
  Impact if wrong: counting code points would only differ for supplementary characters (emoji) at the 8-character minimum.
- **A13** (assumption, quality D6 and A13 carried over) SonarQube Cloud findings on this PR are fixed in code. This slice adds no `sonar.issue.ignore`, Checkstyle or SpotBugs suppression (apart from A9). A Security Hotspot on new code is fixed in code. If that is impossible, the executor sets `status: blocked` and hands the hotspot keys to the user; agents never mark hotspots safe. Contracts "Code style for Sonar" lists the known traps.
  Impact if wrong: the gate fails and the fix happens in this slice.
- **A14** (assumption) `depends_on` is `quality-01-static-gate`, as in the roadmap row. `quality-02-sonarcloud` has also merged (`main` 3a5cc11), so the Sonar gate (AC13) applies from this first login PR (roadmap Log 2026-12-01, order 1A). AC13 and the `SonarQube Cloud analysis` row of AC12 assume `quality-02-sonarcloud` is merged; it is, at `base_commit` 3a5cc11.
  Impact if wrong: none.

## Context
### Stack
- Spring Boot parent 4.1.2 (`pom.xml:5-10`), Java 21. Spring Security 7.1.2, from `spring-boot-starter-security` (`pom.xml:67`) and `spring-boot-starter-security-test` (`pom.xml:108`). Spring Data JPA, Flyway, H2 in MySQL mode (`src/main/resources/application.properties:3`). No new dependency is needed or allowed.
- `spring.jpa.hibernate.ddl-auto=validate`, `open-in-view=false`, `hibernate.type.preferred_instant_jdbc_type=TIMESTAMP` (`application.properties:6-9`). Flyway migrations: `src/main/resources/db/migration/V1__create_schema.sql`, `V2__seed_catalog.sql`. There is no V3 yet.
- Tests: JUnit 5 (including `junit-jupiter-params`, used in `src/test/java/com/example/ecommerce/payment/CardNumbersTest.java:5-22`), AssertJ, Mockito. Every Spring test context gets its own random H2 database (`src/test/resources/config/application.properties:1`), and `@SpringBootTest` classes with the same configuration share one cached context.
- Gates on `main` 3a5cc11: 238 tests, 0 Checkstyle violations, `BugInstance size is 0`; JaCoCo report in `verify` (`pom.xml:143-162`). CI (`.github/workflows/ci.yml`) has the jobs `Tests and coverage`, `Checkstyle`, `SpotBugs`, `SonarQube Cloud analysis` and the aggregate `Build and test (JDK 21)`. The Sonar gate on new code requires 0 new issues, coverage of at least 80% (branches included), duplication of at most 3% and reviewed hotspots.
- Checkstyle (`checkstyle.xml`, test sources included): FileLength 500, LineLength 160, MethodLength 60, ParameterNumber 7 (methods only), CyclomaticComplexity 12, NeedBraces, AvoidStarImport, UnusedImports, EmptyCatchBlock, ConstantName (`^log$|^[A-Z][A-Z0-9]*(_[A-Z0-9]+)*$`).

### Patterns to follow
- `src/main/resources/db/migration/V1__create_schema.sql:27-46`: DDL style (2-space indent, `BIGINT AUTO_INCREMENT PRIMARY KEY`, `VARCHAR(n) NOT NULL`, `DATETIME(6) NOT NULL`, named `CONSTRAINT uk_<table>_<col> UNIQUE (...)`; `email VARCHAR(254)` at `:32`).
- `src/main/java/com/example/ecommerce/order/CustomerOrder.java:25-31,80-81,86-109`: entity style (`@Entity @Table(name)`, `IDENTITY` `Long id`, explicit `@Column(name, length, nullable)`, `Instant createdAt`, protected no-arg constructor, public constructor, getters only). Import grouping: `java.*`, blank, `com.example...`, blank, `jakarta.*` / `org.*`.
- `src/main/java/com/example/ecommerce/catalog/CategoryRepository.java:1-10`: repository style (`JpaRepository<Entity, Long>` plus derived queries).
- `src/main/java/com/example/ecommerce/checkout/EmptyCartException.java:1-8`: exception style with a fixed message.
- `src/main/java/com/example/ecommerce/checkout/CheckoutService.java:32-51`: `@Service` with constructor injection of repositories and `Clock`.
- `src/main/java/com/example/ecommerce/config/ClockConfig.java:12-15`: the `Clock` bean.
- `src/main/java/com/example/ecommerce/config/SecurityConfig.java:1-34`: the bean method style (package-private `@Bean` method with javadoc, `:27-33`).
- `src/test/java/com/example/ecommerce/catalog/ProductRepositoryTest.java:1-29`: `@DataJpaTest` + `@AutoConfigureTestDatabase(replace = Replace.NONE)` with the Boot 4 imports (`:11-13`).
- `src/test/java/com/example/ecommerce/cart/CartServiceTest.java:1-48`: Mockito unit-test style (`@ExtendWith(MockitoExtension.class)`, `@Mock`, the service built in `@BeforeEach`).
- `src/test/java/com/example/ecommerce/payment/CardNumbersTest.java:1-27`: `@ParameterizedTest` style.
- `src/test/java/com/example/ecommerce/EcommerceApplicationTests.java:19-47`: `@SpringBootTest` with `ApplicationContext` / `JdbcTemplate`, and the Flyway history query.
- `src/test/java/com/example/ecommerce/support/SeedData.java:13-19,33-36`: null-safe `queryForObject` results (no auto-unboxing).

### Contracts

**Database: CREATE `src/main/resources/db/migration/V3__create_user_account.sql`** (exactly this text; it must run on H2 MySQL mode and MySQL 8):
```sql
CREATE TABLE user_account (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  email VARCHAR(254) NOT NULL,
  password_hash VARCHAR(255) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT uk_user_account_email UNIQUE (email)
);
```

**Entity: CREATE `src/main/java/com/example/ecommerce/account/UserAccount.java`**
- Annotations: `@Entity`, `@Table(name = "user_account")`. Class javadoc: one sentence saying it is a registered shopper account whose password is stored only as a `{bcrypt}` hash.
- Fields:
  - `@Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;`
  - `@Column(name = "email", length = 254, nullable = false) private String email;`
  - `@Column(name = "password_hash", length = 255, nullable = false) private String passwordHash;`
  - `@Column(name = "created_at", nullable = false) private Instant createdAt;`
- Constructors:
  - a protected no-arg constructor whose body is only the line comment `// for JPA` (the closing brace on its own line);
  - `public UserAccount(String email, String passwordHash, Instant createdAt)`.
- Getters: `getId()`, `getEmail()`, `getPasswordHash()`, `getCreatedAt()`. No setters and no `toString()` override.
- Public static members (all `public static`):

| Member | Behaviour |
|---|---|
| `final int MAX_EMAIL_LENGTH = 254` | |
| `final int MIN_PASSWORD_LENGTH = 8` | |
| `final int MAX_PASSWORD_BYTES = 72` | |
| `String normalizeEmail(String raw)` | `raw == null ? null : raw.trim().toLowerCase(Locale.ROOT)` |
| `boolean passwordTooLong(CharSequence raw)` | `raw != null && raw.toString().getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES` |
| `boolean isAcceptableEmail(String normalized)` | `normalized != null && !normalized.isEmpty() && normalized.length() <= MAX_EMAIL_LENGTH && normalized.chars().allMatch(UserAccount::isPrintableAsciiWithoutSpace)`. Javadoc: expects the already normalised value; does not check the email format (A2) |
| `boolean isAcceptablePassword(CharSequence raw)` | `raw != null && raw.length() >= MIN_PASSWORD_LENGTH && !passwordTooLong(raw)` (A12; never trims) |

- Private helper: `private static boolean isPrintableAsciiWithoutSpace(int ch) { return ch >= '!' && ch <= '~'; }`.

**Repository: CREATE `src/main/java/com/example/ecommerce/account/UserAccountRepository.java`**: `public interface UserAccountRepository extends JpaRepository<UserAccount, Long>` with `Optional<UserAccount> findByEmail(String email);` and `boolean existsByEmail(String email);`. Both expect the normalised email.

**Encoder: CREATE `src/main/java/com/example/ecommerce/account/LengthLimitedPasswordEncoder.java`**: a plain class, not a `@Component`.
```java
/**
 * Bcrypt (via Spring Security's delegating encoder, so hashes carry the {bcrypt} prefix) that never matches a
 * password over 72 UTF-8 bytes: bcrypt itself only compares the first 72 bytes, so a longer password sharing
 * that prefix would otherwise match.
 */
public class LengthLimitedPasswordEncoder implements PasswordEncoder {

    private final PasswordEncoder delegate = PasswordEncoderFactories.createDelegatingPasswordEncoder();

    @Override
    public String encode(CharSequence rawPassword) {
        return delegate.encode(rawPassword);
    }

    @Override
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
        if (rawPassword == null || encodedPassword == null || UserAccount.passwordTooLong(rawPassword)) {
            return false;
        }
        return delegate.matches(rawPassword, encodedPassword);
    }

    @Override
    public boolean upgradeEncoding(String encodedPassword) {
        return delegate.upgradeEncoding(encodedPassword);
    }
}
```
Imports: `org.springframework.security.crypto.factory.PasswordEncoderFactories`, `org.springframework.security.crypto.password.PasswordEncoder`.

**`SecurityConfig` change: MODIFY `src/main/java/com/example/ecommerce/config/SecurityConfig.java`**
- Add `import com.example.ecommerce.account.LengthLimitedPasswordEncoder;` as its own group directly after the `package` line, followed by a blank line before the `org.*` imports.
- Add `import org.springframework.security.crypto.password.PasswordEncoder;` between the `AbstractHttpConfigurer` and `InMemoryUserDetailsManager` imports.
- After the `userDetailsService()` method (`:27-33`), add one blank line and:
  ```java
      /**
       * Account password hashing: bcrypt with the {bcrypt} prefix, never matching a password over 72 bytes.
       */
      @Bean
      PasswordEncoder passwordEncoder() {
          return new LengthLimitedPasswordEncoder();
      }
  ```
- Leave every other line unchanged: the class javadoc `:10-13`, `securityFilterChain` `:17-25` and `userDetailsService` `:27-33`.

**Exception: CREATE `src/main/java/com/example/ecommerce/account/DuplicateEmailException.java`**: `public class DuplicateEmailException extends RuntimeException` with only `public DuplicateEmailException() { super("Email already registered"); }`. It has no cause and the message never contains the email (A5). Pattern: `EmptyCartException.java:1-8`.

**Service: CREATE `src/main/java/com/example/ecommerce/account/AccountService.java`**
- `@Service public class AccountService`.
- Fields: `private final UserAccountRepository repository; private final PasswordEncoder passwordEncoder; private final Clock clock;`.
- Constructor: `public AccountService(UserAccountRepository repository, PasswordEncoder passwordEncoder, Clock clock)`.
- No `@Transactional` (A6), and no logging of the email, the password or the hash.
- Method (javadoc: normalises, validates, stores a bcrypt hash; throws `IllegalArgumentException` for invalid input and `DuplicateEmailException` for an existing email; not transactional so that the unique-key violation of a concurrent duplicate can be mapped):
```java
public UserAccount register(String email, String rawPassword) {
    String normalized = UserAccount.normalizeEmail(email);
    if (!UserAccount.isAcceptableEmail(normalized)) {
        throw new IllegalArgumentException("Email is invalid");
    }
    if (!UserAccount.isAcceptablePassword(rawPassword)) {
        throw new IllegalArgumentException("Password is invalid");
    }
    if (repository.existsByEmail(normalized)) {
        throw new DuplicateEmailException();
    }
    UserAccount account = new UserAccount(normalized, passwordEncoder.encode(rawPassword), Instant.now(clock));
    try {
        return repository.saveAndFlush(account);
    } catch (DataIntegrityViolationException e) {
        // Concurrent duplicate: the unique key uk_user_account_email rejected the second insert.
        // Cause intentionally not chained: its SQL message contains the email.
        throw new DuplicateEmailException();
    }
}
```
`DataIntegrityViolationException` is `org.springframework.dao.DataIntegrityViolationException`. The catch block is not empty (Checkstyle `EmptyCatchBlock`).

**Test classes.** All in package `com.example.ecommerce.account` under `src/test/java/com/example/ecommerce/account/`. The test counts are the minimum per class (parameterized cases count one each in Surefire).

| Class | Kind | Tests |
|---|---|---|
| `UserAccountTest` | plain JUnit + AssertJ | 33 |
| `LengthLimitedPasswordEncoderTest` | plain JUnit + AssertJ | 9 |
| `UserAccountRepositoryTest` | `@DataJpaTest` + `@AutoConfigureTestDatabase(replace = Replace.NONE)` | 4 |
| `AccountStoreContextTest` | `@SpringBootTest` | 3 |
| `AccountServiceTest` | Mockito (`@ExtendWith(MockitoExtension.class)`) | 20 |
| `AccountServiceIntegrationTest` | `@SpringBootTest` | 2 |
| `AccountRegistrationEdgeCaseTest` | `@SpringBootTest` | 6 |

Shared test values (each test class declares the constants it needs as `private static final`). They must be built with `String.repeat` and then asserted where stated:
- `EMAIL_254 = "a".repeat(64) + "@" + "b".repeat(185) + ".com"` (length 254);
- `EMAIL_255 = "a".repeat(64) + "@" + "b".repeat(186) + ".com"` (length 255).

**`UserAccountTest`** (33 tests):
- `normalizeEmailShouldReturnNullForNull`: `normalizeEmail(null)` is null.
- `normalizeEmailShouldTrimAndLowerCaseWithRootLocale`: `"  Jane.Doe@Example.COM \t"` -> `"jane.doe@example.com"`, and `"already@lower.com"` is unchanged.
- `passwordTooLongShouldBeFalseForNull`.
- `@ParameterizedTest @MethodSource passwordTooLongShouldBeFalseUpTo72Bytes`: `""`, `"a".repeat(72)`, `"€".repeat(24)` (3).
- `@ParameterizedTest @MethodSource passwordTooLongShouldBeTrueAbove72Bytes`: `"a".repeat(73)`, `"€".repeat(25)`, `"é€".repeat(30)` (3).
- `emailFixturesShouldHaveTheIntendedLengths`: `EMAIL_254` has size 254 and `EMAIL_255` has size 255.
- `@ParameterizedTest @MethodSource isAcceptableEmailShouldAcceptPrintableAsciiUpTo254`: `"a@b"`, `"jane.doe@example.com"`, ``"!#$%&'*+/=?^_`{|}~@example.com"``, `EMAIL_254` (4).
- `@ParameterizedTest @NullAndEmptySource @MethodSource isAcceptableEmailShouldReject`: null, `""`, `EMAIL_255`, `"jane doe@example.com"`, `"josé@example.com"`, `"tab\t@example.com"`, `"del\u007F@example.com"`, `" lead@example.com"` (8). The parameter type is `String` (`@NullAndEmptySource` needs `String`).
- `@ParameterizedTest @MethodSource isAcceptablePasswordShouldAccept`: `"Zq9#x123"` (8 characters), `"a".repeat(72)`, `"€".repeat(24)`, `"  pass word  "` (4).
- `@ParameterizedTest @NullAndEmptySource @MethodSource isAcceptablePasswordShouldReject`: null, `""`, `"Zq9#x12"` (7 characters), `"a".repeat(73)`, `"€".repeat(25)`, `"é€".repeat(30)` (6). The parameter type is `String`, not `CharSequence` (`@NullAndEmptySource` needs `String`).
- `constructorShouldExposeValuesThroughGetters`: `new UserAccount("a@b.c", "{bcrypt}x", Instant.parse("2026-12-02T10:00:00Z"))` -> the getters return the values, and `getId()` is null.

**`LengthLimitedPasswordEncoderTest`** (9 tests; `new LengthLimitedPasswordEncoder()`, no Spring):
- `encodeShouldReturnSaltedBcryptPrefixedHash`: two encodings of the same raw value both start with `{bcrypt}$2a$`, differ from each other, and differ from the raw value.
- `matchesShouldBeTrueForTheRightRawValue`.
- `matchesShouldBeFalseForAWrongRawValue`.
- `matchesShouldBeFalseForNullRaw`: `matches(null, hash)` is false, without an exception.
- `matchesShouldBeFalseForNullHash`: `matches(raw, null)` is false, without an exception.
- `matchesShouldAcceptExactly72Bytes`: the hash of `"a".repeat(72)` matches `"a".repeat(72)`.
- `matchesShouldRejectMoreThan72BytesEvenWhenThePrefixMatches`: against the hash of `"a".repeat(72)`, both `"a".repeat(73)` and `"a".repeat(72) + "b"` are false. Without the guard both would be true (A1). This test is the proof of the security control.
- `matchesShouldRejectMultibyteValuesOver72Bytes`: against the hash of `"€".repeat(24)`, `"€".repeat(25)` is false and `"€".repeat(24)` is true.
- `upgradeEncodingShouldBeFalseForAFreshHash`.

**`UserAccountRepositoryTest`** (4 tests; pattern `ProductRepositoryTest.java:19-29`; unique emails `"repo-" + UUID.randomUUID() + "@example.com"`):
- `findByEmailShouldReturnTheSavedAccount`: `saveAndFlush`, then `findByEmail` -> present, with the same email and hash.
- `findByEmailShouldBeEmptyForAnUnknownEmail`.
- `existsByEmailShouldReflectStoredRows`: `true` for the saved email, `false` for another unique email.
- `uniqueKeyShouldRejectASecondRowWithTheSameEmail`: `saveAndFlush(first)`, then build `second` with the same email **outside** the lambda; `assertThatThrownBy(() -> repository.saveAndFlush(second)).isInstanceOf(DataIntegrityViolationException.class)`.

**`AccountStoreContextTest`** (3 tests; `@Autowired ApplicationContext context`, `JdbcTemplate jdbc`):
- `passwordEncoderBeanShouldBeTheLengthLimitedEncoder`:
  - `context.getBeansOfType(PasswordEncoder.class)` has size 1;
  - `context.getBean(PasswordEncoder.class)` is an instance of `LengthLimitedPasswordEncoder`;
  - its `encode("Zq9#x123")` starts with `{bcrypt}`.
- `flywayShouldApplyV3`:
  - `Integer applied = jdbc.queryForObject("select count(*) from flyway_schema_history where success = true and version = '3'", Integer.class)` -> `assertThat(applied).isEqualTo(1)`;
  - `select description from flyway_schema_history where version = '3'` -> `create user account`.
- `userAccountTableShouldBeQueryable`: `Long count = jdbc.queryForObject("select count(*) from user_account", Long.class)` -> `isNotNull()`. Never assert a value, because the context is shared.

**`AccountServiceTest`** (20 tests):
- Setup: `@Mock UserAccountRepository repository`, `@Mock PasswordEncoder passwordEncoder`, `Clock clock = Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC)`, and `service = new AccountService(repository, passwordEncoder, clock)` in `@BeforeEach`. Use the default (strict) Mockito stubs and stub only what each test uses.
- Stubs for every "accepted" test: `existsByEmail(anyString())` -> false, `passwordEncoder.encode(any())` -> `"{bcrypt}stub"`, `repository.saveAndFlush(any())` -> its argument (`thenAnswer(invocation -> invocation.getArgument(0))`).
- Tests:
  - `registerShouldSaveNormalisedEmailEncodedHashAndClockTime`: `register("  Jane.Doe@Example.COM ", "s3cret-pass")` returns an account with email `jane.doe@example.com`, hash `{bcrypt}stub` and `createdAt` `2026-12-02T10:00:00Z`. Also verify `existsByEmail("jane.doe@example.com")` and `encode("s3cret-pass")`.
  - `registerShouldPassThePasswordUntrimmedToTheEncoder`: `"  pass word  "` -> `verify(passwordEncoder).encode("  pass word  ")`.
  - `registerShouldThrowDuplicateWhenTheEmailExists`: `existsByEmail` -> true. Expect `DuplicateEmailException` with message `Email already registered`. Verify `verifyNoInteractions(passwordEncoder)` and `verify(repository, never()).saveAndFlush(any())`.
  - `registerShouldMapAUniqueKeyViolationToDuplicate` (AC8): `existsByEmail` -> false, `encode` -> stub, `saveAndFlush(any())` -> `thenThrow(new DataIntegrityViolationException("uk_user_account_email"))`. Expect `DuplicateEmailException` with message `Email already registered`.
  - `@ParameterizedTest @NullAndEmptySource @MethodSource registerShouldRejectInvalidEmails`: null, `""`, `"   "`, `EMAIL_255`, `"jane doe@example.com"`, `"josé@example.com"` (6). Use a valid password `"Zq9#x123"`. Expect `IllegalArgumentException` with message exactly `Email is invalid`, then `verifyNoInteractions(repository, passwordEncoder)`.
  - `@ParameterizedTest @NullAndEmptySource @MethodSource registerShouldRejectInvalidPasswords`: null, `""`, `"Zq9#x12"`, `"a".repeat(73)`, `"é€".repeat(30)` (5). Use the valid email `"jane@example.com"`. Expect `IllegalArgumentException` with message exactly `Password is invalid`, then `verifyNoInteractions(repository, passwordEncoder)`.
  - `@ParameterizedTest @MethodSource registerShouldAcceptBoundaryPasswords`: `"Zq9#x123"`, `"a".repeat(72)`, `"€".repeat(24)` (3). The returned account is not null, and `encode` is called with that exact value.
  - `registerShouldAcceptA254CharacterEmail`: `EMAIL_254` is stored as is (already lowercase).
  - `registerShouldCheckTheEmailBeforeThePassword`: `register("josé@example.com", "short")` -> `Email is invalid`, then `verifyNoInteractions(repository, passwordEncoder)`.

**`AccountServiceIntegrationTest`** (2 tests; `@Autowired AccountService`, `UserAccountRepository`, `PasswordEncoder`, `JdbcTemplate`; `String id = UUID.randomUUID().toString()` per test):
- `registerShouldStoreNormalisedEmailAndBcryptHash` (AC6): `register("  Mixed.Case-" + id + "@Example.COM ", "s3cret-pass")`. Then:
  - the returned id is not null;
  - `repository.findByEmail("mixed.case-" + id + "@example.com")` is present;
  - its hash starts with `{bcrypt}`, is not `s3cret-pass`, and `passwordEncoder.matches("s3cret-pass", hash)` is true;
  - `createdAt` is not null;
  - `select count(*) from user_account where email = ?` (as `Long`) is 1.
- `registerShouldRejectACaseOrSpaceVariantOfAnExistingEmail` (AC7): register `"mixed.case-" + id + "@example.com"`, then read the hash. `register(" MIXED.case-" + id + "@example.com", "an0ther-pass")` throws `DuplicateEmailException`, whose message is `Email already registered` and does not contain `id`. The count stays 1 and the hash is unchanged.

**`AccountRegistrationEdgeCaseTest`** (6 tests, Phase 3; `@SpringBootTest`, the same autowiring and UUID emails, plus `@Autowired Clock clock`):
- `overLongPasswordShouldNotMatchAStored72ByteAccount`: register with `"a".repeat(72)` and read the stored hash. `passwordEncoder.matches("a".repeat(72) + "b", hash)` is false, and `matches("a".repeat(72), hash)` is true.
- `surroundingSpacesInThePasswordShouldBeKept`: register with `"  pass word  "`. The stored hash matches `"  pass word  "` and does not match `"pass word"`.
- `multibyte72BytePasswordShouldRoundTrip`: register with `"€".repeat(24)`. The stored hash matches it.
- `invalidInputShouldNotBeEchoedInTheMessage` (AC9):
  - `String rejectedEmail = "josé-" + id + "@example.com"`. `register(rejectedEmail, "Zq9#x123")` throws `IllegalArgumentException` whose message is `Email is invalid` and `doesNotContain(rejectedEmail)` and `doesNotContain(id)`. `select count(*) from user_account where email = ?` for `rejectedEmail` is 0.
  - `String rawShort = "Zq" + id.substring(0, 5)` (7 characters). `register("short-" + id + "@example.com", rawShort)` throws `IllegalArgumentException` whose message is `Password is invalid` and `doesNotContain(rawShort)`.
- `email254ShouldPersistAndReadBack` (AC9, real `VARCHAR(254)` boundary):
  - `String email254 = "a".repeat(64) + "@" + id + "b".repeat(149) + ".com"`. Assert it has size 254; it is unique per test because of `id`.
  - `register(email254, "Zq9#x123")`. `repository.findByEmail(email254)` is present and its `getEmail()` equals `email254`.
- `uniqueKeyViolationThroughTheRealRepositoryShouldMapToDuplicate` (AC8, the real-repository mapping):
  - `String email = "race-" + id + "@example.com"`. `accountService.register(email, RAW_VALID)` through the bean, then read the stored hash.
  - `UserAccountRepository racing = Mockito.mock(UserAccountRepository.class, AdditionalAnswers.delegatesTo(repository));` and `doReturn(false).when(racing).existsByEmail(email);`. This is a plain mock delegating to the real Spring Data repository: no `@MockitoBean` / `@MockitoSpyBean`, so the shared context stays cached.
  - `AccountService racingService = new AccountService(racing, passwordEncoder, clock);` built **outside** the lambda.
  - `assertThatThrownBy(() -> racingService.register(email, RAW_VALID))` -> `isInstanceOf(DuplicateEmailException.class)` and `hasMessage("Email already registered")`.
  - `select count(*) from user_account where email = ?` is still 1, and the stored hash is unchanged.
  - Imports: `org.mockito.AdditionalAnswers`, `org.mockito.Mockito`, static `org.mockito.Mockito.doReturn`.

**Code style for Sonar (AC13: 0 new issues, no hotspots).**
- Test classes and test methods are package-private (`java:S5786`).
- Chain consecutive AssertJ assertions on the same subject (`java:S5853`). Use the AssertJ idioms `isNull()`, `isEmpty()`, `startsWith` and so on (`java:S5838`).
- Each `assertThatThrownBy` lambda contains exactly one call that can throw. Build arguments such as `"a".repeat(73)` or `second` before the lambda (`java:S5778`).
- A string literal used three or more times in one class becomes a `private static final` constant (`java:S1192`).
- **Hard-coded credentials (`java:S2068`)**: no field, constant or local variable whose name contains `password`, `passwd`, `pwd`, `passphrase` or `secret` may be assigned a string literal, in main or test code. Name raw test values `RAW_*` / `raw*` (for example `RAW_VALID = "Zq9#x123"`). In main code, pass the message literals straight to the `IllegalArgumentException` / `super(...)` call, as in Contracts.
- Group cases that differ only by input into `@ParameterizedTest`, as listed (`java:S5976`).

### Gotchas
- **bcrypt silently truncates in `matches` (A1).** Verified on Spring Security 7.1.2:
  - `matches("a".repeat(73), hashOf("a".repeat(72)))` returns **true** without the guard;
  - `encode` above 72 bytes throws `IllegalArgumentException("password cannot be more than 72 bytes")`;
  - `matches(null, hash)` and `matches(x, null)` return false natively;
  - `matches("x", "nohash")` throws `IllegalArgumentException`. Every stored hash comes from `encode` and carries `{bcrypt}`, so the last case cannot occur.
  Never call `BCryptPasswordEncoder` directly; always go through the `PasswordEncoder` bean or `LengthLimitedPasswordEncoder`. Source: research run against the 7.1.2 jar (roadmap Log 2026-12-02); https://docs.spring.io/spring-security/reference/features/authentication/password-storage.html
- **Keep exactly one `UserDetailsService`.** Adding only a `PasswordEncoder` bean is compatible with `EcommerceApplicationTests.java:62-69`. Spring Security wires it into the (empty) in-memory store, and form login and HTTP Basic stay disabled (`SecurityConfig.java:21-22`). Do not add `AccountUserDetailsService` (slice 03).
- **`ddl-auto=validate`:** the entity must match V3 (`Instant` <-> `DATETIME(6)`, as `CustomerOrder.java:80-81` <-> `V1__create_schema.sql:44`). Never edit V1 or V2, and never relax `validate`.
- **Shared `@SpringBootTest` context:** `@SpringBootTest` classes are not `@Transactional` and share one cached H2 database, so committed rows persist across classes. Use UUID-based emails, and never assert global `user_account` counts or emptiness. `@DataJpaTest` rolls back per test and has its own context.
- **Real-repository mapping test:** `uniqueKeyViolationThroughTheRealRepositoryShouldMapToDuplicate` proves that a real unique-key violation from the real Spring Data repository is translated to `DataIntegrityViolationException` and mapped by `register` to `DuplicateEmailException`, with the row and the hash unchanged. `AdditionalAnswers.delegatesTo` calls the real repository proxy, so its transaction handling and exception translation stay in place. The test builds `AccountService` directly, so it says nothing about `@Transactional` on the bean (A6). Do not add `AopUtils.isAopProxy` checks.
- **Null-safe JDBC results:** keep `queryForObject` results as `Integer` / `Long` and assert them with AssertJ (`SeedData.java:13-19`). Never auto-unbox them into `int` / `long`.
- **First-level cache in `@DataJpaTest`:** `findByEmail` after `saveAndFlush` in the same test returns the cached instance. That is fine for the assertions. The protected constructor is covered by the `@SpringBootTest` reads (`findByEmail` in a new persistence context).
- **Not `@Transactional` (A6):** do not annotate `AccountService` or `register`. `SimpleJpaRepository.saveAndFlush` and `existsByEmail` are transactional on their own.
- **No separate 72-character branch (A12):** `isAcceptablePassword` has exactly three conditions. Adding `raw.length() <= 72` would create a branch no input can reach.
- **Nullability annotations (Spring Security 7, JSpecify):** the `PasswordEncoder` interface may carry `@Nullable` annotations. The overrides in Contracts compile without them. If SonarQube Cloud reports a contract-change issue on the overrides (for example `java:S2638`), add the same `org.jspecify.annotations.Nullable` annotations as the interface in the resolved jar. That is a fix in code, never an exclusion. In 7.x, `PasswordEncoder.encode` may return `@Nullable String`. Mirror the delegate's annotation on the `encode` override; do not add a null check, which would be an uncovered branch.
- **`delegatesTo` fallback:** if `uniqueKeyViolationThroughTheRealRepositoryShouldMapToDuplicate` fails with an access or `NoSuchMethodException` error from `AdditionalAnswers.delegatesTo` on the Spring Data JDK proxy, replace it with a small hand-written `UserAccountRepository` stand-in whose `existsByEmail` returns `false` and whose `saveAndFlush` calls the real `repository.saveAndFlush`. Same assertions; log it as a deviation.
- **bcrypt is slow on purpose:** each `encode` / `matches` takes tens of milliseconds. Do not loop over encodings in tests.
- **RED compile failures:** Maven stops at `testCompile` when a RED test references a missing type. That is the expected red reason for T1.0 and T2.0. Between T1.1 and T1.4 the test sources do not compile (main sources do). Run the focused command only after T1.4.
- **PowerShell `-D` flags:** quote them (`"-Dtest=UserAccountTest,LengthLimitedPasswordEncoderTest"`). Git Bash needs no quotes.
- **Local JDK:** set `JAVA_HOME` to JDK 21 first (PowerShell `$env:JAVA_HOME="C:\Program Files\Java\jdk-21"`, Git Bash `export JAVA_HOME="C:\Program Files\Java\jdk-21"`). Always use `clean` for counted runs, because stale Surefire reports inflate counts.
- **SonarQube Cloud failure procedure:** `PRPs/quality-02-sonarcloud.md:489-506` (read the job log, use the read-only API calls, fix in code, `status: blocked` for hotspots or plan limits).
- **Commands copied from Markdown tables:** this PRP's commands use no `|` (the coverage check passes two `-Pattern` values instead of an alternation). If any table cell ever shows `\|`, that is the Markdown escape; type a plain `|` in PowerShell.

## Commands
All commands run from `C:\Users\Admin\workspace\ecommerce-app` with `JAVA_HOME` set to JDK 21.

| Purpose | Command | Baseline |
|---|---|---|
| build + all gates | PowerShell: `$env:JAVA_HOME="C:\Program Files\Java\jdk-21"; .\mvnw.cmd -B -ntp clean verify`. Git Bash: `export JAVA_HOME="C:\Program Files\Java\jdk-21"; ./mvnw.cmd -B -ntp clean verify` | passes: 238 tests, 0 failures, `You have 0 Checkstyle violations.`, `BugInstance size is 0` (`main` 3a5cc11, orchestrator 2026-12-02) |
| static | `.\mvnw.cmd -B -ntp compile checkstyle:check spotbugs:check` (Git Bash/CI form: `bash ./mvnw -B -ntp compile checkstyle:check spotbugs:check`) | passes: BUILD SUCCESS, 0 violations, `BugInstance size is 0` (3a5cc11) |
| focused tests, Phase 1 | `.\mvnw.cmd -B -ntp test "-Dtest=UserAccountTest,LengthLimitedPasswordEncoderTest,UserAccountRepositoryTest,AccountStoreContextTest"` | not run (classes are new) |
| focused tests, Phase 2 | `.\mvnw.cmd -B -ntp test "-Dtest=AccountServiceTest,AccountServiceIntegrationTest"` | not run (classes are new) |
| focused tests, Phase 3 | `.\mvnw.cmd -B -ntp test "-Dtest=AccountRegistrationEdgeCaseTest"` | not run (class is new) |
| scope check | `git diff --name-status 3a5cc11ad33bd221e7cff5718eb85e5a89368d4c -- src pom.xml checkstyle.xml spotbugs-exclude.xml README.md .github` | prints nothing at base |
| coverage check | after `clean verify`: `Select-String -Path target\site\jacoco\jacoco.csv -Pattern ',com\.example\.ecommerce\.account,', ',SecurityConfig,'` (two patterns, no alternation; columns: GROUP, PACKAGE, CLASS, INSTRUCTION_MISSED, INSTRUCTION_COVERED, BRANCH_MISSED, BRANCH_COVERED, LINE_MISSED, LINE_COVERED, ...) | the report and its header exist on 3a5cc11 (`target/site/jacoco/jacoco.csv`); the account rows are new |
| PR checks | `gh pr checks <PR>` | n/a (PR does not exist yet) |
| Sonar status (read-only) | PowerShell: `curl.exe -s "https://sonarcloud.io/api/qualitygates/project_status?projectKey=aplintell_ecommerce-app&pullRequest=<N>"`; `curl.exe -s "https://sonarcloud.io/api/issues/search?componentKeys=aplintell_ecommerce-app&pullRequest=<N>&resolved=false"`; `curl.exe -s "https://sonarcloud.io/api/hotspots/search?projectKey=aplintell_ecommerce-app&pullRequest=<N>&status=TO_REVIEW"` | n/a. Worked on PR #9 (quality-02 Execution log) |

## Run the app
Not needed. This slice adds no route, page or other user-visible behaviour (roadmap A18 "After 01"). Every AC is proven by tests, static checks, the scope and coverage commands, CI and read-only SonarQube Cloud calls. Nothing writes to a shared backend.

## Phases

### Phase 1: Account table, entity, repository, encoder and the PasswordEncoder bean
**Agent:** backend-developer (T1.0 by test-writer)
**Depends on:** none
**Red:** T1.0 (test-writer). The four test classes are written from Contracts before any production code. The focused Phase 1 command fails at `testCompile` with `cannot find symbol` for `UserAccount`, `UserAccountRepository` and `LengthLimitedPasswordEncoder`. Record the output in the Execution log. After T1.4, `AccountStoreContextTest.passwordEncoderBeanShouldBeTheLengthLimitedEncoder` fails on its assertion (0 `PasswordEncoder` beans) until T1.5.
**Verify:**
1. The focused Phase 1 tests -> `Tests run: 49, Failures: 0, Errors: 0` (or more, if the test-writer added cases).
2. `.\mvnw.cmd -B -ntp clean verify` -> BUILD SUCCESS, at least 287 tests, 0 failures/errors, `You have 0 Checkstyle violations.`, `BugInstance size is 0`.
3. `static` -> BUILD SUCCESS.
4. Commit only the Phase 1 paths, staged by path: the four test files, V3, the three `account` classes, `SecurityConfig.java`, plus this PRP and `PRPs/login-roadmap.md`.

- [x] **T1.0** TEST `src/test/java/com/example/ecommerce/account/UserAccountTest.java`, `src/test/java/com/example/ecommerce/account/LengthLimitedPasswordEncoderTest.java`, `src/test/java/com/example/ecommerce/account/UserAccountRepositoryTest.java` and `src/test/java/com/example/ecommerce/account/AccountStoreContextTest.java`: CREATE them exactly per Contracts "Test classes" (33 + 9 + 4 + 3 tests), following "Code style for Sonar". Patterns: `CardNumbersTest.java:1-27`, `ProductRepositoryTest.java:1-29`, `EcommerceApplicationTests.java:19-47`. Expected red: test compilation fails with `cannot find symbol` for the three missing types, with no other error. Covers: AC1, AC2, AC3, AC4, AC5
- [x] **T1.1** CREATE `src/main/resources/db/migration/V3__create_user_account.sql`: exactly the DDL in Contracts. Pattern: `V1__create_schema.sql:27-46`. Covers: AC1, AC2
- [x] **T1.2** CREATE `src/main/java/com/example/ecommerce/account/UserAccount.java`: entity, constants and static helpers exactly per Contracts. Pattern: `CustomerOrder.java:25-31,80-81,86-109`. Covers: AC1, AC3
- [x] **T1.3** CREATE `src/main/java/com/example/ecommerce/account/UserAccountRepository.java`: `findByEmail` and `existsByEmail` per Contracts. Pattern: `CategoryRepository.java:1-10`. Covers: AC2
- [x] **T1.4** CREATE `src/main/java/com/example/ecommerce/account/LengthLimitedPasswordEncoder.java`: exactly the Contracts code (javadoc included). After this task the test sources compile. Covers: AC4
- [x] **T1.5** MODIFY `src/main/java/com/example/ecommerce/config/SecurityConfig.java`: add only the two imports and the `passwordEncoder()` bean method per Contracts. Leave the class javadoc, the filter chain and the `InMemoryUserDetailsManager` bean unchanged (A10). Covers: AC5

### Phase 2: DuplicateEmailException and AccountService.register
**Agent:** backend-developer (T2.0 by test-writer)
**Depends on:** Phase 1
**Red:** T2.0 (test-writer). The focused Phase 2 command fails at `testCompile` with `cannot find symbol` for `AccountService` and `DuplicateEmailException`. Record it in the Execution log. After T2.1, only `AccountService` is missing.
**Verify:**
1. The focused Phase 2 tests -> `Tests run: 22, Failures: 0, Errors: 0` (or more).
2. `.\mvnw.cmd -B -ntp clean verify` -> BUILD SUCCESS, at least 309 tests, 0 failures/errors, `You have 0 Checkstyle violations.`, `BugInstance size is 0`.
3. `static` -> BUILD SUCCESS. If SpotBugs reports `EI_EXPOSE_REP2` on an `AccountService` field, apply A9 in T2.2 and re-run. Any other finding is fixed in code.
4. Commit only the Phase 2 paths: the two test files, the two `account` classes and, only under A9, `spotbugs-exclude.xml`.

- [x] **T2.0** TEST `src/test/java/com/example/ecommerce/account/AccountServiceTest.java` and `src/test/java/com/example/ecommerce/account/AccountServiceIntegrationTest.java`: CREATE them exactly per Contracts (20 + 2 tests), following "Code style for Sonar". Pattern: `CartServiceTest.java:1-48` (Mockito), `EcommerceApplicationTests.java:19-30` (Spring). Expected red: `cannot find symbol` for `AccountService` and `DuplicateEmailException`, with no other compile error. Covers: AC6, AC7, AC8, AC9
- [x] **T2.1** CREATE `src/main/java/com/example/ecommerce/account/DuplicateEmailException.java`: per Contracts (fixed message, no cause, A5). Pattern: `EmptyCartException.java:1-8`. Covers: AC7, AC8
- [x] **T2.2** CREATE `src/main/java/com/example/ecommerce/account/AccountService.java`: exactly the Contracts fields, constructor and `register`. It is not `@Transactional` (A6) and logs nothing. Pattern: `CheckoutService.java:32-51`. A9 contingency only: if `static` reports `EI_EXPOSE_REP2` on an `AccountService` field, MODIFY `spotbugs-exclude.xml` with one exact class + field `Match` per reported field and the A9 comment, then record it in the Execution log. Covers: AC6, AC7, AC8, AC9, AC11

### Phase 3: Cross-phase edge cases, regression, coverage and CI evidence
**Agent:** test-writer
**Depends on:** Phase 2
**Red:** none. This is the final test-writer phase: the T3.1 tests are cross-phase edge tests over finished code and are expected to pass at once. If one fails, the production code is wrong: fix it in this phase and never weaken the test.
**Verify:**
1. The focused Phase 3 test -> `Tests run: 6, Failures: 0, Errors: 0` (or more).
2. `.\mvnw.cmd -B -ntp clean verify` -> BUILD SUCCESS, at least 315 tests, 0 failures/errors, `You have 0 Checkstyle violations.`, `BugInstance size is 0`.
3. `static` -> BUILD SUCCESS.
4. The scope check and the coverage check, as in T3.2.

- [x] **T3.1** TEST `src/test/java/com/example/ecommerce/account/AccountRegistrationEdgeCaseTest.java`: CREATE with the 6 tests from Contracts, following "Code style for Sonar". Pattern: `EcommerceApplicationTests.java:19-30`. `uniqueKeyViolationThroughTheRealRepositoryShouldMapToDuplicate` is the real-repository mapping test (Gotchas). Covers: AC4, AC6, AC8, AC9
- [x] **T3.2** RUN the local regression, scope and coverage checks, and record every output in the Execution log:
  0. Commit `AccountRegistrationEdgeCaseTest.java` first (the Phase 3 commit, staged by path), because `git diff` does not list untracked files. Then `git status --porcelain src` must print nothing.
  1. `.\mvnw.cmd -B -ntp clean verify`: record the total test count (at least 315), `You have 0 Checkstyle violations.` and `BugInstance size is 0`.
  2. Scope check (Commands). The output lists exactly:
     - `A` for `src/main/resources/db/migration/V3__create_user_account.sql`;
     - `A` for the five `src/main/java/com/example/ecommerce/account/*.java` files;
     - `M` for `src/main/java/com/example/ecommerce/config/SecurityConfig.java`;
     - `A` for the seven test files under `src/test/java/com/example/ecommerce/account/`;
     - `M spotbugs-exclude.xml`, but only if A9 was applied.
     Nothing else: no templates, static files, README, pom, V1/V2 or existing test files.
  3. `git diff 3a5cc11ad33bd221e7cff5718eb85e5a89368d4c -- src/main/java/com/example/ecommerce/config/SecurityConfig.java`: only `+` lines (the two imports, the blank lines, the javadoc and the bean method), and **0 `-` lines** apart from the `--- a/...` file header.
  4. Coverage check (Commands): each `com.example.ecommerce.account` row (`UserAccount`, `LengthLimitedPasswordEncoder`, `DuplicateEmailException`, `AccountService`) has `BRANCH_MISSED` = 0 and `LINE_MISSED` = 0, and the `SecurityConfig` row has `LINE_MISSED` = 0. If not, add the missing test in this phase. A `LINE_MISSED` on `UserAccount` is most likely the protected JPA constructor. Cover it with a read in a fresh persistence context (for example `findByEmail` in a `@SpringBootTest` method, outside the saving transaction), never through reflection.

  Covers: AC1, AC5, AC10, AC11
- [x] **T3.3** RUN the PR evidence, after the PR into `main` is open:
  1. `gh pr checks <PR> --watch` -> `Tests and coverage`, `Checkstyle`, `SpotBugs`, `SonarQube Cloud analysis` and `Build and test (JDK 21)` all pass, and no other listed row fails.
  2. Run the three read-only Sonar calls (Commands "Sonar status") for `pullRequest=<PR>`:
     - `project_status` -> `"status":"OK"`;
     - issues -> `"total":0`;
     - hotspots `TO_REVIEW` -> total 0.
  3. If anything fails, follow the Sonar failure procedure (`PRPs/quality-02-sonarcloud.md:489-506`): fix in code with TDD, re-run the Phase 3 Verify and push. No exclusions (A13). A hotspot that cannot be fixed in code means `status: blocked`, and the keys go to the user.
  Record the raw outputs in the Execution log.

  Covers: AC12, AC13

## Test plan
| AC | Test type | Test file | What it proves | Evidence | Evidence steps and expected result |
|---|---|---|---|---|---|
| AC1 | Spring context + existing | `src/test/java/com/example/ecommerce/account/AccountStoreContextTest.java`, `src/test/java/com/example/ecommerce/EcommerceApplicationTests.java` (unchanged) | V3 applied, table queryable, `validate` passes, V1/V2 untouched | tests-only (schema internals, no user-visible surface in this slice) | Focused Phase 1 run -> `AccountStoreContextTest` 3/3. `clean verify` -> `EcommerceApplicationTests` 3/3. T3.2 scope check shows no V1/V2 change |
| AC2 | `@DataJpaTest` | `src/test/java/com/example/ecommerce/account/UserAccountRepositoryTest.java` | Derived queries; unique key rejects a second row | tests-only (persistence internals) | Focused Phase 1 run -> `UserAccountRepositoryTest` 4/4 |
| AC3 | unit | `src/test/java/com/example/ecommerce/account/UserAccountTest.java` | Normalisation, ASCII rule, length/byte limits, getters | tests-only (domain helpers) | Focused Phase 1 run -> `UserAccountTest` 33/33 |
| AC4 | unit + cross-phase | `src/test/java/com/example/ecommerce/account/LengthLimitedPasswordEncoderTest.java`, `src/test/java/com/example/ecommerce/account/AccountRegistrationEdgeCaseTest.java` | bcrypt prefix, null safety, the 72-byte prefix-match guard | tests-only (crypto internals) | Focused runs -> 9/9 and 6/6. `matchesShouldRejectMoreThan72BytesEvenWhenThePrefixMatches` and `overLongPasswordShouldNotMatchAStored72ByteAccount` pass |
| AC5 | Spring context + existing + diff | `AccountStoreContextTest.java`, `EcommerceApplicationTests.java` (unchanged) | One `PasswordEncoder` bean (`LengthLimitedPasswordEncoder`); chain and user store unchanged | cli-output | `clean verify` -> both classes green. T3.2 step 3: `git diff 3a5cc11ad33bd221e7cff5718eb85e5a89368d4c -- src/main/java/com/example/ecommerce/config/SecurityConfig.java` shows only added lines and 0 `-` lines (besides the `--- a/` header) |
| AC6 | unit (Mockito) + integration | `src/test/java/com/example/ecommerce/account/AccountServiceTest.java`, `src/test/java/com/example/ecommerce/account/AccountServiceIntegrationTest.java`, `AccountRegistrationEdgeCaseTest.java` | Normalised email, `{bcrypt}` hash, clock time, untrimmed password | tests-only (service internals; the sign-up page arrives in slice 02) | Focused Phase 2 run -> 22/22. Focused Phase 3 run -> 6/6 |
| AC7 | unit + integration | `AccountServiceTest.java`, `AccountServiceIntegrationTest.java` | Case/space-variant duplicate rejected, message without email, nothing changed | tests-only (service internals) | Focused Phase 2 run -> `registerShouldThrowDuplicateWhenTheEmailExists` and `registerShouldRejectACaseOrSpaceVariantOfAnExistingEmail` pass |
| AC8 | `@DataJpaTest` + unit + integration | `UserAccountRepositoryTest.java`, `AccountServiceTest.java`, `AccountRegistrationEdgeCaseTest.java` | Unique key exists; the unique-key violation maps to `DuplicateEmailException`, also when a real unique-key violation comes from the real Spring Data repository (translated to `DataIntegrityViolationException`, row and hash unchanged) | tests-only (concurrency proven deterministically in three parts, A7) | `uniqueKeyShouldRejectASecondRowWithTheSameEmail`, `registerShouldMapAUniqueKeyViolationToDuplicate` and `uniqueKeyViolationThroughTheRealRepositoryShouldMapToDuplicate` pass |
| AC9 | unit + integration | `AccountServiceTest.java`, `AccountRegistrationEdgeCaseTest.java` | Invalid email/password -> `IllegalArgumentException` with fixed messages; no repository/encoder call; no row | tests-only (service internals) | Focused runs -> the parameterized reject tests (6 + 5 cases), the boundary tests, `invalidInputShouldNotBeEchoedInTheMessage` (exact messages, `doesNotContain` of the distinctive inputs, no row) and `email254ShouldPersistAndReadBack` pass |
| AC10 | full regression + scope | all tests; git | No visible change, no existing test changed, count at least 315 | cli-output | T3.2 steps 1-2: `Tests run: N, Failures: 0, Errors: 0` with N >= 315; the scope check output lists only the files named in T3.2 |
| AC11 | static + coverage | build output; `target/site/jacoco/jacoco.csv` | 0 Checkstyle, 0 SpotBugs, full line/branch coverage of new classes | cli-output | `You have 0 Checkstyle violations.`, `BugInstance size is 0`. Coverage check -> account rows with `BRANCH_MISSED` 0 and `LINE_MISSED` 0; `SecurityConfig` `LINE_MISSED` 0 |
| AC12 | CI | `.github/workflows/ci.yml` (unchanged) | CI green on this PR | cli-output | `gh pr checks <PR>` -> the five named rows pass; no listed row fails |
| AC13 | SonarQube Cloud | PR analysis | Quality Gate OK, 0 issues, 0 unreviewed hotspots | http | The three GET calls in Commands "Sonar status" -> `"status":"OK"`, `"total":0`, hotspots total 0. Public project, read-only. The fallback is the SonarQube Cloud PR page (manual) |

## Edge cases and errors
- Email with surrounding spaces or upper case -> stored trimmed and lowercased. A duplicate is detected on the normalised value (AC6, AC7; T1.2, T2.2).
- Email that is blank after trimming, over 254 characters, contains an inner space, a tab, DEL or non-ASCII (`josé@...`) -> `IllegalArgumentException("Email is invalid")`, with no repository call and no row (AC3, AC9; T1.2, T2.2, T3.1).
- Email without `@` (for example `not-an-email`) -> accepted by `register` in this slice. The format check comes in slice 02 (A2, Out of scope).
- Password with leading or trailing spaces -> kept exactly. The hash matches only the untrimmed value (AC6; T3.1).
- Password of 72 characters or fewer but over 72 UTF-8 bytes (`"é€"` x 30) -> `IllegalArgumentException("Password is invalid")`, so `encode` never throws the library exception (AC9).
- Login-style `matches` with a longer password that shares the first 72 bytes -> `false` (AC4; T1.4, T3.1).
- `matches` with a `null` raw value or a `null` hash -> `false`, no exception (AC4).
- A hash without the `{id}` prefix -> the delegate throws `IllegalArgumentException`. This cannot happen, because all hashes come from `encode` (Gotchas).
- Two concurrent registrations of the same email -> the unique key rejects the second insert, and `register` maps it to `DuplicateEmailException` (AC8; A6, A7; T2.0, T3.1).
- A 254-character email -> stored in full in `VARCHAR(254)` and found again by `findByEmail` (AC9; T3.1).
- The database is unavailable during `register` -> the Spring `DataAccessException` propagates unchanged (no caller in this slice; slice 02's controller falls back to the existing generic error page).
- Both email and password invalid -> `Email is invalid` (AC9).

## Rollback
- Code: revert the PR's merge commit on `main` (`git revert`, no force-push). That removes the account classes, the encoder bean and V3. Nothing else depends on them in this slice.
- Database: the default and test profiles use in-memory H2, so nothing persists. On a persistent MySQL (`prod`) where V3 already ran, reverting the code while the `user_account` table and the `flyway_schema_history` version `3` row remain makes Flyway validation fail at startup ("applied migration not resolved locally"). Choose one:
  - keep `V3__create_user_account.sql` in the reverted code (the unused table is harmless);
  - or, as a deliberate manual step after a backup, run `DROP TABLE user_account;` and `DELETE FROM flyway_schema_history WHERE version = '3';`. Dropping the table is **irreversible**: every registered account and hash is lost.
- Later slices (02-05) build on this one. Revert them first if they have merged.

## Revision log
- v1 2026-12-02: initial draft against `main` 3a5cc11 (quality-01 and quality-02 merged). It follows roadmap row 01 and the decisions D1, D6-D9 and A1, A2, A4, A15-A18. The proven design of the deleted slice 01 is reused (V3 DDL, entity, repository, encoder, service), with these differences:
  - `DuplicateEmailException` is top-level (A5);
  - `register` enforces the ASCII-only email (D4) and the password policy itself (A3);
  - the over-72-byte guard is documented as a security control (A1 correction, roadmap Log);
  - the concurrent duplicate is proven in two deterministic halves, and the real race test is out of scope (A7);
  - full line and branch coverage is planned for the Sonar new-code gate (AC11, AC13).
  Layout: 12 tasks (Phase 1: 6, Phase 2: 3, Phase 3: 3), 7 production files (plus `spotbugs-exclude.xml` only under A9), 7 new test files with at least 76 tests.
- v2 2026-12-02: prp-reviewer round 1 (NEEDS_CHANGES, 7/10). All points applied; still 12 tasks (6/3/3).
  - B1: new `AccountRegistrationEdgeCaseTest.uniqueKeyViolationThroughTheRealRepositoryShouldMapToDuplicate`. It drives the real repository and database through a delegating Mockito mock with `existsByEmail` forced to `false`, so the shared context stays cached. It proves that a real unique-key violation is translated to `DataIntegrityViolationException` and mapped to `DuplicateEmailException` (wording corrected in v3). Updated: AC8, A6, A7, T3.1 Covers, the Test plan AC8 row and a new Gotcha.
  - B2: A5 records the orchestrator-verified profile facts ("Sonar way core" `AaIrsrEztKbJNLyCtVC6`; `java:S1166`, `java:S2139` and `java:S1192` inactive; `java:S2068` active). The contingency is now `status: blocked` and ask the user, never chaining the cause. The production comment no longer cites the PRP.
  - N3: the coverage check uses two `-Pattern` values (no `\|`), and the Gotcha is generalised.
  - N4: roadmap row 01 `~Tasks` is now 12.
  - N5: `invalidPasswordShouldLeaveNoRow` is replaced by `email254ShouldPersistAndReadBack` (the real `VARCHAR(254)` boundary).
  - N6: the non-ASCII test becomes `invalidInputShouldNotBeEchoedInTheMessage`, with `doesNotContain` on distinctive inputs.
  - N7: T3.2 step 4 adds the protected-constructor note (fresh-context read, never reflection).
  - N8: AC5 evidence expects 0 `-` lines.
  - N9: A14 states that AC13 assumes quality-02 is merged.
  - Counts: Phase 3 has 6 tests, so at least 77 new tests and at least 315 in total.
- v3 2026-12-02: prp-reviewer round 2 (NEEDS_CHANGES, 8/10), text-only; still 12 tasks and the same counts.
  - Blocking: the false claim that the real-repository test fails under `@Transactional` / `UnexpectedRollbackException` is removed. The test builds `AccountService` directly, and a mapped `RuntimeException` passes through an outer transaction unchanged. A6 is rewritten: no `@Transactional`, because there is no atomic multi-statement work and the unique key closes the window; keeping it out is a simplicity rule. AC8, the Gotcha, T3.1, the Test plan AC8 row and the v2 B1 entry now describe the test as proving that a real unique-key violation is translated and mapped.
  - Non-blocking:
    - the reject tests of `UserAccountTest` take `String` parameters;
    - the roadmap Log has a v2 line;
    - `registerShouldCheckTheEmailBeforeThePassword` verifies no interactions;
    - a Gotcha covers the `@Nullable` annotation on `encode`.

## Execution log
(Written by /prp-execution only.)
- 2026-12-02: execution started. Branch `feature/login-01-account-store` from `origin/main` 3a5cc11 (= base_commit, no drift).
- 2026-12-02: RED T1.0: 4 classes (33 + 9 + 4 + 3 = 49 tests) fail at testCompile with `cannot find symbol` only for UserAccount, UserAccountRepository, LengthLimitedPasswordEncoder (types Contracts define for Phase 1); checkstyle on the new tests: 0 violations. Command: `mvnw test -Dtest=UserAccountTest,LengthLimitedPasswordEncoderTest,UserAccountRepositoryTest,AccountStoreContextTest`.
- 2026-12-02: Phase 1 verified by the orchestrator: focused 49/49; clean verify -> 287 tests, 0 failures, 0 Checkstyle, BugInstance size 0, BUILD SUCCESS; SecurityConfig diff 0 removed lines. Deviation (within the Nullability Gotcha): LengthLimitedPasswordEncoder overrides mirror the jspecify `@Nullable` annotations of PasswordEncoder 7.1.2 (import org.jspecify.annotations.Nullable, transitive, no new dependency); no extra null-check branches. A9 contingency not needed.
- 2026-12-02: RED T2.0: AccountServiceTest (20) + AccountServiceIntegrationTest (2) fail at testCompile with `cannot find symbol` only for AccountService and DuplicateEmailException; checkstyle 0. Command: `mvnw test -Dtest=AccountServiceTest,AccountServiceIntegrationTest`.
- 2026-12-02: Phase 2 verified by the orchestrator: focused 22/22; clean verify -> 309 tests, 0 failures, 0 Checkstyle, BugInstance size 0; JaCoCo: UserAccount, LengthLimitedPasswordEncoder, AccountService, DuplicateEmailException all 0 missed instructions/branches/lines. AccountService has no @Transactional, no logger, no chained cause. A9 not needed.
- 2026-12-02: Phase 3 T3.1/T3.2 verified: AccountRegistrationEdgeCaseTest 6/6 (delegatesTo works on the Spring Data proxy; fallback not needed); clean verify -> 315 tests, 0 Checkstyle, BugInstance size 0; scope: only A under src/test/java/.../account/, A for 5 account classes + V3, M SecurityConfig (0 removed lines, 11 added); no templates/static/README/V1/V2/pom/.github change; JaCoCo: all account classes 0 missed branches/lines, SecurityConfig LINE_MISSED 0.
- 2026-12-02: draft PR #11 (https://github.com/aplintell/ecommerce-app/pull/11). T3.3: `gh pr checks 11` at 73f5399 -> Tests and coverage pass, Checkstyle pass, SpotBugs pass, SonarQube Cloud analysis pass, Build and test (JDK 21) pass; SonarCloud Code Analysis pass. Sonar PR 11: project_status OK (new coverage 100.0, duplication 0.0, hotspots reviewed 100.0); issues total 0; hotspots TO_REVIEW 0. No cause-preservation issue raised (A5 contingency not triggered).
- 2026-12-02: prp-validator PASS at 73f5399: AC1-AC13 MET (315 tests, 0 Checkstyle, 0 SpotBugs, 100% account coverage, scope clean, SecurityConfig 0 removed lines, PR #11 6 rows green, Sonar OK / 0 issues / 0 hotspots); TDD red proofs in 9eb3b6c and b2d4a04; privacy verified. Status done.
- 2026-12-02: review fix round 1 (PR #11, user chose A): R1-R4 fixed in 50cc530. Deviation from Contracts (user-approved via the review fix): register validates ASCII on the trimmed value before lowercasing (Kelvin sign rejected); only a violation of uk_user_account_email maps to DuplicateEmailException, other integrity violations throw IllegalStateException("Could not store the account (constraint: <name|unknown>)") without cause. Verify: 321 tests, 0 Checkstyle, 0 SpotBugs, account package 0 missed branches/lines.
- 2026-12-02: review fix round 2 (PR #11, user chose A for R5): e223b59 sets logging.level.org.hibernate.orm.jdbc.error=ERROR (its WARN line for a unique-key violation contains the email); the race test asserts captured log output has no email. R6: @throws IllegalStateException documented, isAcceptableEmail parameter renamed trimmedEmail. Verify: 321 tests, mvn verify green.
- 2026-12-02: review fix round 3 (PR #11, user chose A for R7): logging.level.org.hibernate.orm.jdbc.error changed ERROR -> OFF (Hibernate 7 logs it only at WARN/DEBUG, so ERROR already silenced it), comment corrected. Verify: 321 tests, mvn verify green.
