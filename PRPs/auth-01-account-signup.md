---
name: auth-01-account-signup
title: Sign-up page and pending registrations - no account before confirmation, bcrypt hashes, no account enumeration
type: feature
status: done
target: fullstack
base_branch: main
base_commit: 3a5cc11ad33bd221e7cff5718eb85e5a89368d4c
branch: feature/auth-01-account-signup
created: 2026-12-02
confidence: 8            # copy-ready Contracts for every file, APIs checked with javap on the resolved jars, baseline measured; residual risk: the RED-skeleton step and Sonar hotspots on password literals
series: auth
slice: 01/09
depends_on:
---

# PRP: Sign-up page and pending registrations - no account before confirmation, bcrypt hashes, no account enumeration

## Goal
Ship the first slice of the `auth` series (`PRPs/auth-roadmap.md`): a shopper can sign up at `/signup`. Sign-up **does not create an account**. It stores a **pending registration**: one row per attempt, with the normalised email, a bcrypt hash of the password, `created_at` and `expires_at`. The account (`user_account`) is created only when the shopper confirms from the emailed link. Later slices handle that: confirm in 02, request rows and the flood limit in 03, Kafka in 04, email in 05, resend in 06, purge in 07 and login in 08.

1. **Pending registration store.**
   - Flyway `V3__create_pending_registration.sql` creates `pending_registration`. The email has an index but **no unique key**: every attempt is its own, independent row, and no attempt ever replaces or edits another. Slice 02 gives each attempt its own token (roadmap D11, A14).
   - JPA entity `PendingRegistration` and `PendingRegistrationRepository`.
   - `AccountRules` holds the email and password rules.
   - A `PasswordEncoder` bean, `LengthLimitedPasswordEncoder`: bcrypt with the `{bcrypt}` prefix, never matching a password over 72 bytes.
2. **Sign-up service.** `SignUpService.signUp(email, password)` validates, computes one bcrypt hash and stores a new attempt with `expires_at = created_at + app.auth.pending-registration-ttl` (`P7D`). It never reads existing rows, so in this slice, which has no flood limit yet, every valid request does the same work. From slice 03 on, a throttled request does less; roadmap A4 records that as an accepted residual.
3. **Sign-up page.**
   - `GET /signup` shows the form.
   - `POST /signup` validates and then redirects to `GET /signup/check-email`, with the same response for every address (no account enumeration, roadmap D2, D13, A4). That page shows exactly `If this email is eligible, we've sent a verification link.`.
   - There is never an "email already in use" error (roadmap D12). A repeat sign-up is accepted like a first one.
   - The password is never echoed, logged or stored in the session.
   - Nothing links to `/signup` yet (roadmap A9).

## User stories
- As a shopper, I want to sign up with my email address and a password, so that I can confirm my address and get an account.
- As a shopper, I want clear messages when my email or password is not acceptable, so that I can fix them without retyping my email.
- As a shopper, I want my password stored only as a strong hash, so that a database leak does not reveal it.
- As a shopper, I want nobody else's sign-up for my address to change the password I chose, so that a stranger cannot take over my future account.
- As a shopper who signed up before but never confirmed, I want to sign up again without an "already in use" error, so that I receive my own verification link.
- As the shop owner, I want sign-up to never reveal whether an email address is known, so that attackers cannot harvest customer addresses.

## Acceptance criteria
- **AC1 Schema.** Given a fresh application context, then:
  - `flyway_schema_history` has exactly one successful row with `version = '3'` and `description = 'create pending registration'`;
  - table `pending_registration` matches Contracts "V3";
  - two rows with the same `email` are both stored (no unique key);
  - a row without `expires_at` is rejected with a `DataIntegrityViolationException`;
  - an `email` of 255 characters is rejected with a `DataIntegrityViolationException`, while one of 254 is stored;
  - no table named `user_account` exists (`select count(*) from information_schema.tables where lower(table_name) = 'user_account'` is `0`).

  `V1__create_schema.sql` and `V2__seed_catalog.sql` are byte-identical to `main`.
- **AC2 Rules.** Given `AccountRules`, then:
  - `normalizeEmail("  Jane.Doe@Example.COM ")` is `"jane.doe@example.com"`, and `normalizeEmail(null)` is `null`;
  - `isAcceptableEmail` is `true` for `"jane@example.com"` and for the 254-character `EMAIL_254` of Contracts;
  - it is `false` for `null`, `""`, the 255-character `EMAIL_255`, `"jane doe@example.com"`, `"josé@example.com"` and `"\u212Aelvin@example.com"` (KELVIN SIGN);
  - `isAcceptablePassword` is `false` for `null`, `"Zq9#x12"` (7 characters), `"a".repeat(73)` and `"€".repeat(25)` (75 bytes);
  - it is `true` for `"Zq9#x123"`, `"a".repeat(72)`, `"€".repeat(24)` (72 bytes) and `" ".repeat(8)`;
  - `passwordTooLong` is `true` exactly when the UTF-8 length is over 72 bytes, and `false` for `null`.
- **AC3 Password encoder.** Given the application context, then there is exactly one `PasswordEncoder` bean, and it is a `LengthLimitedPasswordEncoder`. For that encoder:
  - `encode("Zq9#x123")` starts with `{bcrypt}$2` and `matches("Zq9#x123", hash)` is `true`;
  - `matches("Zq9#x124", hash)` is `false`;
  - with `hash72 = encode("a".repeat(72))`, `matches("a".repeat(72) + "b", hash72)` is `false` and `matches("a".repeat(72), hash72)` is `true`;
  - `matches(null, hash)` and `matches("Zq9#x123", null)` are `false`;
  - `upgradeEncoding(hash)` is `false`.

  `EcommerceApplicationTests` passes unchanged: still exactly one `UserDetailsService`, the empty `InMemoryUserDetailsManager`, and no generated password.
- **AC4 Sign up.** Given `SignUpService` with a fixed clock `2026-12-02T10:00:00Z` and a TTL of `P7D`:
  - When `signUp("  Jane.Doe@Example.COM ", "Zq9#x123")` runs, then it saves exactly one `PendingRegistration` with:
    - email `jane.doe@example.com`;
    - the encoder's hash;
    - `createdAt` `2026-12-02T10:00:00Z`;
    - `expiresAt` `2026-12-09T10:00:00Z`.
  - It calls `passwordEncoder.encode("Zq9#x123")` exactly once and `repository.save` exactly once, and nothing else on either mock (it never reads existing rows).
  - When the email fails `AccountRules.isAcceptableEmail` after trimming, then it throws `IllegalArgumentException("Email is invalid")`. Inputs: `null`, `""`, `"   "`, `"jane doe@example.com"`, `"josé@example.com"`.
  - When the password fails `isAcceptablePassword`, then it throws `IllegalArgumentException("Password is invalid")`. Inputs: `null`, `""`, `"Zq9#x12"`, `"a".repeat(73)`, `"€".repeat(25)`.
  - Neither exception has a cause, and neither the repository nor the encoder is called.
- **AC5 Repeat attempts never replace each other.** Given the real repository and encoder, when `signUp("rep-<uuid>@example.com", "Zq9#x123")` and then `signUp("REP-<uuid>@EXAMPLE.COM", "Other#9876")` run, then:
  - `findByEmailOrderByIdAsc("rep-<uuid>@example.com")` returns 2 rows;
  - the first row's `passwordHash` equals the hash read right after the first call, matches `Zq9#x123` and does not match `Other#9876`;
  - the second row's hash matches `Other#9876` and not `Zq9#x123`;
  - in the real context, `expiresAt` minus `createdAt` is exactly `P7D` (property wiring).
- **AC6 Sign-up page.** Given an anonymous visitor, when `GET /signup`, then the response is `200` with view `account/signup`. The HTML has:
  - exactly one `<title>` `Create an account | Shop` and `<h1>Create an account</h1>`;
  - a form with `action="/signup"` and `method="post"`, containing a `_csrf` hidden input;
  - an input with `type="email"`, `id="email"`, `name="email"` and `autocomplete="email"`, and **no** `maxlength` (A2), labelled by `<label for="email">Email</label>`;
  - an input with `type="password"`, `id="password"`, `name="password"`, `autocomplete="new-password"` and `aria-describedby="password-hint"`, labelled by `<label for="password">Password</label>`;
  - the hint `<p class="muted" id="password-hint">8 to 72 characters.</p>`;
  - the button `<button type="submit" class="button primary">Create account</button>`.
- **AC7 Successful sign-up.** Given a new email `Jane.<uuid>@Example.com` and the password `Zq9#x123`, when `POST /signup` runs with CSRF, then:
  - the response is `302` with `Location: /signup/check-email` and no flash attributes;
  - `pending_registration` has exactly one row with email `jane.<uuid>@example.com`;
  - the row's `passwordHash` starts with `{bcrypt}$2` and does not contain `Zq9#x123`;
  - its `expiresAt` is exactly 7 days after its `createdAt`.
- **AC8 Identical response for a repeat sign-up, no "already in use" error.** Given a first `POST /signup` in the same test with `jane.<uuid>@example.com` / `Zq9#x123`, and that row's `passwordHash` read right after it (`firstHash`), when `POST /signup` runs with `JANE.<uuid>@EXAMPLE.COM` and `Other#9876`, then:
  - the response is identical to the first: status `302`, `Location: /signup/check-email`, `flash().attributeCount(0)` (roadmap D13);
  - a `GET` of each response's `Location` (no session, so the cart count is 0 for both) returns the same body, byte for byte;
  - that body contains `<p>If this email is eligible, we've sent a verification link.</p>` (AC10);
  - the body contains neither `already` nor `in use`, case-insensitive (roadmap D12);
  - there are now exactly 2 rows for `jane.<uuid>@example.com`, each its own independent attempt;
  - the older row (lower id) still has `firstHash`.
- **AC9 Validation.** Given an invalid field, when `POST /signup` runs with CSRF, then:
  - the response is `200` with view `account/signup`, and the page shows the message below in a `<p class="error">`;
  - no row exists for the submitted email;
  - the submitted password does not appear anywhere in the HTML;
  - for the password cases the email field is re-rendered with the entered value (`value="<email>"`).

  | email | password | message |
  |---|---|---|
  | `` (empty) | `Zq9#x123` | `Email is required` |
  | `   ` (spaces) | `Zq9#x123` | `Email is required` |
  | `not-an-email` | `Zq9#x123` | `Email is invalid` |
  | `josé-<uuid>@example.com` | `Zq9#x123` | `Email is invalid` |
  | `EMAIL_255` | `Zq9#x123` | `Email must be at most 254 characters` |
  | valid | `Zq9#x12` | `Password must be 8 to 72 characters` |
  | valid | `"a".repeat(73)` | `Password must be 8 to 72 characters` |
  | valid | `"€".repeat(25)` | `Password is too long` |
  | valid | (parameter absent) | `Password is required` |
- **AC10 Check-email page.** When `GET /signup/check-email`, then the response is `200` with view `account/check-email`. The page has:
  - exactly one `<title>` `Check your email | Shop` and `<h1>Check your email</h1>`;
  - exactly one paragraph inside `<main>`: `<p>If this email is eligible, we've sent a verification link.</p>`. This is the user's wording (roadmap D13), character for character, with an ASCII apostrophe;
  - no `<p class="muted">` and no other message text;
  - the `Continue shopping` link to `/products`.

  The text is static template text, not a `messages.properties` key (A15).
- **AC11 Security.**
  - `POST /signup` without a CSRF token gives `403`, and no row is stored.
  - After a successful sign-up in a session, the session has no `SPRING_SECURITY_CONTEXT` attribute. The session dump (Contracts "SignUpSecurityTest") contains neither the password nor the email's uuid.
  - The captured log output of a sign-up contains neither the password nor the email's uuid.
  - `AccountController`'s `signUpForm` binder allows exactly `email` and `password`. Binding `email="  a@b.com "` and `password=" Zq9#x123 "` gives `a@b.com` and ` Zq9#x123 `: the email is trimmed, the password never is. Removing the allow-list or the trimmer fails this check.
  - `SignUpForm.toString()` is `SignUpForm[email=***, password=***]` when both fields are set, and `SignUpForm[email=none, password=***]` for an empty form.
  - `PendingRegistration.toString()` is `PendingRegistration[id=<id>]`.
  - Neither `toString` ever contains the email, the password or the hash.
- **AC12 Hidden entry point and page guards.**
  - `GET /products` and `GET /cart` do not contain `href="/signup`.
  - On `GET /signup`, `for="email"` and `for="password"` each match exactly one rendered ` id="email"` / ` id="password"`.
  - The existing guards `TemplateHeadFragmentTest`, `TemplateFieldIdsTest`, `RenderedFieldIdsTest` and `RenderedPageGuardsTest` pass unchanged. The first two scan the new templates.
- **AC13 Gates.** When `.\mvnw.cmd -B -ntp clean verify` runs, then:
  - all tests pass: the 238 baseline tests plus the new ones (53 planned; floor 280 in total), with 0 failures and 0 errors;
  - Checkstyle prints `You have 0 Checkstyle violations.`, and SpotBugs prints `BugInstance size is 0`;
  - `target/site/jacoco/jacoco.xml` exists, and the build ends with BUILD SUCCESS.

  No Checkstyle suppression and no Sonar exclusion is added. `spotbugs-exclude.xml` changes only under the A7 contingency.
- **AC14 CI and Sonar.** Given the PR into `main`:
  - `gh pr checks <PR>` shows `Tests and coverage`, `Checkstyle`, `SpotBugs`, `SonarQube Cloud analysis` and `Build and test (JDK 21)` passing;
  - `api/qualitygates/project_status?projectKey=aplintell_ecommerce-app&pullRequest=<PR>` returns `"status":"OK"`;
  - `api/hotspots/search?projectKey=aplintell_ecommerce-app&pullRequest=<PR>&status=TO_REVIEW` returns a paging total of 0, or the keys are handed to the user (quality roadmap D8).

## Out of scope
These come in later slices:

| Slice | What it adds |
|---|---|
| 02 | `user_account`, tokens, the confirm page, the Hibernate SQL error logger change |
| 03 | `email_request` rows and the per-address flood limit |
| 04 | Kafka dispatch |
| 05 | Email delivery |
| 06 | Resend |
| 07 | The retention purge (roadmap A13; this slice sets `expires_at`, A12) |
| 08 | Login and logout |
| 09 | Header links and README |

Also out of scope for this slice:
- Any change to `SecurityConfig`'s filter chain or to the `InMemoryUserDetailsManager` bean (removed in slice 08).
- Any link to `/signup` from another page (roadmap A9).
- Password strength meters, a "confirm password" field, CAPTCHA, rate limiting (slice 03, A13).
- Internationalised email addresses (roadmap A2).
- Any change to `origin/feature/login-01-account-store` or PR #11 (roadmap D1, OD1).

## Decisions and assumptions
- **D1** (user decision, 2026-12-02; roadmap D1) A fresh series on `main` 3a5cc11. Branch `feature/auth-01-account-signup`, created from `origin/main`, with the PR into `main`. It coexists with the `login` series.

  **Migration clash (roadmap OD1).** This slice adds `V3__create_pending_registration.sql`, and `origin/feature/login-01-account-store` adds `V3__create_user_account.sql`. The Flyway version `V3` clashes, and so do `LengthLimitedPasswordEncoder` and the `PasswordEncoder` bean. Whichever series merges second must renumber its migration and reconcile the overlap. That is a user decision, and this slice does not resolve it.
- **D2** (user decisions, 2026-12-02 and 2026-12-03; roadmap D2, D9, D11, D12, D13, A4) Pending registration with no enumeration:
  - sign-up never creates `user_account`;
  - every valid request gets the same response: the same status, the same redirect target, the same (empty) flash and the same followed page. That page shows exactly `If this email is eligible, we've sent a verification link.` (D13);
  - every valid request costs one bcrypt hash and one insert;
  - the request never reads existing rows, so its work does not depend on the address;
  - there is never an "email already in use" or similar error; a repeat sign-up is accepted like a first one (D12);
  - each attempt is independent: an earlier attempt is never changed by a later one, and from slice 02 on each has its own token (D11).
- **D3** (roadmap D8) RED skeletons. T1.0 and T3.0 create compile-only skeletons of the new types, so that the RED tests fail on assertions: `AccountRules`, `LengthLimitedPasswordEncoder`, `SignUpService`. Contracts "RED skeletons" gives the exact bodies. T2.0 and T4.0 need no skeleton: their tests use only JDBC, MockMvc and (T4.0) the repository from Phase 2.
- **A1** (roadmap A2) Email rules:
  - the controller trims (`StringTrimmerEditor(true)`, so a blank email becomes null);
  - the service trims again;
  - `AccountRules.isAcceptableEmail` (printable ASCII `!`-`~`, at most 254 characters) runs **before** lower-casing, because `toLowerCase` folds U+212A into ASCII `k`;
  - the format is checked with `@Email` on the form only.

  Impact if wrong: see roadmap A2.
- **A2** (roadmap A3) Password: `@Size(min = 8, max = 72)` counts characters, and the controller's `passwordTooLong` check counts UTF-8 bytes. The password is never trimmed.

  Neither input has a `maxlength`. With `novalidate` the browser would still silently truncate a pasted longer value:
  - a truncated password would become a different password than the one the user believes they set;
  - a truncated email would become a different address.

  The server rejects over-long values with a message instead. Impact if wrong: messages only.
- **A3** (assumption; the text itself is user decision D13) Success page. The flow uses PRG to a static `GET /signup/check-email` page. That page is identical for every visitor and holds no email. The user's text fits every later outcome:
  - the confirmation link;
  - the D14 verified-account email;
  - a throttled request (roadmap D9).

  Slice 06 reuses the page for resend and may add a resend link below the message. In this slice nothing is sent yet, which is acceptable because `/signup` is reachable by URL only (roadmap A9). Impact if wrong: a text change in one template.
- **A4** (assumption) `SignUpService.signUp` is **not** `@Transactional`: it does a single `save` in the repository's own transaction. Slice 03 makes it transactional, when it also stores the `email_request` row.

  There is no unique key, so no constraint-violation mapping is needed. Two concurrent attempts for the same address simply store two rows (Edge cases). Impact if wrong: none in this slice.
- **A5** (assumption) The Hibernate SQL error logger (`org.hibernate.orm.jdbc.error`) is **not** changed in this slice. That logger writes a failed statement's database message, which for a unique-key violation contains the email. But `pending_registration` has no unique key, and the service rejects null and over-long values before saving, so no SQL failure on this path carries an email. Slice 02 turns the logger off together with `user_account`'s unique key and proves the need there (roadmap Gotchas). AC11's log assertions still guard this slice. Impact if wrong: AC11 fails, and the fix moves the logger change into this slice with a `PLAN_DEFECT`.
- **A6** (assumption) Logging:
  - `SignUpService` logs only `Pending registration {} stored`, with the generated id;
  - it never logs the email, the password or the hash;
  - `PendingRegistration.toString()` and `SignUpForm.toString()` exclude all three. `PendingRegistrationRepositoryTest` and `SignUpSecurityTest` prove it.

  Impact if wrong: a privacy finding; AC11 catches it.
- **A7** (assumption, SpotBugs contingency) The new classes hold only `final` fields of these kinds:
  - interfaces;
  - `Clock`;
  - `Duration`;
  - a class with only `final` fields (`SignUpService` in `AccountController`).

  So `EI_EXPOSE_REP2` is not expected. If `static` still reports `EI_EXPOSE_REP2` on an injected collaborator field of `AccountController` or `SignUpService`:
  - add one exact class + field `<Match>` per reported field to `spotbugs-exclude.xml`, with the comment `Spring-injected singleton collaborator; sharing the reference is the point of DI` (quality roadmap D4);
  - record it in the Execution log.

  Any other finding is fixed in code. `SignUpService`'s constructor does not throw, so `CT_CONSTRUCTOR_THROW` does not apply. Impact if wrong: none.
- **A8** (assumption) The account rules live in a separate `AccountRules` utility class, not as statics on an entity. This lets T1.0 test them before any entity or table exists, and slices 02 and 08 reuse them. Impact if wrong: none (internal API).
- **A9** (assumption) The `PasswordEncoder` bean lives in `SecurityConfig` next to the existing beans. The filter chain and the `InMemoryUserDetailsManager` stay unchanged until slice 08. Spring Security's `InitializeUserDetailsBeanManagerConfigurer` will pair the new encoder with the empty in-memory manager, which is harmless because that manager has no users. Impact if wrong: `EcommerceApplicationTests` or `PasswordEncoderBeanTest` fails, and the fix stays inside `SecurityConfig`.
- **A10** (assumption) This slice adds no new Maven dependency. It needs Spring Security crypto, Bean Validation, JPA, Flyway and JUnit params, which are all already on the classpath (`pom.xml:56-125`; `junit-jupiter-params` comes through the test starters). `org.jspecify.annotations.Nullable` comes transitively through `spring-core`. Impact if wrong: a PLAN_DEFECT.
- **A11** (assumption, R1 of review round 1) JDK selection. The user-level `JAVA_HOME` on this workstation is `jdk-26.0.1`, and SpotBugs 4.8.6.6 then fails with `Unsupported class file major version 70`. Every PowerShell call that runs `mvnw.cmd` is a separate process, so each one must start with `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12";`. All commands in this PRP carry that prefix. CI is unaffected (setup-java 21). Impact if wrong: a static or verify step fails for a tooling reason, not a code reason.
- **A12** (assumption; roadmap A13) Pending attempts expire. `expires_at = created_at + app.auth.pending-registration-ttl`, with `P7D` set in `application.properties`.
  - Boot's conversion service binds the ISO-8601 value to `Duration` for `@Value`.
  - There is no default in `@Value`, so a missing property fails at start-up rather than silently.
  - The property lands in T2.1, before the `SignUpService` skeleton of T3.0 needs it, so RED never fails on context start.
  - Slice 02 ignores expired attempts, and slice 07 deletes them.

  Impact if wrong: only how long a hash of an unconfirmed password is kept.
- **A13** (assumption; roadmap A9, D10) This slice has **no flood limit**. Each POST costs one bcrypt hash and one row, and sends nothing. `/signup` is not linked anywhere. The per-address limit arrives in slice 03, before anything is dispatched in slice 04. Impact if wrong: a scripted loop against the unlinked URL can add rows until slices 03 and 07 merge. No email is sent, and no other user is affected.
- **A14** (assumption implementing user decision roadmap D11, which closed OD6 with option B on 2026-12-03) One independent row per attempt.
  - The request thread stores an attempt for every valid request and never looks at existing rows.
  - From slice 02 on, this includes addresses that already have an account. The consumer then sends the D14 email (no token), and the purge removes the stray attempt.
  - Slice 02 links tokens to attempts with `confirmation_token.pending_registration_id`, a foreign key to `pending_registration(id)` with `ON DELETE CASCADE`, in its own migration. V3 needs nothing for this: its `id` primary key is the reference target, and V3 is never edited.

  Impact if wrong: a slice 02 migration, not a change here.
- **A15** (assumption; checked the messages file and the template tests) The check-email message is static template text, not a `messages.properties` key.
  - `src/main/resources/messages.properties:1-6` holds only `typeMismatch*` binding messages.
  - No template uses `#{...}`, and every page's text is literal.
  - Thymeleaf writes static text unchanged, so the rendered page contains the ASCII `'` in `we've` as typed.
  - The guard tests need no change: `TemplateHeadFragmentTest` needs the `head(` fragment, which both templates use. `TemplateFieldIdsTest` and `RenderedFieldIdsTest` only concern inputs with `th:field` and labels, and the check-email page has neither. `RenderedPageGuardsTest` passes unchanged (AC12).

  Impact if wrong: if the user wants the text in `messages.properties`, it becomes a `th:text="#{account.checkEmail.message}"` with one key. That is a contract change only.

## Context
### Stack
- Spring Boot 4.1.2 (`pom.xml:5-10`), Java 21 (`pom.xml:30`). Managed versions from the Boot BOM, checked 2026-12-02:
  - Spring Framework 7.0.10;
  - Spring Security 7.1.2;
  - Hibernate 7.4.13.Final;
  - Flyway 12.4.0;
  - H2 2.4.240;
  - Thymeleaf 3.1.5.
- H2 in MySQL mode with `DATABASE_TO_LOWER=TRUE` (`src/main/resources/application.properties:3`). In tests each context gets a random database (`src/test/resources/config/application.properties:1`). Contexts are cached and shared between test classes with the same configuration, so tests use unique emails (UUID).
- `ddl-auto=validate` and `open-in-view=false` (`application.properties:6-7`). `Instant` is stored as `DATETIME(6)` in UTC (`:8-9`). The file ends at line 18 (`app.currency=USD`).
- Security: `SecurityConfig` permits all requests, disables form login and HTTP Basic, keeps CSRF on, and has an empty `InMemoryUserDetailsManager` (`src/main/java/com/example/ecommerce/config/SecurityConfig.java:14-34`).
- Baseline on 3a5cc11: 238 tests, 0 Checkstyle violations, 0 SpotBugs findings (Commands).

### Patterns to follow
- Entity: `src/main/java/com/example/ecommerce/order/CustomerOrder.java:25-31` (annotations, id), `:80-81` (`Instant` column), `:86-87` (protected JPA constructor).
- Repository: `src/main/java/com/example/ecommerce/catalog/CategoryRepository.java:1-10`.
- Migration style: `src/main/resources/db/migration/V1__create_schema.sql:1-26` (upper-case keywords, 2-space indent, `CREATE INDEX ix_<table>_<column> ON <table>(<column>);` at `:25`).
- Logger style: `src/main/java/com/example/ecommerce/payment/FakePaymentGateway.java:22` (`private static final Logger log`).
- Controller:
  - `src/main/java/com/example/ecommerce/checkout/CheckoutController.java:40-45` (`@InitBinder` allow-list);
  - `:47-59` (GET puts a fresh form in the model);
  - `:61-70` (`@Valid @ModelAttribute` + `BindingResult`, re-render on errors);
  - `:90-94` (clear sensitive fields before re-render).
- Form bean: `src/main/java/com/example/ecommerce/checkout/CheckoutForm.java`:
  - `:11-24` (inline Bean Validation messages);
  - `:67-71` (`clearSensitiveFields`);
  - `:169-177` (`toString` without secrets).
- Template:
  - `src/main/resources/templates/checkout/form.html:1-9` (layout fragments);
  - `:37-51` (form, labels, `th:field` with a literal `id`, `<p class="error">` + `th:errors`);
  - `:82` (a sensitive input as a plain `name=` input, never `th:field`);
  - `src/main/resources/templates/orders/confirmation.html:52-56` (link button and footer).
- CSS: `src/main/resources/static/css/app.css:57` (`.muted`), `:69-71` (`.checkout-form` fieldset, label and input rules to mirror).
- Tests:
  - Mockito unit: `src/test/java/com/example/ecommerce/cart/CartServiceTest.java:27-48`. **Do not copy line 28** (`@MockitoSettings(strictness = Strictness.LENIENT)`): `SignUpServiceTest` uses the default strict stubs;
  - `@DataJpaTest`: `src/test/java/com/example/ecommerce/catalog/ProductRepositoryTest.java:19-21`;
  - context and output capture: `src/test/java/com/example/ecommerce/EcommerceApplicationTests.java:19-30` and `:62-69`;
  - Flyway history query: `EcommerceApplicationTests.java:42-48`;
  - MockMvc: `src/test/java/com/example/ecommerce/cart/CartControllerTest.java:27-58`;
  - rendered ids: `src/test/java/com/example/ecommerce/RenderedFieldIdsTest.java:101-113`;
  - titles: `src/test/java/com/example/ecommerce/RenderedPageGuardsTest.java:51` and `:191-198`;
  - HTML helpers: `src/test/java/com/example/ecommerce/support/HtmlTags.java:27-52`.

### Contracts

**Test constants** (used verbatim in several tests; define them as `private static final` in each test class that needs them, never in production code):
```java
// 64 + 1 + 63 + 1 + 63 + 1 + 57 + 4 = 254 characters; valid for @Email (local part <= 64, labels <= 63)
static final String EMAIL_254 = "a".repeat(64) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(57) + ".com";
// 255 characters, also valid for @Email, so only the length rule fails
static final String EMAIL_255 = "a".repeat(64) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(58) + ".com";
```
Where an email must be unique per test, replace the first `a` run with a prefix such as `"u" + uuid.substring(0, 8)`, keeping the total length. Assert the length once in `AccountRulesTest` with `assertThat(EMAIL_254).hasSize(254)`.

**V3** - CREATE `src/main/resources/db/migration/V3__create_pending_registration.sql` (exact text, LF, trailing newline):
```sql
CREATE TABLE pending_registration (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  email VARCHAR(254) NOT NULL,
  password_hash VARCHAR(255) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  expires_at DATETIME(6) NOT NULL
);
CREATE INDEX ix_pending_registration_email ON pending_registration(email);
```
The SQL is portable across H2 (MySQL mode) and MySQL 8. There is deliberately no unique key on `email` (A14). An index on `VARCHAR(254)` in utf8mb4 is 1016 bytes, under InnoDB's 3072-byte limit.

**`AccountRules`** - `src/main/java/com/example/ecommerce/account/AccountRules.java` (final):
```java
package com.example.ecommerce.account;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Email and password rules shared by the sign-up form, the sign-up service and (later) confirm and login.
 */
public final class AccountRules {

    public static final int MAX_EMAIL_LENGTH = 254;
    public static final int MIN_PASSWORD_LENGTH = 8;
    public static final int MAX_PASSWORD_BYTES = 72;

    private AccountRules() {
    }

    /** Trims and lower-cases with {@link Locale#ROOT}; {@code null} stays {@code null}. */
    public static String normalizeEmail(String raw) {
        return raw == null ? null : raw.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * True if the already trimmed email is non-empty, at most 254 characters and printable ASCII without spaces.
     * Call it before lower-casing: {@code toLowerCase} folds some non-ASCII characters (U+212A KELVIN SIGN) into
     * ASCII. The address format itself is checked by the form ({@code @Email}).
     */
    public static boolean isAcceptableEmail(String trimmedEmail) {
        return trimmedEmail != null && !trimmedEmail.isEmpty() && trimmedEmail.length() <= MAX_EMAIL_LENGTH
                && trimmedEmail.chars().allMatch(AccountRules::isPrintableAsciiWithoutSpace);
    }

    /** At least 8 characters and at most 72 UTF-8 bytes (bcrypt reads only 72 bytes). Never trimmed. */
    public static boolean isAcceptablePassword(CharSequence raw) {
        return raw != null && raw.length() >= MIN_PASSWORD_LENGTH && !passwordTooLong(raw);
    }

    /** More than 72 bytes in UTF-8; {@code false} for {@code null}. */
    public static boolean passwordTooLong(CharSequence raw) {
        return raw != null && raw.toString().getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES;
    }

    private static boolean isPrintableAsciiWithoutSpace(int ch) {
        return ch >= '!' && ch <= '~';
    }
}
```

**`LengthLimitedPasswordEncoder`** - `src/main/java/com/example/ecommerce/account/LengthLimitedPasswordEncoder.java`:
```java
package com.example.ecommerce.account;

import org.jspecify.annotations.Nullable;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Bcrypt through Spring Security's delegating encoder (hashes carry the {bcrypt} prefix) that never matches a
 * password over 72 UTF-8 bytes: bcrypt compares only the first 72 bytes, so a longer password sharing that prefix
 * would otherwise match.
 */
public class LengthLimitedPasswordEncoder implements PasswordEncoder {

    private final PasswordEncoder delegate = PasswordEncoderFactories.createDelegatingPasswordEncoder();

    @Override
    public @Nullable String encode(@Nullable CharSequence rawPassword) {
        return delegate.encode(rawPassword);
    }

    @Override
    public boolean matches(@Nullable CharSequence rawPassword, @Nullable String encodedPassword) {
        if (rawPassword == null || encodedPassword == null || AccountRules.passwordTooLong(rawPassword)) {
            return false;
        }
        return delegate.matches(rawPassword, encodedPassword);
    }

    @Override
    public boolean upgradeEncoding(@Nullable String encodedPassword) {
        return delegate.upgradeEncoding(encodedPassword);
    }
}
```

**`SecurityConfig`** - MODIFY `src/main/java/com/example/ecommerce/config/SecurityConfig.java`. Add only:
- the imports `com.example.ecommerce.account.LengthLimitedPasswordEncoder` (own group, before `org.springframework`, as in `GlobalModelAdvice.java:5-7`) and `org.springframework.security.crypto.password.PasswordEncoder`;
- this bean, after the `userDetailsService()` bean (after line 33):

```java

    /**
     * Account password hashing: bcrypt with the {bcrypt} prefix, never matching a password over 72 bytes.
     */
    @Bean
    PasswordEncoder passwordEncoder() {
        return new LengthLimitedPasswordEncoder();
    }
```
The class javadoc (`:10-13`), the filter chain (`:17-25`) and `userDetailsService()` (`:27-33`) stay unchanged (A9).

**`application.properties`** - MODIFY `src/main/resources/application.properties`: append after line 18 (exact text):
```properties
# auth-01 A12: a pending registration (one sign-up attempt) expires after this ISO-8601 duration.
app.auth.pending-registration-ttl=P7D
```

**`PendingRegistration`** - `src/main/java/com/example/ecommerce/account/PendingRegistration.java`:
```java
package com.example.ecommerce.account;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One sign-up attempt that has not been confirmed yet. It is not an account: {@code user_account} rows are created
 * only by confirmation (auth slice 02). Attempts are never updated; each has its own password hash.
 */
@Entity
@Table(name = "pending_registration")
public class PendingRegistration {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "email", length = 254, nullable = false)
    private String email;

    @Column(name = "password_hash", length = 255, nullable = false)
    private String passwordHash;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected PendingRegistration() {
        // for JPA
    }

    public PendingRegistration(String email, String passwordHash, Instant createdAt, Instant expiresAt) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public Long getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    /** Never contains the email or the password hash. */
    @Override
    public String toString() {
        return "PendingRegistration[id=" + id + "]";
    }
}
```

**`PendingRegistrationRepository`** - `src/main/java/com/example/ecommerce/account/PendingRegistrationRepository.java`:
```java
package com.example.ecommerce.account;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PendingRegistrationRepository extends JpaRepository<PendingRegistration, Long> {

    /** Every attempt for the normalised email, oldest first. */
    List<PendingRegistration> findByEmailOrderByIdAsc(String email);
}
```

**`SignUpService`** - `src/main/java/com/example/ecommerce/account/SignUpService.java`:
```java
package com.example.ecommerce.account;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class SignUpService {

    private static final Logger log = LoggerFactory.getLogger(SignUpService.class);

    private final PendingRegistrationRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final Duration pendingRegistrationTtl;

    public SignUpService(PendingRegistrationRepository repository, PasswordEncoder passwordEncoder, Clock clock,
            @Value("${app.auth.pending-registration-ttl}") Duration pendingRegistrationTtl) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.pendingRegistrationTtl = pendingRegistrationTtl;
    }

    /**
     * Stores a new pending registration (one sign-up attempt) with the normalised email and a bcrypt hash.
     * <p>
     * No account is created and no existing row is read or changed, so every valid request does the same work
     * whatever the address (no account enumeration). Earlier attempts for the same address keep their own hash.
     *
     * @throws IllegalArgumentException with a fixed message (never the input) if a rule in {@link AccountRules} fails
     */
    public void signUp(String email, String rawPassword) {
        // Validate before lower-casing: toLowerCase folds U+212A KELVIN SIGN into ASCII.
        String trimmed = email == null ? null : email.trim();
        if (!AccountRules.isAcceptableEmail(trimmed)) {
            throw new IllegalArgumentException("Email is invalid");
        }
        if (!AccountRules.isAcceptablePassword(rawPassword)) {
            throw new IllegalArgumentException("Password is invalid");
        }
        String normalized = AccountRules.normalizeEmail(trimmed);
        String hash = passwordEncoder.encode(rawPassword);
        Instant now = Instant.now(clock);
        PendingRegistration saved = repository.save(
                new PendingRegistration(normalized, hash, now, now.plus(pendingRegistrationTtl)));
        log.info("Pending registration {} stored", saved.getId());
    }
}
```

**`SignUpForm`** - `src/main/java/com/example/ecommerce/account/SignUpForm.java`:
```java
package com.example.ecommerce.account;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Mutable sign-up form bean. {@link #toString()} never includes the email or the password.
 */
public class SignUpForm {

    @NotBlank(message = "Email is required")
    @Size(max = AccountRules.MAX_EMAIL_LENGTH, message = "Email must be at most 254 characters")
    @Email(message = "Email is invalid")
    private String email;

    @NotNull(message = "Password is required")
    @Size(min = AccountRules.MIN_PASSWORD_LENGTH, max = AccountRules.MAX_PASSWORD_BYTES,
            message = "Password must be 8 to 72 characters")
    private String password;

    /** Removes the password so that it cannot be echoed back. */
    public void clearPassword() {
        this.password = null;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    @Override
    public String toString() {
        return "SignUpForm[email=" + (email == null ? "none" : "***") + ", password=***]";
    }
}
```

**`AccountController`** - `src/main/java/com/example/ecommerce/account/AccountController.java`:
```java
package com.example.ecommerce.account;

import jakarta.validation.Valid;

import org.springframework.beans.propertyeditors.StringTrimmerEditor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

@Controller
public class AccountController {

    static final String SIGN_UP_VIEW = "account/signup";
    static final String CHECK_EMAIL_VIEW = "account/check-email";

    private final SignUpService signUpService;

    public AccountController(SignUpService signUpService) {
        this.signUpService = signUpService;
    }

    /** Allow-list; the email is trimmed and a blank email becomes null. The password is never trimmed. */
    @InitBinder("signUpForm")
    void initBinder(WebDataBinder binder) {
        binder.setAllowedFields("email", "password");
        binder.registerCustomEditor(String.class, "email", new StringTrimmerEditor(true));
    }

    @GetMapping("/signup")
    public String signUpForm(Model model) {
        model.addAttribute("signUpForm", new SignUpForm());
        return SIGN_UP_VIEW;
    }

    @PostMapping("/signup")
    public String signUp(@Valid @ModelAttribute("signUpForm") SignUpForm form, BindingResult result) {
        checkAccountRules(form, result);
        if (result.hasErrors()) {
            form.clearPassword();
            return SIGN_UP_VIEW;
        }
        // Every valid request gets the same response; nothing about the address is looked up (no enumeration).
        signUpService.signUp(form.getEmail(), form.getPassword());
        return "redirect:/signup/check-email";
    }

    @GetMapping("/signup/check-email")
    public String checkEmail() {
        return CHECK_EMAIL_VIEW;
    }

    /** Rules Bean Validation cannot express: ASCII-only email (roadmap A2) and the 72-byte password limit. */
    private static void checkAccountRules(SignUpForm form, BindingResult result) {
        if (!result.hasFieldErrors("email") && !AccountRules.isAcceptableEmail(form.getEmail())) {
            result.rejectValue("email", "email.notAscii", "Email is invalid");
        }
        if (!result.hasFieldErrors("password") && AccountRules.passwordTooLong(form.getPassword())) {
            result.rejectValue("password", "password.tooLong", "Password is too long");
        }
    }
}
```
The error codes `email.notAscii` and `password.tooLong` have no entry in `messages.properties`, so the default messages above are shown. Do not add entries.

**`templates/account/signup.html`** - CREATE (exact text):
```html
<!DOCTYPE html>
<html lang="en" xmlns:th="http://www.thymeleaf.org">
<head th:replace="~{fragments/layout :: head('Create an account')}"></head>
<body>
<header th:replace="~{fragments/layout :: header}"></header>
<main class="container">
    <div th:replace="~{fragments/layout :: flash}"></div>

    <h1>Create an account</h1>

    <form class="account-form" th:action="@{/signup}" th:object="${signUpForm}" method="post" novalidate>
        <label for="email">Email</label>
        <input type="email" id="email" th:field="*{email}" autocomplete="email">
        <p class="error" th:if="${#fields.hasErrors('email')}" th:errors="*{email}"></p>

        <label for="password">Password</label>
        <input type="password" id="password" name="password" autocomplete="new-password" aria-describedby="password-hint">
        <p class="muted" id="password-hint">8 to 72 characters.</p>
        <p class="error" th:if="${#fields.hasErrors('password')}" th:errors="*{password}"></p>

        <button type="submit" class="button primary">Create account</button>
    </form>
</main>
<footer th:replace="~{fragments/layout :: footer}"></footer>
</body>
</html>
```

**`templates/account/check-email.html`** - CREATE (exact text):
```html
<!DOCTYPE html>
<html lang="en" xmlns:th="http://www.thymeleaf.org">
<head th:replace="~{fragments/layout :: head('Check your email')}"></head>
<body>
<header th:replace="~{fragments/layout :: header}"></header>
<main class="container">
    <div th:replace="~{fragments/layout :: flash}"></div>

    <h1>Check your email</h1>
    <p>If this email is eligible, we've sent a verification link.</p>

    <a class="button" th:href="@{/products}">Continue shopping</a>
</main>
<footer th:replace="~{fragments/layout :: footer}"></footer>
</body>
</html>
```

**`app.css`** - MODIFY `src/main/resources/static/css/app.css`: insert after line 73 (`.checkout-form .row input ...`), with one blank line before:
```css
.account-form { max-width: 28rem; background: #fff; border: 1px solid #e3e7ec; border-radius: 8px; padding: 1rem 1.25rem; }
.account-form label { display: block; font-weight: 600; margin-top: .5rem; }
.account-form input { width: 100%; }
.account-form button { margin-top: 1rem; }
```

**RED skeletons (D3).** `qa-tester` creates these in the RED task, and `fullstack-dev` replaces them later. Each skeleton keeps the Contracts class's package, javadoc, constants, annotations, fields and signatures. Only the bodies change:
- **`AccountRules`**:
  - `normalizeEmail` returns `null`;
  - `isAcceptableEmail`, `isAcceptablePassword` and `passwordTooLong` return `false`;
  - there is no `isPrintableAsciiWithoutSpace`.
- **`LengthLimitedPasswordEncoder`**:
  - no `delegate` field;
  - `encode` returns `null`, and `matches` and `upgradeEncoding` return `false`;
  - the `@Nullable` annotations stay as in Contracts.
- **`SignUpService`**:
  - the fields and the constructor (with `@Value`) are as in Contracts;
  - `signUp` has an empty body;
  - there is no logger;
  - it is annotated `@Service`, so that the context still starts. The property already exists from T2.1 (A12).

**Test classes** (package `com.example.ecommerce.account`, package-private classes and methods, Given/When/Then, AssertJ). Sonar style rules:
- chain the assertions on one subject;
- `private static final` patterns;
- no `Thread.sleep`;
- password constants are named like `RAW_VALID`, never `*PASSWORD*` (Gotchas "Sonar S2068").

1. **`AccountRulesTest`** (T1.0, plain JUnit, 5 tests). Covers AC2. Values exactly as in AC2.
   - `normalizeEmailShouldTrimAndLowerCase`;
   - `acceptableEmailShouldAllowPrintableAsciiUpTo254Characters` (also asserts `EMAIL_254` has size 254 and `EMAIL_255` size 255);
   - `acceptableEmailShouldRejectEmptyTooLongSpacesAndNonAscii`;
   - `acceptablePasswordShouldCountCharactersForTheMinimumAndBytesForTheMaximum`;
   - `passwordTooLongShouldCountUtf8Bytes`.
2. **`LengthLimitedPasswordEncoderTest`** (T1.0, plain JUnit, `new LengthLimitedPasswordEncoder()`, 5 tests). Covers AC3:
   - `encodeShouldProduceAPrefixedBcryptHash`;
   - `matchesShouldAcceptOnlyTheRightPassword`;
   - `matchesShouldRejectAPasswordOver72BytesSharingTheFirst72`;
   - `matchesShouldRejectNulls`;
   - `upgradeEncodingShouldBeFalseForAFreshHash`.
3. **`PasswordEncoderBeanTest`** (T1.0, `@SpringBootTest`, 1 test). `passwordEncoderBeanShouldBeTheLengthLimitedEncoder`: `context.getBeansOfType(PasswordEncoder.class)` has size 1, and its single value is an instance of `LengthLimitedPasswordEncoder`.
4. **`PendingRegistrationSchemaTest`** (T2.0, `@SpringBootTest`, `JdbcTemplate`, 4 tests). Covers AC1.
   - Every test first calls `assertV3Applied()`. It asserts that this query returns `1`: `select count(*) from flyway_schema_history where version = '3' and success = true and description = 'create pending registration'`.
   - Inserts use `insert into pending_registration (email, password_hash, created_at, expires_at) values (?, 'x', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)`, with `"schema-" + uuid + "@example.com"`.

   The tests:
   - `sameEmailShouldBeStorableTwice`: insert the same email twice; `select count(*) ... where email = ?` -> 2.
   - `expiresAtShouldBeRequired`: `insert into pending_registration (email, password_hash, created_at) values (?, 'x', CURRENT_TIMESTAMP)` -> `DataIntegrityViolationException`.
   - `emailShouldHoldAtMost254Characters`: a unique 254-character email (Contracts "Test constants") is stored; a 255-character one -> `DataIntegrityViolationException`.
   - `noUserAccountTableShouldExist`: `select count(*) from information_schema.tables where lower(table_name) = 'user_account'` -> 0. Slice 02 (V4 creates `user_account`) updates or removes this test in an explicit task (roadmap row 02).
5. **`SignUpServiceTest`** (T3.0, `@ExtendWith(MockitoExtension.class)`, default strict stubs). Setup:
   - `@Mock PendingRegistrationRepository repository`, `@Mock PasswordEncoder passwordEncoder`;
   - `Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC)`;
   - `new SignUpService(repository, passwordEncoder, clock, Duration.ofDays(7))` in `@BeforeEach`.

   12 executions:
   - `signUpShouldStoreANewAttemptWithTheNormalisedEmailHashAndTimes` (AC4). Stubs: `encode("Zq9#x123")` returns `"{bcrypt}stub"`, and `save(any())` answers `inv -> inv.getArgument(0)`. An `ArgumentCaptor<PendingRegistration>` checks the four AC4 values.
   - `signUpShouldHashOnceAndOnlyInsert` (AC4, D2). The same stubs, then:
     - `verify(passwordEncoder).encode("Zq9#x123")`;
     - `verify(repository).save(any())`;
     - `verifyNoMoreInteractions(repository, passwordEncoder)`.
   - `@ParameterizedTest @NullAndEmptySource @ValueSource(strings = {"   ", "jane doe@example.com", "josé@example.com"}) signUpShouldRejectAnUnacceptableEmail` (AC4): `IllegalArgumentException`, message `Email is invalid`, `hasNoCause()`, `verifyNoInteractions(repository, passwordEncoder)`.
   - `@ParameterizedTest @NullSource @MethodSource("invalidPasswords") signUpShouldRejectAnUnacceptablePassword` (AC4):
     - `invalidPasswords()` is `Stream.of("", "Zq9#x12", "a".repeat(73), "€".repeat(25))`, with the email `jane@example.com`;
     - message `Password is invalid`, `hasNoCause()`, no interactions.
6. **`SignUpIntegrationTest`** (T3.0, `@SpringBootTest @ExtendWith(OutputCaptureExtension.class)`, real `SignUpService`, `PendingRegistrationRepository` and `PasswordEncoder`, 4 tests). Covers AC3, AC5, AC11.

   Each test **first** asserts `findByEmailOrderByIdAsc(<lower-cased email>)` has the expected size right after its first `signUp`. Against the empty skeleton, it therefore fails on that size assertion and never on an `IndexOutOfBoundsException`.
   - `repeatSignUpShouldStoreASecondAttemptAndNeverChangeTheFirst` (AC5):
     - `signUp("rep-" + uuid + "@example.com", "Zq9#x123")`, then assert size 1 and read `firstHash`;
     - `signUp("REP-" + uuid + "@EXAMPLE.COM", "Other#9876")`, then assert size 2;
     - row 0: `passwordHash` equals `firstHash`; `matches("Zq9#x123", ...)` is true; `matches("Other#9876", ...)` is false;
     - row 1: `matches("Other#9876", ...)` is true; `matches("Zq9#x123", ...)` is false.
   - `storedAttemptShouldExpireSevenDaysAfterCreation` (AC5): size 1, then `Duration.between(createdAt, expiresAt)` equals `Duration.ofDays(7)`.
   - `storedHashShouldMatchOnlyTheExactPassword` (AC3):
     - sign up with `"a".repeat(72)` (size 1): `matches("a".repeat(72) + "b", hash)` is false;
     - sign up another email with `"  pass word  "` (size 1): `matches("pass word", hash)` is false and `matches("  pass word  ", hash)` is true.
   - `signUpShouldLogNeitherTheEmailNorThePassword(CapturedOutput output)` (AC11): sign up `"log-" + uuid + "@example.com"` with `"Lg9#" + uuid.substring(0, 8)` (size 1). `output.getAll()` contains neither the uuid nor the password.
7. **`AccountControllerTest`** (T4.0, `@SpringBootTest @AutoConfigureMockMvc`, `JdbcTemplate` and `PendingRegistrationRepository`, a uuid per test, every POST `.with(csrf())`). 13 executions:
   - `getSignUpShouldRenderTheEmptyForm` (AC6): every string of AC6, the `_csrf` input via `HtmlTags.inputTag(html, "_csrf")`, and the title via the `RenderedPageGuardsTest:51` pattern.
   - `validSignUpShouldStoreAPendingAttemptAndRedirect` (AC7):
     - `status().isFound()`, `redirectedUrl("/signup/check-email")`, `flash().attributeCount(0)`;
     - then `repository.findByEmailOrderByIdAsc(lowerCaseEmail)` has size 1, its hash starts with `{bcrypt}$2` and does not contain `Zq9#x123`;
     - `Duration.between(createdAt, expiresAt)` is 7 days.
   - `repeatSignUpShouldGiveTheIdenticalResponseAndKeepEachAttemptIndependent` (AC8):
     - first `POST /signup` with `jane.<uuid>@example.com` / `Zq9#x123` -> `status().isFound()`, `redirectedUrl("/signup/check-email")`, `flash().attributeCount(0)`. Keep `firstLocation = result.getResponse().getRedirectedUrl()`;
     - read `firstHash` from the single row;
     - then `POST /signup` with `JANE.<uuid>@EXAMPLE.COM` / `Other#9876` -> the same three matchers, and keep `secondLocation`;
     - `firstLocation` equals `secondLocation`;
     - `firstBody = mockMvc.perform(get(firstLocation)).andReturn().getResponse().getContentAsString()`, and `secondBody` the same for `secondLocation`. Neither request has a session;
     - `firstBody` equals `secondBody` and contains `<p>If this email is eligible, we've sent a verification link.</p>`;
     - `secondBody.toLowerCase(Locale.ROOT)` contains neither `already` nor `in use` (D12);
     - `findByEmailOrderByIdAsc` has size 2, and row 0's hash equals `firstHash`.
   - `@ParameterizedTest @MethodSource invalidEmailShouldReRenderWithItsMessage` (AC9, the 5 email rows):
     - the method source builds `josé-<uuid>` with a fresh uuid;
     - `status().isOk()`, `view().name("account/signup")`;
     - the HTML contains `<p class="error">` + message and does not contain `Zq9#x123`;
     - `select count(*) from pending_registration where email = ? or email = ?` (as submitted, and lower-cased) is 0.
   - `@ParameterizedTest @MethodSource invalidPasswordShouldReRenderWithItsMessageAndNeverEchoIt` (AC9, the 4 password rows; the absent row sends no `password` parameter):
     - the same checks;
     - the HTML contains `value="<email>"`;
     - for non-absent passwords, the HTML does not contain the password.
   - `checkEmailPageShouldShowOnlyTheGenericMessage` (AC10):
     - the title and `<h1>` of AC10;
     - the substring from `<main` to `</main>` contains `<p>If this email is eligible, we've sent a verification link.</p>` and exactly one `<p`, counted with the `RenderedFieldIdsTest.java:101-109` counting style;
     - the HTML does not contain `class="muted"`;
     - the HTML contains `href="/products"`.
8. **`PendingRegistrationRepositoryTest`** (T5.1, `@DataJpaTest @AutoConfigureTestDatabase(replace = Replace.NONE)`, 3 tests). Covers AC1, AC11:
   - `savedAttemptShouldRoundTrip`: save with the fixed instants `createdAt = Instant.parse("2026-12-02T10:00:00.123456Z")` and `expiresAt = Instant.parse("2026-12-09T10:00:00.123456Z")`, never `Instant.now()` (100 ns resolution, while `DATETIME(6)` stores microseconds). Then `saveAndFlush`, `clear()` on the `TestEntityManager` and `findById`: the email, the hash and both instants read back equal;
   - `findByEmailShouldReturnOnlyThatEmailOldestFirst`: two attempts for email A and one for email B; the result for A has 2 rows with ascending ids, and B's row is excluded;
   - `toStringShouldNotContainTheEmailOrHash`: `toString()` equals `PendingRegistration[id=<id>]` and contains neither value.
9. **`SignUpSecurityTest`** (T5.1, `@SpringBootTest @AutoConfigureMockMvc @ExtendWith(OutputCaptureExtension.class)`, a fresh `MockHttpSession` per test, 6 tests):
   - `signUpWithoutCsrfShouldBeForbiddenAndStoreNothing` (AC11): `status().isForbidden()`, 0 rows.
   - `signUpShouldKeepCredentialsOutOfTheSessionAndLogs(CapturedOutput output)` (AC11). POST with the session, then:
     - `session.getAttribute("SPRING_SECURITY_CONTEXT")` is null;
     - `sessionDump(session)` contains neither the password nor the uuid;
     - `output.getAll()` contains neither.

     `sessionDump` concatenates, for each attribute name:
     - the name;
     - `String.valueOf(value)`;
     - when `value instanceof Serializable`, the `ObjectOutputStream` bytes decoded as `ISO_8859_1`.

     A `NotSerializableException` appends `<not serializable>` instead.
   - `binderShouldAllowOnlyEmailAndPasswordAndTrimOnlyTheEmail` (AC11). This one can fail if the allow-list or the trimmer is removed:
     - `SignUpForm form = new SignUpForm()`, `WebDataBinder binder = new WebDataBinder(form, "signUpForm")`;
     - `new AccountController(Mockito.mock(SignUpService.class)).initBinder(binder)` (package-private, same package);
     - assert `binder.getAllowedFields()` contains exactly `email` and `password`;
     - `binder.bind(new MutablePropertyValues(Map.of("email", "  a@b.com ", "password", " Zq9#x123 ")))`, then `form.getEmail()` is `a@b.com` and `form.getPassword()` is ` Zq9#x123 `.
   - `signUpFormToStringShouldHideTheEmailAndPassword` (AC11, A6):
     - with email `toString-<uuid>@example.com` and password `Ts9#<uuid first 8>`, `toString()` equals `SignUpForm[email=***, password=***]` and contains neither value;
     - `new SignUpForm().toString()` equals `SignUpForm[email=none, password=***]`.
   - `signUpShouldNotBeLinkedFromTheShop` (AC12): the `GET /products` and `GET /cart` HTML does not contain `href="/signup`.
   - `signUpLabelsShouldEachPointToExactlyOneRenderedElement` (AC12): on `GET /signup`, for `email` and `password`, the HTML contains `for="<f>"` and exactly one ` id="<f>"` (the `RenderedFieldIdsTest.java:101-109` counting style).

Expected new tests: 53, so 291 in total. AC13's floor of 280 allows for small differences; record the real number.

| Task | Tests |
|---|---|
| T1.0 | 11 |
| T2.0 | 4 |
| T3.0 | 16 (12 + 4) |
| T4.0 | 13 |
| T5.1 | 9 (3 + 6) |

### Gotchas
- **Shared contexts.** The test contexts are cached, so rows from other test classes stay in the same H2 database. Never count the whole `pending_registration` table; always count by a unique email.
- **No unique key, on purpose.** Do not "fix" repeat attempts by adding a unique key or an upsert. One independent row per attempt is what the user decided (roadmap D11, D12) and what keeps a stranger from changing an earlier attempt's password (A14).
- **`@DataJpaTest` is transactional.** Use `TestEntityManager.flush()` and `clear()` before reading back, so the round trip really reads from the database.
- **`StringTrimmerEditor(true)`** turns `"   "` into `null`. `@NotBlank` then reports `Email is required` (AC9 row 2), and `@Email` ignores `null`.
- **`th:field` is never used on the password input.** It is a plain `name="password"` input, like `cvv` (`checkout/form.html:100`), so a re-render can never fill it. `th:errors="*{password}"` still works through `th:object`.
- **`TemplateFieldIdsTest` scans every template**, so the email input must keep its literal `id="email"`. `TemplateHeadFragmentTest` requires `th:replace="~{fragments/layout :: head(` in both new templates.
- **RED for T4.0.** Before T4.1 there is no `/signup` handler:
  - `GET` gives `404`;
  - `POST` gives `404` or `405` (the static-resource handler accepts only GET/HEAD).

  The tests fail on `Status expected:<200> but was:<404>` or `expected:<302> but was:<40x>`. That is an assertion failure (an AssertionError from `MockMvcResultMatchers`).
- **`@Value` without a default (A12).** The property line is added in T2.1. If the `SignUpService` skeleton (T3.0) were created without it, every `@SpringBootTest` would fail on context start with `Could not resolve placeholder 'app.auth.pending-registration-ttl'`, which is not a valid RED.
- **Mockito strict stubs.** After a failing test (RED), MockitoExtension skips the unnecessary-stubbing check, so RED stays an assertion failure. After GREEN every stub must be used.
- **Sonar S2068 (hard-coded credentials).** It raises a hotspot when a variable or constant whose name contains `password`, `passwd`, `pwd` or `passphrase` is assigned a string literal.
  - Contracts therefore inline `"Password is invalid"` in `SignUpService` and define no `*PASSWORD*` constant holding a string.
  - `MIN_PASSWORD_LENGTH` and `MAX_PASSWORD_BYTES` hold numbers.
  - A hotspot found anyway follows quality roadmap D8: fix it in code, or hand it to the user.
- **JDK path (A11).** On this workstation JDK 21 is `C:\Program Files\Java\jdk-21.0.12`.
  - The README's `jdk-21` folder does not exist; with that path the wrapper prints `The JAVA_HOME environment variable is not defined correctly`.
  - The user-level `JAVA_HOME` is `jdk-26.0.1`; with it, SpotBugs fails with `Unsupported class file major version 70`.

  Every PowerShell call runs in a new process, so every `mvnw.cmd` command must start with `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12";`. Both facts are recorded in `docs/team-feedback.md`.
- **Nullness annotations.** In `spring-security-crypto` 7.1.2 the package is `@NullMarked`:
  - `PasswordEncoder.encode` takes and returns `@Nullable` values;
  - `matches` and `upgradeEncoding` take `@Nullable` parameters.

  This was checked with `javap -v` on 2026-12-02. `LengthLimitedPasswordEncoder` mirrors these annotations with `org.jspecify.annotations.Nullable`, as in Contracts, so that the override does not narrow the contract (Sonar `java:S2638`). `jspecify` is transitive through `spring-core`; do not add it to the pom.
- **Non-ASCII literals** (`josé`, `€`, `\u212A`) are fine: the build uses UTF-8 (`project.build.sourceEncoding`, Boot parent). Prefer the `\u` escape for U+212A, so the character is visible in reviews.

## Commands
**Every PowerShell call that runs `mvnw.cmd` must set JDK 21 itself (A11).** Each call is a new process, and the user-level `JAVA_HOME` (`jdk-26.0.1`) breaks SpotBugs. Prefix `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12";` to the command, as written in every row below, and run each row exactly as written. The Git Bash form is `export JAVA_HOME="/c/Program Files/Java/jdk-21.0.12"; bash ./mvnw ...`. CI uses `bash ./mvnw` on setup-java 21.

| Purpose | Command | Baseline |
|---|---|---|
| build + all gates | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp clean verify` | passes on 3a5cc11 (measured 2026-12-02 with `clean`): `Tests run: 238, Failures: 0, Errors: 0, Skipped: 0`, `You have 0 Checkstyle violations.`, `BugInstance size is 0`, BUILD SUCCESS, about 53 s |
| static | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp compile checkstyle:check spotbugs:check` | passes on 3a5cc11 (measured with the prefix): `You have 0 Checkstyle violations.`, `BugInstance size is 0`, BUILD SUCCESS |
| focused Phase 1 | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=AccountRulesTest,LengthLimitedPasswordEncoderTest,PasswordEncoderBeanTest"` | not run (classes are new) |
| focused context test | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=EcommerceApplicationTests"` | `Tests run: 3, Failures: 0, Errors: 0` on 3a5cc11 (part of the 238) |
| focused Phase 2 | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=PendingRegistrationSchemaTest,EcommerceApplicationTests"` | `EcommerceApplicationTests` 3/3 on 3a5cc11 |
| focused Phase 3 | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=SignUpServiceTest,SignUpIntegrationTest"` | not run (new) |
| focused Phase 4 | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=AccountControllerTest,Template*,Rendered*"` | `Template*` and `Rendered*` pass on 3a5cc11 |
| focused Phase 5 | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=PendingRegistrationRepositoryTest,SignUpSecurityTest"` | not run (new) |
| migrations untouched | Git Bash: `git diff --exit-code origin/main -- src/main/resources/db/migration/V1__create_schema.sql src/main/resources/db/migration/V2__seed_catalog.sql` | exit 0 |
| security grep | see "Security grep" below the table (it uses regex alternation, which cannot be written inside a table cell) | the checklist has no unexplained hits on 3a5cc11; the account grep is new and must print nothing |
| coverage | after `clean verify`: `Select-String -Path target\site\jacoco\jacoco.csv -Pattern ',com\.example\.ecommerce\.account,'` (columns: GROUP, PACKAGE, CLASS, INSTRUCTION_MISSED, INSTRUCTION_COVERED, BRANCH_MISSED, BRANCH_COVERED, LINE_MISSED, LINE_COVERED, ...) | the package is new; each class should show at least 80% of lines covered |
| PR checks | `gh pr checks <PR> --watch` | n/a (PR does not exist yet) |
| Sonar status (read-only) | `curl.exe -s "https://sonarcloud.io/api/qualitygates/project_status?projectKey=aplintell_ecommerce-app&pullRequest=<PR>"`, `curl.exe -s "https://sonarcloud.io/api/issues/search?componentKeys=aplintell_ecommerce-app&pullRequest=<PR>&resolved=false"`, `curl.exe -s "https://sonarcloud.io/api/hotspots/search?projectKey=aplintell_ecommerce-app&pullRequest=<PR>&status=TO_REVIEW"` | n/a |

**Security grep** (PowerShell, from the repository root):
1. Run the six commands of the `security-privacy-standards` grep checklist exactly as written in `.claude/skills/security-privacy-standards/SKILL.md`. Every hit must be explained or fixed.
2. Run the account log check. It uses several `-Pattern` values instead of a `|` alternation:
   ```powershell
   Get-ChildItem src\main\java\com\example\ecommerce\account -Filter *.java | Select-String -CaseSensitive:$false -Pattern 'log\.\w+\(.*email', 'log\.\w+\(.*password', 'log\.\w+\(.*hash'
   ```
   Expected: no output. A self-test: the line `log.info("x {}", form.getEmail());` would match the first pattern.

## Run the app
Runtime evidence for AC6-AC10 (the default profile, H2, no external services):
1. `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd spring-boot:run`, then wait for `Started EcommerceApplication`.
2. Open http://localhost:8080/signup at desktop width and at about 375 px:
   - the form shows the Email and Password fields, the hint `8 to 72 characters.` and `Create account`;
   - there is no horizontal scrolling at phone width.
3. Submit `jane.demo@example.com` / `Zq9#x123` -> the browser lands on `/signup/check-email` and shows `Check your email` and only `If this email is eligible, we've sent a verification link.`
4. Go back and submit `JANE.DEMO@example.com` / `Another#123` -> the same `/signup/check-email` page with the same single message, and no "already in use" error.
5. Submit `not-an-email` / `short` -> the same form shows `Email is invalid` and `Password must be 8 to 72 characters`. The password field is empty, and the email field keeps `not-an-email`.
6. Open http://localhost:8080/products -> no link to sign-up appears.
7. Check the console output of steps 3-5: it shows `Pending registration <n> stored` twice and never `jane.demo`, `Zq9#x123` or `Another#123`.
8. Stop the app (Ctrl+C). The data is in memory only.

## Phases

### Phase 1: Account rules and password encoder
**Agent:** `qa-tester` (T1.0), `fullstack-dev` (T1.1, T1.2)
**Depends on:** none (branch `feature/auth-01-account-signup` created from `origin/main` 3a5cc11)
**Red:** T1.0. The 11 tests compile against the D3 skeletons and fail **on assertions**. Examples:
- `expected: "jane.doe@example.com" but was: null`;
- `Expecting value to be true but was false`;
- a `{bcrypt}` prefix expected on `null`;
- the bean count `expected size: 1 but was: 0`.

Expect at least 8 failures; tests that assert `false` may already pass. There are no compile errors and no context failures.

**Verify** (each command in its own PowerShell call, exactly as written, with the JDK 21 prefix, A11):
1. `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=AccountRulesTest,LengthLimitedPasswordEncoderTest,PasswordEncoderBeanTest"` -> `Tests run: 11, Failures: 0, Errors: 0`.
2. `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=EcommerceApplicationTests"` -> `Tests run: 3, Failures: 0, Errors: 0` (A9).
3. `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp compile checkstyle:check spotbugs:check` -> `You have 0 Checkstyle violations.`, `BugInstance size is 0`, BUILD SUCCESS.
4. Commit `feat(account): account rules and length-limited bcrypt encoder [auth 01/09]`, staging by path: the 2 main classes, `SecurityConfig.java` and the 3 tests.

- [x] **T1.0** TEST: CREATE these per Contracts "Test classes" 1-3:
  - `src/test/java/com/example/ecommerce/account/AccountRulesTest.java`;
  - `LengthLimitedPasswordEncoderTest.java`;
  - `PasswordEncoderBeanTest.java`.

  Also CREATE the D3 skeletons `src/main/java/com/example/ecommerce/account/AccountRules.java` and `LengthLimitedPasswordEncoder.java` per Contracts "RED skeletons". Run focused Phase 1 and record the RED summary. Patterns: `CartServiceTest.java:27-48` (plain style), `EcommerceApplicationTests.java:19-30`. Covers: AC2, AC3
- [x] **T1.1** MODIFY `src/main/java/com/example/ecommerce/account/AccountRules.java`: replace the skeleton with Contracts "AccountRules" exactly. `AccountRulesTest` turns green. Covers: AC2
- [x] **T1.2** MODIFY `src/main/java/com/example/ecommerce/account/LengthLimitedPasswordEncoder.java` to Contracts "LengthLimitedPasswordEncoder". MODIFY `src/main/java/com/example/ecommerce/config/SecurityConfig.java`: add the imports and the `passwordEncoder()` bean, exactly per Contracts "SecurityConfig". Pattern: `SecurityConfig.java:27-33`. Covers: AC3

### Phase 2: Pending registration table, entity and repository
**Agent:** `qa-tester` (T2.0), `fullstack-dev` (T2.1)
**Depends on:** Phase 1
**Red:** T2.0. The 4 `PendingRegistrationSchemaTest` tests fail in `assertV3Applied()` with `expected: 1 but was: 0`. The table does not exist yet, and the guard runs before any insert, including in `noUserAccountTableShouldExist`.

**Verify** (each command in its own call, exactly as written, A11):
1. `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=PendingRegistrationSchemaTest,EcommerceApplicationTests"` -> `Tests run: 7, Failures: 0, Errors: 0`. The `EcommerceApplicationTests` count `version in ('1','2')` is still 2, and `ddl-auto=validate` passes with the new entity.
2. Migrations-untouched check (Git Bash, Commands) -> exit 0.
3. `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp compile checkstyle:check spotbugs:check` -> `You have 0 Checkstyle violations.`, `BugInstance size is 0`.
4. Commit `feat(account): pending_registration table, entity and repository [auth 01/09]`: V3, the 2 classes, `application.properties` and the test.

- [x] **T2.0** TEST `src/test/java/com/example/ecommerce/account/PendingRegistrationSchemaTest.java`: CREATE per Contracts "Test classes" 4. Run focused Phase 2 and record the RED summary. Pattern: `EcommerceApplicationTests.java:42-48`. Covers: AC1
- [x] **T2.1** CREATE these exactly per Contracts "V3", "PendingRegistration" and "PendingRegistrationRepository":
  - `src/main/resources/db/migration/V3__create_pending_registration.sql`;
  - `src/main/java/com/example/ecommerce/account/PendingRegistration.java`;
  - `src/main/java/com/example/ecommerce/account/PendingRegistrationRepository.java`.

  MODIFY `src/main/resources/application.properties`: append the two lines of Contracts "application.properties" (A12). The entity and the migration land in the same commit, because `ddl-auto=validate` needs both. Patterns: `V1__create_schema.sql:1-26`, `CustomerOrder.java:25-31,80-81,86-87`, `CategoryRepository.java:1-10`. Covers: AC1, AC5

### Phase 3: Sign-up service
**Agent:** `qa-tester` (T3.0), `fullstack-dev` (T3.1)
**Depends on:** Phase 2
**Red:** T3.0. The 12 `SignUpServiceTest` executions and the 4 `SignUpIntegrationTest` tests (16 in total) fail on assertions against the skeleton's empty `signUp`:
- `Wanted but not invoked: repository.save(...)` and `passwordEncoder.encode(...)`, which are Mockito verification errors (assertion failures);
- `Expecting code to raise a throwable` for the 10 rejection cases;
- `Expected size: 1 but was: 0` in each integration test.

There are no compile errors and no context failures, because the property exists since T2.1.

**Verify** (each command in its own call, exactly as written, A11):
1. `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=SignUpServiceTest,SignUpIntegrationTest"` -> `Tests run: 16, Failures: 0, Errors: 0`.
2. `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp clean verify` -> BUILD SUCCESS, 0 Checkstyle violations, `BugInstance size is 0` (no regression so far).
3. Commit `feat(account): store pending sign-up attempts without enumeration [auth 01/09]`: `SignUpService.java` and the 2 tests.

- [x] **T3.0** TEST: CREATE per Contracts "Test classes" 5 and 6:
  - `src/test/java/com/example/ecommerce/account/SignUpServiceTest.java`;
  - `src/test/java/com/example/ecommerce/account/SignUpIntegrationTest.java`.

  Also CREATE the `SignUpService` skeleton (Contracts "RED skeletons"). Run focused Phase 3 and record the RED summary. Patterns: `CartServiceTest.java:27-48` (without line 28's `LENIENT` setting), `EcommerceApplicationTests.java:19-30,62-69`. Covers: AC3, AC4, AC5, AC11
- [x] **T3.1** MODIFY `src/main/java/com/example/ecommerce/account/SignUpService.java`: replace the skeleton with Contracts "SignUpService" exactly. Run focused Phase 3 -> 16/16. Pattern: `FakePaymentGateway.java:22`. Covers: AC4, AC5, AC11

### Phase 4: Sign-up page
**Agent:** `qa-tester` (T4.0), `fullstack-dev` (T4.1, T4.2)
**Depends on:** Phase 3
**Red:** T4.0. All 13 `AccountControllerTest` executions fail on status assertions, because no handler exists yet (Gotchas "RED for T4.0").

**Verify** (each command in its own call, exactly as written, A11):
1. `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=AccountControllerTest,Template*,Rendered*"` -> 0 failures, 0 errors; `AccountControllerTest` 13/13, and every `Template*` and `Rendered*` test passes.
2. `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp compile checkstyle:check spotbugs:check` -> `You have 0 Checkstyle violations.`, `BugInstance size is 0`.
3. Commit `feat(account): sign-up page with check-email page [auth 01/09]`: the form, the controller, the 2 templates, `app.css` and the test.

- [x] **T4.0** TEST `src/test/java/com/example/ecommerce/account/AccountControllerTest.java`: CREATE per Contracts "Test classes" 7. Run focused Phase 4 and record the RED summary. Patterns: `CartControllerTest.java:27-58`, `RenderedPageGuardsTest.java:51,186-198`. Covers: AC6, AC7, AC8, AC9, AC10
- [x] **T4.1** CREATE `src/main/java/com/example/ecommerce/account/SignUpForm.java` and `src/main/java/com/example/ecommerce/account/AccountController.java`, exactly per Contracts. Patterns: `CheckoutForm.java:11-24,67-71,169-177`, `CheckoutController.java:40-70,90-94`. Covers: AC7, AC8, AC9, AC11
- [x] **T4.2** CREATE `src/main/resources/templates/account/signup.html` and `src/main/resources/templates/account/check-email.html` (exact Contracts text). MODIFY `src/main/resources/static/css/app.css` (the 4 `.account-form` rules after line 73). Patterns: `checkout/form.html:1-9,37-51,82`, `orders/confirmation.html:52-56`. Covers: AC6, AC9, AC10, AC12

### Phase 5: Security, edge cases and evidence
**Agent:** `qa-tester`
**Depends on:** Phase 4
**Red:** none. The T5.1 tests are cross-phase edge and security tests over finished code and should pass at once. If one fails, the production code is wrong: fix it in this phase within the Contracts, or report a `PLAN_DEFECT`. Never weaken the test.

**Verify** (each command in its own call, exactly as written, A11):
1. `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp clean verify` -> at least 280 tests (291 planned), 0 failures and 0 errors, `You have 0 Checkstyle violations.`, `BugInstance size is 0`, `jacoco.xml` present, BUILD SUCCESS.
2. `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp compile checkstyle:check spotbugs:check` -> `You have 0 Checkstyle violations.`, `BugInstance size is 0`.
3. Security grep (Commands, both steps) -> no unexplained hit; the account log check prints nothing.
4. Coverage -> each account class is at or above 80% of lines.
5. Migrations-untouched check -> exit 0.
6. Commit `test(account): sign-up security and edge cases [auth 01/09]`: the 2 tests. Then commit the PRP Execution log.

- [x] **T5.1** TEST: CREATE per Contracts "Test classes" 8 and 9:
  - `src/test/java/com/example/ecommerce/account/PendingRegistrationRepositoryTest.java`;
  - `SignUpSecurityTest.java`.

  Run focused Phase 5 -> `Tests run: 9, Failures: 0, Errors: 0`. Patterns: `ProductRepositoryTest.java:19-21`, `EcommerceApplicationTests.java:19-30,62-69`, `RenderedFieldIdsTest.java:101-113`. Covers: AC1, AC11, AC12
- [x] **T5.2** RUN the evidence and record every output in the Execution log:
  1. The Phase 5 Verify.
  2. Run the app (section "Run the app", steps 1-8) and record what each page shows. This is the runtime evidence for AC6-AC10.
  3. Push the branch and open a draft PR into `main` titled `feat(account): sign-up with pending registrations [auth 01/09]`, whose body links this PRP, roadmap OD1 and the accepted risk roadmap A16. Then `gh pr checks <PR> --watch` -> the five rows pass.
  4. Run the three read-only Sonar calls (Commands). Expected: `"status":"OK"`, 0 open issues, 0 `TO_REVIEW` hotspots. Otherwise follow the quality-02 Sonar failure procedure: fix in code, and hand hotspots to the user.
  5. Set `status: done` only after steps 1-4 pass.

  Covers: AC13, AC14

## Test plan
| AC | Test type | Test file | What it proves | Evidence | Evidence steps and expected result |
|---|---|---|---|---|---|
| AC1 | integration (JDBC) + repository | `PendingRegistrationSchemaTest`, `PendingRegistrationRepositoryTest` | V3 applied; no unique key on email; NOT NULL and length enforced by the DB; no `user_account`; entity mapping validates | cli-output | Focused Phase 2 -> 7/7; focused Phase 5 -> `PendingRegistrationRepositoryTest` 3/3; migrations-untouched check -> exit 0. RED of T2.0 in the Execution log |
| AC2 | unit | `AccountRulesTest` | Email and password rules at their boundaries | tests-only | Focused Phase 1 -> `AccountRulesTest` 5/5; RED in the Execution log |
| AC3 | unit + context + integration | `LengthLimitedPasswordEncoderTest`, `PasswordEncoderBeanTest`, `SignUpIntegrationTest`, `EcommerceApplicationTests` | Prefixed bcrypt; 72-byte guard; single bean; existing security test unchanged | cli-output | Focused Phase 1 -> 11/11; focused context test -> 3/3; focused Phase 3 (`storedHashShouldMatchOnlyTheExactPassword`) passes; `git diff origin/main -- src/test/java/com/example/ecommerce/EcommerceApplicationTests.java` -> empty |
| AC4 | unit | `SignUpServiceTest` | Normalisation, clock, TTL, exactly one hash and one insert, no reads, fixed messages | cli-output | `SignUpServiceTest` 12/12 within focused Phase 3 (16/16); RED in the Execution log |
| AC5 | integration | `SignUpIntegrationTest` | A repeat attempt adds a row and never changes the first; each row has its own hash; the `P7D` property is wired | cli-output | Focused Phase 3 -> 16/16 |
| AC6 | MockMvc | `AccountControllerTest` | Form markup, CSRF field, accessibility attributes | cli-output + runtime | Focused Phase 4 passes; Run the app step 2 (desktop and 375 px) |
| AC7 | MockMvc | `AccountControllerTest` | PRG to `/signup/check-email`; one pending row with a bcrypt hash and a 7-day expiry | cli-output + runtime | Focused Phase 4; Run the app step 3 |
| AC8 | MockMvc | `AccountControllerTest` | Identical status, Location, flash and followed body for a repeat sign-up; no "already"/"in use" text; each attempt independent, the first unchanged | cli-output + runtime | Focused Phase 4; Run the app step 4 shows the same page |
| AC9 | MockMvc | `AccountControllerTest` | Each message; no row; password never echoed; email kept | cli-output + runtime | Focused Phase 4 (9 executions); Run the app step 5 |
| AC10 | MockMvc | `AccountControllerTest` | Only the D13 message, exact wording, with the title; no other paragraph in `<main>` | cli-output + runtime | Focused Phase 4; Run the app step 3 |
| AC11 | MockMvc + output capture + binder unit | `SignUpSecurityTest`, `SignUpIntegrationTest`, `PendingRegistrationRepositoryTest` | CSRF 403; no credentials in the session or logs; the allow-list and email-only trimming (fails if either is removed); both `toString` methods hide the values | cli-output + runtime | Focused Phase 3 and Phase 5 -> all pass; security grep (both steps) -> no unexplained hit, the account log check prints nothing; Run the app step 7 |
| AC12 | MockMvc + existing guards | `SignUpSecurityTest`, `TemplateHeadFragmentTest`, `TemplateFieldIdsTest`, `RenderedFieldIdsTest`, `RenderedPageGuardsTest` | Hidden entry point; labels point to one id each; new templates pass the static guards | cli-output + runtime | Focused Phase 4 and 5 pass; `git diff origin/main --stat -- src/test/java/com/example/ecommerce/Template*.java src/test/java/com/example/ecommerce/Rendered*.java` -> empty; Run the app step 6 |
| AC13 | full suite + static | all | No regression; every gate on the slice's own code | cli-output | Full build -> `Tests run: N` with N >= 280, `Failures: 0, Errors: 0`, `You have 0 Checkstyle violations.`, `BugInstance size is 0`, BUILD SUCCESS; coverage row check |
| AC14 | CI + SonarQube Cloud | PR | CI green; Quality Gate OK; no open hotspots | cli-output / http | `gh pr checks <PR>` -> 5 rows pass; Sonar calls -> `"status":"OK"`, issues total 0, hotspots total 0 |

## Edge cases and errors
- **Email with surrounding spaces or mixed case** -> trimmed by the binder and lower-cased by the service, so every attempt for one address carries the same normalised email (AC4, AC5).
- **Blank email** (`"   "`) -> `Email is required`, not `Email is invalid` (AC9).
- **Non-ASCII email** (`josé@...`, KELVIN SIGN) -> `Email is invalid`. It is rejected before lower-casing (A1).
- **A 72-character password of multi-byte characters** (`€` x 25 = 75 bytes) -> `Password is too long`, even though `@Size` passes (A2).
- **Password of 8 spaces** -> accepted, because there are no composition rules (roadmap A3). It is never trimmed, so it must match exactly.
- **Repeat sign-up for the same address, including a stranger's** -> a new, independent row with its own hash. The earlier attempt is never changed, no "already in use" error appears, and the response is identical (AC5, AC8, A14, roadmap D12).
- **Two sign-ups racing for the same address** -> two rows. There is no unique key, so nothing fails and nothing needs mapping (A4).
- **A database failure** (for example the database is down) -> the exception propagates to the generic error page, which shows no detail (`server.error.include-*=never`, `application.properties:13-14`). The service validated the values, so no constraint message carries the email (A5).
- **Extra request parameters** (`id`, `passwordHash`, `expiresAt`, ...) -> never bound. `SignUpForm` has no such properties, and the binder allow-list (`email`, `password`) would still block them if a field were added later. The binder test proves the allow-list (AC11).
- **Over-long email pasted into the field** -> sent whole (no `maxlength`) and rejected with `Email must be at most 254 characters`. It is never silently truncated into a different address (A2).
- **POST without CSRF** -> 403 (AC11).
- **A scripted loop of valid POSTs** -> one bcrypt hash and one row each, and no email. This is accepted until slice 03 (flood limit) and slice 07 (purge) merge, because the URL is unlinked (A13).
- **Back button after success** -> re-shows the empty form (`GET /signup`). Re-submitting gives the same check-email page and one more attempt row.

## Rollback
- **Before merge.** Close the PR and delete `feature/auth-01-account-signup`. `main` is untouched.
- **After merge, before any production deploy.** Revert the merge commit with `git revert -m 1 <merge-sha>` in a PR. H2 databases are in memory, so nothing persists.
- **After a production deploy (MySQL).** Reverting the code leaves table `pending_registration` and the `flyway_schema_history` row for V3.
  - Never edit or delete V3.
  - The table holds email addresses and password hashes of unconfirmed attempts. If the slice is reverted for good, add a migration (`V<n>__drop_pending_registration.sql`) in its own PRP, so that this data is not kept without a purpose.
  - While the reverted code runs, the table is unused; `ddl-auto=validate` ignores tables without an entity.
- The `login` series (PR #11) is unaffected by either rollback, but it still faces the OD1 migration clash.

## Revision log
- v1 2026-12-02: first draft. Researched on `main` 3a5cc11; baseline measured with `clean`. Reflects the user correction of 2026-12-02 that the `login` series coexists and is not superseded (D1, roadmap OD1).
- v2 2026-12-02: review round 1 (NEEDS_CHANGES) applied. Status stays `draft`; OD1 stays open with no recommendation.
  - R1: every `mvnw.cmd` command and Verify step now carries `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12";`, and the Commands section states that each PowerShell call must set it (new A11; the user-level JDK 26 breaks SpotBugs).
  - R3: the security grep left the table and uses several `-Pattern` values (self-tested).
  - R4: `@Nullable` (jspecify) mirrored in `LengthLimitedPasswordEncoder`, with a Gotcha.
  - R5: `SignUpForm.toString()` test added.
  - R8: the unfalsifiable `extraParametersShouldNotBeBound` is replaced by a binder test that fails if the allow-list or trimmer goes.
  - R9: `maxlength` dropped from the email input (A2).
  - R10: do not copy the `LENIENT` line.
  - R11: full `EcommerceApplicationTests` command.
  - R12: `AccountRegistrationIntegrationTest` moves to T3.0, and T3.1 proves A5 with a failing run before the property is added.
  - R13: AC8 creates the account by a first POST and captures its hash.
  - R14: one-line confidence reason in the frontmatter.
  - Planned new tests: 55 (total 293).
- v3 2026-12-02: review round 2 (NEEDS_CHANGES, last round) applied. Status stays `draft`; OD1 stays open with no recommendation.
  - N4: in T3.1 (and A5), an A5 proof that passes without the property line now stops the build with `PLAN_DEFECT`, replacing the "A5 void" branch.
  - N5: the AC4 Test plan row reads "`AccountServiceTest` 15/15 within focused Phase 3 (18/18)".
  - N1-N3, N6 and N7 concern later slices and are applied in the roadmap only. Slice 01's scope, tasks and tests are unchanged.
- v4 2026-12-02: user scope change after round 3 (decisions A "pending registration", B "always email", C "idempotency and flood protection"; roadmap v4). Status stays `draft`. File name, slug and branch are unchanged: the slice still ships "sign up for an account".
  - **Sign-up no longer creates `user_account`.** V3 is now `V3__create_pending_registration.sql`: one row per attempt, no unique key, and `expires_at` from the new property `app.auth.pending-registration-ttl=P7D` (A12). `user_account` moves to slice 02.
  - **Dropped as unnecessary under decision A:**
    - `UserAccount`, `UserAccountRepository`, `email_confirmed_at`, `RegistrationOutcome`;
    - the unique-key race mapping and its `IllegalStateException`;
    - the Hibernate SQL error logger change and its T3.1 proof. That logger change moves to slice 02 with the unique key (A5).
  - **`AccountService.register` becomes `SignUpService.signUp`.** It returns nothing, never reads existing rows, and always does one hash and one insert (D2, A4).
  - **Pre-account takeover.** Repeat attempts never replace each other (A14, AC5, AC8). This is the precondition for both options of roadmap OD6.
  - **ACs.** AC1, AC4, AC5, AC7, AC8 and AC10 were rewritten. AC10's text now fits every D9 outcome. AC11 adds `PendingRegistration.toString()`.
  - **New assumptions.** A13 records that this slice has no flood limit; the limit lands in slice 03, before the first dispatch in 04.
  - **Tests.** They were renamed and re-counted: 53 new, 291 in total (floor 280). There are still 12 tasks in 5 phases. Commit tags are now `[auth 01/09]`.
- v5 2026-12-03: applied the user's answers to the v4 questions and the new "prevent account enumeration" requirement (roadmap v5). Status stays `draft`. Scope, tasks (12), phases, test classes and the planned count (53 new, 291 total, floor 280) are unchanged. The file name, slug and branch are unchanged.
  - **Generic response (roadmap D13).** The check-email page now shows only `If this email is eligible, we've sent a verification link.`. The muted second paragraph is removed, because it was untrue for a verified address. This changes AC10, the template contract, `checkEmailPageShouldShowOnlyTheGenericMessage` and Run the app step 3.
  - **AC8 now proves full identity** of the two responses: status, `Location`, flash, and a byte-identical followed body. It also proves that no "already" or "in use" text appears (roadmap D12). The test is renamed `repeatSignUpShouldGiveTheIdenticalResponseAndKeepEachAttemptIndependent`.
  - **"Each attempt is independent"** wording is added to the Goal, D2, A14, the user stories, the Edge cases and the Gotchas. A14 now cites the user decision (roadmap D11, OD6 closed with option B), and records that slice 02 references `pending_registration(id)` with `ON DELETE CASCADE` without editing V3.
  - **New A15.** The message stays static template text: `messages.properties:1-6` holds only `typeMismatch*` keys, and no template uses `#{...}`. The guard tests were checked and need no change.
  - The T5.2 PR body links roadmap A16 (the accepted risk) instead of the closed OD6.
- v6 2026-12-03: recorded the user's answers to the v5 questions (roadmap v6). Status stays `draft`. Nothing in this slice's scope, ACs, contracts, tasks or tests changes. This slice neither shows nor sends any email, and it refers to the verified-account email only as "the D14 email" (A3, A14).
  - Roadmap OD7 is closed (login link only, no reset slice). D14's wording is now `Someone tried to sign up with your email; click here to log in.`.
  - The shared cap's day-long block is an accepted risk (roadmap A18).
  - A resend binds to the newest live attempt (roadmap A17, decided).
- v7 2026-12-03: applied review round 1 of the new loop (NEEDS_CHANGES, F1-F7; roadmap v7). Status stays `draft`. Tasks (12), test classes and the planned count (53 new, 291 total) are unchanged.
  - **F6.** `PendingRegistrationRepositoryTest.savedAttemptShouldRoundTrip` now saves the fixed microsecond-precision instants `2026-12-02T10:00:00.123456Z` and `2026-12-09T10:00:00.123456Z` instead of `Instant.now()`. `Instant.now()` has 100 ns resolution, while `DATETIME(6)` stores microseconds.
  - **F5.** `noUserAccountTableShouldExist` now notes that slice 02 updates or removes it in an explicit task.
  - **F2 follow-through.** The Goal's "same work for every valid request" is now limited to this slice, which has no flood limit. Later slices' timing residual is recorded in roadmap A4.
  - F1, F3, F4 and F7 concern later slices and are applied in the roadmap only.

## Execution log
(Written during the build only.)
- 2026-12-03 build started on branch `feature/auth-01-account-signup` (base 3a5cc11); status approved -> in-progress.
- 2026-12-03 baseline on 3a5cc11: Tests run: 238, 0 Checkstyle violations, BugInstance size is 0, BUILD SUCCESS.
- 2026-12-03 Phase 1 RED: 11 tests, 9 failures on assertions. GREEN: 11/11, full verify 249 tests, 0 Checkstyle, 0 SpotBugs. Commit 4e62775.
- 2026-12-03 Phase 2 RED: PendingRegistrationSchemaTest 4/4 fail with 'expected: 1 but was: 0'. GREEN: 7/7 with EcommerceApplicationTests, full verify 253 tests, V1/V2 diff exit 0, 0 Checkstyle, 0 SpotBugs.
- 2026-12-03 Phase 2 commit d83bdf0.
- 2026-12-03 Phase 3 RED: SignUpServiceTest 12/12 and SignUpIntegrationTest 4/4 fail on assertions ('Wanted but not invoked', 'Expecting code to raise a throwable', 'Expected size: 1 but was: 0'). GREEN: 16/16, full verify 269 tests, 0 Checkstyle, 0 SpotBugs. Note: the tests use é and € escapes for the non-ASCII literals, because the PRP text the agents read had been double-encoded by an orchestrator edit (repaired 2026-12-03).
- 2026-12-03 Phase 3 commit cf29068.
- 2026-12-03 Phase 4 RED: AccountControllerTest 13/13 fail with 'Status expected:<200|302> but was:<404>'. GREEN: first run 12/13 - the qa-tester test used a 243-char local part for EMAIL_255 instead of the Contracts value (64-char local part), so @Email also fired and the two messages came in unstable order. Test fixed (not a plan defect, production code unchanged): 13/13 on three separate runs, focused 27/27, full verify 0 Checkstyle, 0 SpotBugs.
- 2026-12-03 Phase 4 commit 098e430.
- 2026-12-03 Phase 5 (T5.1): PendingRegistrationRepositoryTest 3 + SignUpSecurityTest 6 = 9/9 pass on two separate runs. Full verify: Tests run: 291, Failures: 0, Errors: 0; 0 Checkstyle violations; BugInstance size is 0; jacoco.xml present; line coverage 100% on all 6 account classes; account log check prints nothing; V1/V2 diff exit 0; security grep checklist: 3 hits, all pre-existing and explained (CheckoutForm javadoc, escaped LIKE term in ProductSpecifications, DB_PASSWORD env var in application-prod.properties).
- 2026-12-03 Phase 5 commit e2dfea6.
- 2026-12-03 QA (job B, qa-tester): AC1-AC13 MET, AC14 MANUAL (PR not opened; push awaits user approval). Running app (H2): POST /signup 302 -> /signup/check-email for a new and a repeat (differently cased) email, pages byte-identical; invalid input shows both messages, keeps the email, empty password; POST without CSRF 403; no /signup link on /products or /cart; console shows 'Pending registration <n> stored' and no email or password. 375 px layout checked in CSS only (no browser tool) - confirm by eye.
- 2026-12-03 Code review (prp-reviewer, Mode 2) on origin/main...e2dfea6: VERDICT PASS, no blocker or major; clean verify re-run 291 tests, 0 Checkstyle, 0 SpotBugs. Minor/nit findings left open: R1 AccountController.java:48-50 rejectedValue of a bad password stays in the BindingResult model (never rendered); R2 duplicate countOccurrences/count helper in AccountControllerTest and SignUpSecurityTest (Sonar duplication gate); R3-R4, R6 nits; R5 is OD1.
- 2026-12-03 Review fixes: R1 - AccountController now replaces the model's BindingResult with a copy whose password FieldErrors have rejectedValue null (new test invalidPasswordShouldLeaveNoRawPasswordInTheModel, 3 cases, RED 3/3 before the fix: 'rejected value [Zq9#x12]' in the model); R2 - duplicate count helpers replaced by Spring StringUtils.countOccurrencesOf in AccountControllerTest and SignUpSecurityTest. Full verify: 294 tests, 0 failures, 0 Checkstyle, BugInstance size is 0; account log check prints nothing.
- 2026-12-03 Review-fix commit 259f925 pushed; draft PR #13 opened (https://github.com/aplintell/ecommerce-app/pull/13) into main.
- 2026-12-03 AC14 CI (gh pr checks 13): Build and test (JDK 21) pass, Checkstyle pass, SpotBugs pass, Tests and coverage pass, SonarQube Cloud analysis pass, SonarCloud Code Analysis pass.
- 2026-12-03 AC14 Sonar (read-only API, PR 13): quality gate status OK (new_coverage 99.3 vs 80, new_duplicated_lines_density 0.0 vs 3, new_security_hotspots_reviewed 100, all three ratings 1); open issues total=0; hotspots TO_REVIEW total=0.
- 2026-12-03 All ACs MET except the 375 px phone layout, verified in CSS only (no browser tool): MANUAL, to be confirmed by eye. Review PASS. status: in-progress -> done.
- 2026-12-03 Repaired this file's encoding: orchestrator PowerShell edits had read it as ANSI and re-saved it as UTF-8 with a BOM, double-encoding the non-ASCII characters. Rebuilt from eb05b6c plus the status, the task ticks and this log. No code was affected.
