---
name: login-01-signup
title: "Login series 01: account sign-up (database users, bcrypt)"
type: feature
status: done
target: backend
base_branch: feature/login
base_commit: 9f5fa530cb515633f36027d3582c8c96caec8a13
branch: feature/login-01-signup
created: 2026-11-30
confidence: 8
series: login
slice: 01/04
depends_on:
---

# PRP: Login series 01: account sign-up (database users, bcrypt)

## Goal
First slice of the `login` series (`PRPs/login-roadmap.md`). Add the account data model and a self-service sign-up page to the server-rendered ecommerce-app: a new Flyway migration `V3` creates the `user_account` table, a JPA entity and repository map it, a bcrypt `PasswordEncoder` bean hashes passwords, and `GET/POST /signup` lets a visitor create an account with email and password. After a successful sign-up the visitor is redirected to `/products` with the flash `Your account has been created.`; nobody can log in yet (slice 02). The sign-up page is a hidden entry point in this slice: no link points to it, it is reachable by URL and tested directly. Security configuration (filter chain, empty `InMemoryUserDetailsManager`) is unchanged apart from the new `PasswordEncoder` bean, and every existing guest flow and test keeps working unchanged. The series uses integration delivery: this slice's branch starts from and merges into `feature/login` (created from `main` at `base_commit` by `/prp-execution` on this slice); `main` receives the whole feature only through the series release PR.

## User stories
- As a shopper, I want to create an account with my email and a password, so that I can sign in on later visits (sign-in arrives in slice 02).
- As a guest, I want browsing, the cart and checkout to keep working without an account, so that accounts never get in my way.

## Acceptance criteria
- **AC1** Given no account exists for the email, when an anonymous visitor submits `POST /signup` (valid CSRF) with email `  Jane.Doe@Example.com ` (any unique mixed-case address with surrounding spaces in tests) and password `s3cret-pass`, then exactly one `user_account` row is created with `email` = the trimmed, lowercased address (`jane.doe@example.com`), a `password_hash` that starts with `{bcrypt}`, is not the raw password and matches it through the `PasswordEncoder` bean, and a non-null `created_at`; the response is `302` to `/products`; the next `GET /products` in that session shows the flash `Your account has been created.`; the session is still unauthenticated; and cart contents from before the sign-up are still in the cart.
- **AC2** Given the sign-up form, when it is submitted with one invalid field at a time, then the response is `200` with view `account/signup`, the body contains the listed message, no `user_account` row is created for that email, and (except for the blank-password case) the body does not contain the submitted password. Cases (password `Zq9#Valid-Pass` unless stated): blank email -> `Email is required`; `not-an-email` -> `Email is invalid`; a valid-format 255-character email (64 x `a` + `@` + 63 x `b` + `.` + 63 x `c` + `.` + 58 x `d` + `.com`) -> `Email must be at most 254 characters` (`Email is invalid` may also appear); blank password -> `Password is required` (the length message may also appear); password `Zq9#x` -> `Password must be between 8 and 72 characters`; a 73-character ASCII password -> `Password must be between 8 and 72 characters`; a password of 30 x `é€` (60 characters, 150 UTF-8 bytes) -> `Password is too long`.
- **AC3** Given an account exists for `jane.doe@example.com`, when sign-up is submitted with ` JANE.doe@example.com` and any valid password, then the response is `200` with view `account/signup`, the binding result has a global error with code `signup.failed` and no field error on `email`, the body shows `Could not create an account with these details.` and contains neither `already exists` nor `already registered`, the password input is empty, the row count for that email stays 1 and the stored hash is unchanged. A concurrent duplicate that passes the existence check but violates the unique constraint gives the same outcome (`AccountService` maps it to its duplicate exception).
- **AC4** Given CSRF protection, when `POST /signup` with otherwise valid fields is sent without a CSRF token or with an invalid one, then the response is `403` and no `user_account` row is created.
- **AC5** Given an anonymous visitor, when `GET /signup` is requested, then the response is `200` with view `account/signup`, title `Sign up | Shop`, heading `Create an account`, a `POST` form to `/signup` containing inputs `email` and `password` and a hidden `_csrf` input, and the password input has no `value` attribute.
- **AC6** Given this slice hides the entry point, when an anonymous visitor requests `GET /products`, `GET /cart` or `GET /signup`, then no page contains a link to `/signup` or `/login` (`href="/signup"`, `href="/login"`), and the header still shows the unchanged `Cart (N)` link; `src/main/resources/templates/fragments/layout.html` is not modified.
- **AC7** Given login stays out of this slice and guests are unaffected, then all 220 pre-existing tests pass with no pre-existing test file modified (including `EcommerceApplicationTests`, so the empty `InMemoryUserDetailsManager` is still the only `UserDetailsService` and no `Using generated security password` is logged), and the existing routes (`/`, `/products`, `/products/{id}`, `/cart`, cart POSTs, `/checkout`, `/orders/{n}/confirmation`) behave as before.
- **AC8** Given a session that added an item to the cart and then signed up successfully, and a session that submitted an invalid sign-up (`not-an-email` with password `Zq9#Valid-Pass`), when every session attribute is Java-serialized, then serialization succeeds, the session has at least one attribute, and neither the serialized bytes nor `toString()` of any attribute contain the raw password or (for the successful case) the stored password hash.
- **AC9** Given the application context, then the `PasswordEncoder` bean is a `LengthLimitedPasswordEncoder` whose `encode` output starts with `{bcrypt}`, whose `matches` returns `false` for `null` and for a password over 72 UTF-8 bytes (no exception); Flyway has applied version `3`; the `user_account` table is queryable; and the context starts with Hibernate `ddl-auto=validate`.
- **AC10** (added 2026-11-30, user decision D10) Given the repository, then `.github/workflows/ci.yml` runs `bash ./mvnw -B -ntp verify` on JDK 21 for every push and pull request to `main` and `feature/**`, and the check is green on this slice's PR.

## Out of scope
- Slice 02 (`PRPs/login-02-login.md`, planned): `AccountUserDetailsService`, form login and the `/login` page, removing the `InMemoryUserDetailsManager`, `AccountSession.currentEmail`, header `Log in` / `Sign up` links and `Signed in as` (`GlobalModelAdvice`, `GlobalExceptionHandler`), the `Log in` link on the sign-up page, `EcommerceApplicationTests` update.
- Slice 03 (`PRPs/login-03-logout.md`, planned): cart-preserving logout, `Log out` button and its CSS.
- Slice 04 (`PRPs/login-04-polish.md`, planned): auto-login after sign-up (session id and CSRF token rotation, explicit context save), redirecting signed-in users away from `/login` and `/signup`, README and `SecurityConfig` javadoc.
- Whole series (see roadmap): linking orders to accounts, order history, remember-me, lockout/throttling, password reset, email verification, password change, account deletion, Spring Session JDBC, `thymeleaf-extras-springsecurity`, roles beyond `ROLE_USER`, confirm-password field, strength meter, CAPTCHA, persisted cart, editing `PRPs/ecommerce-web-app.md`.

## Decisions and assumptions
- **D1** (user decision, roadmap D1) Users and password hashes are stored in the database: Flyway `V3`, JPA entity `UserAccount`. Sessions stay container HTTP sessions; no Spring Session JDBC.
- **D2** (user decision, roadmap D2) Self-service sign-up with email + password, hashed with bcrypt through the delegating `PasswordEncoder`.
- **D3** (user decision, roadmap D3) Login is optional; no URL requires authentication; guest flows and existing tests unchanged.
- **D4** (user decision, roadmap D7 + slice proposal) In this slice a successful sign-up only creates the account and redirects to `/products` with the flash `Your account has been created.` (no login). There is no `Sign up` link anywhere; `/signup` is reachable by URL and tested directly. `SecurityConfig` keeps its filter chain and the empty `InMemoryUserDetailsManager`; only the `PasswordEncoder` bean is added.
- **D5** (user decision, roadmap D5) No `thymeleaf-extras-springsecurity`; no change to the header fragment in this slice.
- **D6** (user decision, roadmap D8) Integration delivery: `base_branch: feature/login`. `/prp-execution` creates `feature/login` at exactly `base_commit` (`9f5fa530cb515633f36027d3582c8c96caec8a13`) and pushes it before branching this slice; if `main` has moved past that commit, `main` is merged into `feature/login` afterwards (never rebase, never force-push). Diff checks in this PRP therefore compare against the slice start commit `$(git merge-base HEAD feature/login)`, not a pinned SHA. "Ships alone" means: after this slice merges, `feature/login` builds and all tests pass. The hidden entry point (AC6) is kept anyway, as planned in the roadmap.
- **D10** (user decision, 2026-11-30, after execution) Every slice must have CI. This slice adds the GitHub Actions pipeline (T5.1) so its PR, and every later slice PR, shows a real check. The user accepted that this makes slice 01 13 tasks (one over the 12-task limit).
- **A1** (assumption, roadmap A1) Password: 8 to 72 characters and at most 72 UTF-8 bytes; no composition rules; never trimmed. - impact if wrong: change `UserAccount.MAX_PASSWORD_BYTES`, `SignUpForm` annotations and messages; no schema change.
- **A2** (assumption, roadmap A2) Email: `trim()` + `toLowerCase(Locale.ROOT)`, max 254, `@Email`; unique on the normalised value. - impact if wrong: case-sensitive local parts collide; different unique key needed.
- **D7** (user decision, roadmap D9) Duplicate email on sign-up re-renders the page (`200`, view `account/signup`) with the global (not field) error `Could not create an account with these details.`; no wording says the email exists; the password is cleared and nothing is saved. This reduces but does not fully remove account enumeration (the response still differs from a successful sign-up); a fully non-revealing flow needs email verification, which stays out of scope.
- **A3** withdrawn; superseded by D7.
- **A4** (assumption, roadmap A10) Table name `user_account`. - impact if wrong: rename in V3 before first deployment only.
- **A5** (assumption, roadmap A9) No role or `enabled` column; every account later gets `ROLE_USER`. - impact if wrong: later migration adds columns.
- **A6** (assumption) The duplicate-email exception is a public static nested class `AccountService.DuplicateEmailException` (keeps the slice at 12 tasks; no other slice references it). - impact if wrong: move it to its own file; no behaviour change.
- **A7** (assumption) The sign-up page has no `Log in` link in this slice, because `/login` does not exist until slice 02 (a link would lead to a 404). - impact if wrong: none; slice 02 adds the link.

## Context
### Stack
- Spring Boot 4.1.2 parent, Java 21, Maven wrapper (`pom.xml:5-10`, `pom.xml:30`).
- Starters: data-jpa, flyway, security, thymeleaf, validation, webmvc; `flyway-mysql`; H2 (runtime) and `mysql-connector-j` (runtime) (`pom.xml:32-71`). Test starters incl. `spring-boot-starter-security-test` and `spring-boot-starter-webmvc-test` (`pom.xml:72-101`). Spring Security resolved by Boot 4.1.2 is 7.1.x (the predecessor PRP recorded 7.1.2; confirm with the dependency check command if an API does not compile). No new dependencies are needed or allowed.
- Hibernate `ddl-auto=validate`, Flyway enabled, `open-in-view=false`, `Instant` stored as `TIMESTAMP` (`src/main/resources/application.properties:6-10`). H2 URL in MySQL mode with `DATABASE_TO_LOWER=TRUE` (`application.properties:3`).
- Tests: JUnit 5, AssertJ, MockMvc via `@SpringBootTest` + `@AutoConfigureMockMvc` (Boot 4 package `org.springframework.boot.webmvc.test.autoconfigure`, `CartControllerTest.java:20`), spring-security-test `csrf()` (`CartControllerTest.java:4`); every Spring test context gets its own random H2 database (`src/test/resources/config/application.properties:1`).

### Patterns to follow
- `src/main/resources/db/migration/V1__create_schema.sql:1-7,27-46` - DDL style: `BIGINT AUTO_INCREMENT PRIMARY KEY`, `VARCHAR(n) NOT NULL`, `DATETIME(6)`, named `uk_...` constraints.
- `src/main/java/com/example/ecommerce/order/CustomerOrder.java:25-109,121-123` - entity style: `@Entity @Table`, `IDENTITY` id, explicit `@Column(name, length, nullable)`, `Instant createdAt` (`:80-81`), protected no-arg constructor, public all-args constructor, getters only.
- `src/main/java/com/example/ecommerce/catalog/CategoryRepository.java:1-10` - repository style (`JpaRepository<Entity, Long>` + derived query).
- `src/main/java/com/example/ecommerce/config/ClockConfig.java:12-15` - `Clock` bean to inject for `createdAt`.
- `src/main/java/com/example/ecommerce/config/SecurityConfig.java:14-34` - the only security config; this slice adds one `@Bean` method and nothing else.
- `src/main/java/com/example/ecommerce/checkout/EmptyCartException.java:3-8` - exception style with a fixed message.
- `src/main/java/com/example/ecommerce/checkout/CheckoutForm.java:15-71,169-177` - form bean with Bean Validation annotations and explicit messages; `toString()` that hides sensitive fields.
- `src/main/java/com/example/ecommerce/checkout/CheckoutController.java:21-45,61-94` - controller style: constructor injection, `@InitBinder` allow-list (`:40-45`), `@Valid @ModelAttribute` + `BindingResult`, re-render on error, clearing sensitive fields before re-render (`:90-94`), `redirect:` strings.
- `src/main/java/com/example/ecommerce/cart/CartController.java:50` - `redirectAttributes.addFlashAttribute("success", ...)`; `products/list.html:7` renders the `flash` fragment, so the message appears on `/products`.
- `src/main/resources/templates/checkout/form.html:1-11,37-51,109-111` - page skeleton (head/header/flash/footer fragments) and `th:action` + `th:object` + `th:field` + `#fields.hasErrors` form markup; `:82` and `:100` show sensitive inputs written without `th:field`.
- `src/main/resources/static/css/app.css:69-71` - `.checkout-form` label/input rules to mirror for `.account-form`.
- `src/test/java/com/example/ecommerce/cart/CartControllerTest.java:27-58,294-309` - MockMvc test with a shared `MockHttpSession`, `csrf()`, `SeedData.idOf`, 403 without CSRF and with `csrf().useInvalidToken()`.
- `src/test/java/com/example/ecommerce/checkout/CheckoutFlowIntegrationTest.java:48-52,455-474` - `@Sql(restore-stock.sql)` and serializing every session attribute to scan for secrets.
- `src/test/java/com/example/ecommerce/EcommerceApplicationTests.java:42-47` - Flyway history query style (do not modify this file in this slice).
- `src/test/java/com/example/ecommerce/support/SeedData.java:13-19` - product id lookup by SKU.

### Contracts

**Database - `src/main/resources/db/migration/V3__create_user_account.sql`** (must run on H2 MySQL mode and MySQL 8):
```sql
CREATE TABLE user_account (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  email VARCHAR(254) NOT NULL,
  password_hash VARCHAR(255) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT uk_user_account_email UNIQUE (email)
);
```

**Entity - `com.example.ecommerce.account.UserAccount`** (`@Entity @Table(name = "user_account")`): `Long id` (`@Id @GeneratedValue(strategy = GenerationType.IDENTITY)`), `String email` (`@Column(name = "email", length = 254, nullable = false)`), `String passwordHash` (`@Column(name = "password_hash", length = 255, nullable = false)`), `Instant createdAt` (`@Column(name = "created_at", nullable = false)`). Protected no-arg constructor; `public UserAccount(String email, String passwordHash, Instant createdAt)`; getters only; no `toString()` that includes the hash. Static members:
- `public static final int MAX_PASSWORD_BYTES = 72;`
- `public static String normalizeEmail(String raw)` -> `null` if `raw == null`, else `raw.trim().toLowerCase(Locale.ROOT)`.
- `public static boolean passwordTooLong(CharSequence raw)` -> `raw != null && raw.toString().getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES`.

**Repository - `UserAccountRepository extends JpaRepository<UserAccount, Long>`**: `Optional<UserAccount> findByEmail(String email)` (used by slice 02 and by tests), `boolean existsByEmail(String email)`.

**`LengthLimitedPasswordEncoder implements PasswordEncoder`** (plain class, not a component): field `PasswordEncoder delegate = PasswordEncoderFactories.createDelegatingPasswordEncoder()`; `encode(raw)` delegates; `matches(raw, encoded)` returns `false` when `raw == null`, `encoded == null` or `UserAccount.passwordTooLong(raw)`, else delegates; `upgradeEncoding(encoded)` delegates. Purpose: a password over 72 bytes must never reach bcrypt (recent bcrypt implementations throw `IllegalArgumentException` above 72 bytes); slice 02 relies on `matches` returning `false` for login.

**`SecurityConfig` change**: add exactly
```java
@Bean
PasswordEncoder passwordEncoder() {
    return new LengthLimitedPasswordEncoder();
}
```
plus the two imports. The `securityFilterChain` bean (`SecurityConfig.java:17-25`), the `InMemoryUserDetailsManager` bean (`:27-33`) and the class javadoc (`:10-13`) stay unchanged (they change in slices 02 and 04).

**Service - `AccountService`** (`@Service`, constructor-injected `UserAccountRepository`, `PasswordEncoder`, `Clock`):
- `public static class DuplicateEmailException extends RuntimeException` with the fixed message `Email already registered` (never includes the email), public no-arg constructor.
- `public UserAccount register(String email, String rawPassword)`: `String normalized = UserAccount.normalizeEmail(email)`; if `repository.existsByEmail(normalized)` -> throw `new DuplicateEmailException()`; else `return repository.saveAndFlush(new UserAccount(normalized, passwordEncoder.encode(rawPassword), Instant.now(clock)))`; a `DataIntegrityViolationException` (`org.springframework.dao`) from `saveAndFlush` (concurrent duplicate) is rethrown as `DuplicateEmailException`. The broad catch is accepted because the only constraint user input can violate is `uk_user_account_email`: the NOT NULL columns are always set by the service and email length is validated before. Not `@Transactional` (each repository call is its own transaction). Never logs the password or hash. Callers must validate the password length first (the controller does).

**Sign-up form - `SignUpForm`** (mutable bean, `email`, `password`):
- `email`: `@NotBlank(message = "Email is required")`, `@Email(message = "Email is invalid")`, `@Size(max = 254, message = "Email must be at most 254 characters")`; `setEmail(value)` stores `UserAccount.normalizeEmail(value)`.
- `password`: `@NotBlank(message = "Password is required")`, `@Size(min = 8, max = 72, message = "Password must be between 8 and 72 characters")`; not trimmed.
- `toString()` returns `SignUpForm[email=<email>, password=***]` (never the password).

**Routes**

| Method | Path | Handler | Request | Response |
|---|---|---|---|---|
| GET | `/signup` | `AccountController.signUpForm` | - | `200` view `account/signup` with a new `SignUpForm` as `signUpForm` |
| POST | `/signup` | `AccountController.signUp` | form `email`, `password`, `_csrf`; `@InitBinder("signUpForm")` allow-list `email`, `password` | valid -> `302 /products` + flash `success` = `Your account has been created.`; invalid -> `200` view `account/signup` with field errors and the password cleared; duplicate -> `200` view `account/signup` with the global error `Could not create an account with these details.` and the password cleared; CSRF missing/invalid -> `403` (Spring Security filter, controller not reached) |

`signUp` steps: (1) if `result` has no error on `password` and `UserAccount.passwordTooLong(form.getPassword())` -> `result.rejectValue("password", "password.tooLong", "Password is too long")`; (2) if `result.hasErrors()` -> `form.setPassword(null)`, return `account/signup`; (3) `accountService.register(form.getEmail(), form.getPassword())`; on `AccountService.DuplicateEmailException` -> `result.reject("signup.failed", "Could not create an account with these details.")` (global error, not on `email`; D7), `form.setPassword(null)`, return `account/signup`; (4) `redirectAttributes.addFlashAttribute("success", "Your account has been created.")`, return `redirect:/products`. No session attributes are written by the controller (no `@SessionAttributes`).

**UI - `src/main/resources/templates/account/signup.html`**: head fragment `head('Sign up')`, header, flash and footer fragments as in `checkout/form.html:3-7,109`; `<main class="container">`; `<h1>Create an account</h1>`; `<form class="account-form" th:action="@{/signup}" th:object="${signUpForm}" method="post" novalidate>`; first inside the form the global-error block `<div class="flash flash-error" th:if="${#fields.hasGlobalErrors()}"><p th:each="err : ${#fields.globalErrors()}" th:text="${err}">Error</p></div>` (as `checkout/form.html:38-40`); `<label for="email">Email</label>` + `<input type="email" th:field="*{email}" autocomplete="email" maxlength="254">` + `<p class="error" th:if="${#fields.hasErrors('email')}" th:errors="*{email}"></p>`; `<label for="password">Password</label>` + `<input type="password" id="password" name="password" autocomplete="new-password">` (no `th:field`, no `value`) + `<p class="error" th:if="${#fields.hasErrors('password')}" th:errors="*{password}"></p>`; `<p class="muted">At least 8 characters.</p>`; `<button type="submit" class="button primary">Sign up</button>`. No `<a>` to `/login` or `/signup`.

**CSS - `app.css`**: `.account-form { background: #fff; border: 1px solid #e3e7ec; border-radius: 8px; padding: 1rem 1.25rem; max-width: 32rem; }`, `.account-form label { display: block; font-weight: 600; margin-top: .5rem; }`, `.account-form input { width: 100%; max-width: 28rem; }`, `.account-form button { margin-top: 1rem; }`.

### Gotchas
- **Keep exactly one `UserDetailsService`.** Do not add `AccountUserDetailsService` or any other `UserDetailsService` in this slice; `EcommerceApplicationTests.java:62-69` asserts the single empty `InMemoryUserDetailsManager` and must pass unmodified. Adding only a `PasswordEncoder` bean is compatible: Spring Security uses it for the (empty) in-memory store, and form login stays disabled (`SecurityConfig.java:21`).
- **Stored hashes need the `{id}` prefix** (`{bcrypt}...`), otherwise `DelegatingPasswordEncoder.matches` throws `IllegalArgumentException` (https://docs.spring.io/spring-security/reference/features/authentication/password-storage.html). Always encode through the `PasswordEncoder` bean; never call `BCryptPasswordEncoder` directly in `AccountService`.
- **bcrypt 72-byte limit:** recent Spring Security `BCryptPasswordEncoder` throws `IllegalArgumentException` for passwords over 72 bytes, so the controller must reject them (`Password is too long`) before calling `register`; otherwise the multi-byte AC2 case becomes a 500.
- **`ddl-auto=validate`:** the entity must match V3 exactly in names and types (`Instant` <-> `DATETIME(6)` as in `CustomerOrder.java:80-81` / `V1__create_schema.sql:44`). Never edit V1/V2; never relax `validate` (`README.md:59-60`).
- **Reserved word:** do not name the table `user`.
- **Do not put `SignUpForm` in the session** (no `@SessionAttributes`); it holds the raw password. Clear the password before every re-render and never write the password input with `th:field` or `th:value`.
- **CSRF:** only `th:action` forms get the hidden `_csrf` input; a plain `action=` does not (https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html). Spring Security rejects a POST without a valid token with `403` before the controller runs.
- **Hidden entry point:** do not touch `src/main/resources/templates/fragments/layout.html` and do not add any link to `/signup` or `/login` anywhere (AC6). `/login` does not exist in this slice.
- **Shared test contexts:** Spring caches application contexts across test classes with the same configuration, so they share one H2 database. Every new test must use unique emails (for example `"u-" + UUID.randomUUID() + "@example.com"`) and must not assert that `user_account` is empty.
- **Flash attributes in MockMvc:** `SessionFlashMapManager` stores the flash map in the HTTP session, so with a shared `MockHttpSession` the next `GET /products` renders the message; alternatively assert `flash().attribute("success", ...)` on the POST result.
- **Security 7 API drift:** use the lambda DSL only. If a method named here does not compile against the resolved jar, use the equivalent the compiler offers and note the deviation in the Execution log; the compiler is authoritative.
- **JDK:** the wrapper needs JDK 21; this machine's `JAVA_HOME` points to JDK 17 (forked tests fail with class file version 65 errors). Every command sets `JAVA_HOME` to JDK 21 first (`README.md:18-19`).

## Commands
All commands run in PowerShell from `C:\Users\Admin\workspace\ecommerce-app`.

| Purpose | Command | Baseline |
|---|---|---|
| test | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21"; .\mvnw.cmd test` | passes: 220 tests, 0 failures, 0 errors, 0 skipped (measured at base_commit while planning the predecessor `PRPs/user-login-logout.md`, same day, same commit; not re-run for this slice). The executor runs this command on `feature/login` before Phase 1 and records the measured baseline (total and per-class counts) as its first Execution log entry; that measured value is authoritative for every Verify below. |
| build | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21"; .\mvnw.cmd clean verify` | not run during planning; documented in `README.md:75-77`; `test` compiles everything |
| lint | none | no lint/checkstyle plugin configured (`pom.xml:104-111`) |
| run | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21"; .\mvnw.cmd spring-boot:run` | not run during planning; documented in `README.md:21-25` |
| dependency check | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21"; .\mvnw.cmd dependency:tree` | not run during planning; standard Maven goal, only to confirm the Spring Security version if an API does not compile |
| test-file check | `git status --porcelain src/test` and `git diff --stat $(git merge-base HEAD feature/login) -- src/test src/main/resources/templates/fragments` (run on the slice branch before it merges; `$(...)` works in PowerShell and Git Bash) | not run during planning; standard git; at the slice start both print nothing |

## Run the app
- **Start:** in PowerShell at `C:\Users\Admin\workspace\ecommerce-app`: `$env:JAVA_HOME="C:\Program Files\Java\jdk-21"; .\mvnw.cmd spring-boot:run` **URL/port:** http://localhost:8080 (port from `application.properties:2`) **Ready when:** the log contains `Started EcommerceApplication` and `curl.exe -s -o NUL -w "%{http_code}" http://localhost:8080/products` prints `200`.
- **Test data:** the catalog is seeded by Flyway V2 on every start. Accounts are created through http://localhost:8080/signup during the check, with made-up addresses such as `evidence-user@example.com` and a throwaway password. Everything is lost when the app stops.
- **Backends:** database = in-memory H2 inside the app process (local); payment = in-process fake gateway `app.payment.gateway=fake` (local); no external services. Do not start the `prod` profile for evidence.
- **Stop:** press Ctrl+C in the terminal running `spring-boot:run` (answer `Y` if asked to terminate the batch job).

## Phases

### Phase 1: Account table, entity and repository
**Agent:** backend-developer
**Depends on:** none
**Verify:** `$env:JAVA_HOME="C:\Program Files\Java\jdk-21"; .\mvnw.cmd test` -> BUILD SUCCESS, 220 tests, 0 failures, 0 errors

- [x] **T1.1** CREATE `src/main/resources/db/migration/V3__create_user_account.sql` - exactly the DDL in Contracts (table `user_account`, unique constraint `uk_user_account_email`). Pattern: `src/main/resources/db/migration/V1__create_schema.sql:1-7,27-46`. Covers: AC1, AC9
- [x] **T1.2** CREATE `src/main/java/com/example/ecommerce/account/UserAccount.java` - JPA entity per Contracts, incl. `MAX_PASSWORD_BYTES = 72`, `normalizeEmail(String)` and `passwordTooLong(CharSequence)`; no setters. Pattern: `src/main/java/com/example/ecommerce/order/CustomerOrder.java:25-109,121-123`. Covers: AC1, AC2, AC3, AC9
- [x] **T1.3** CREATE `src/main/java/com/example/ecommerce/account/UserAccountRepository.java` - `JpaRepository<UserAccount, Long>` with `Optional<UserAccount> findByEmail(String email)` and `boolean existsByEmail(String email)`. Pattern: `src/main/java/com/example/ecommerce/catalog/CategoryRepository.java:1-10`. Covers: AC1, AC3

### Phase 2: Password encoder and sign-up service
**Agent:** backend-developer
**Depends on:** Phase 1
**Verify:** `$env:JAVA_HOME="C:\Program Files\Java\jdk-21"; .\mvnw.cmd test` -> BUILD SUCCESS, 220 tests, 0 failures, 0 errors (`EcommerceApplicationTests` unmodified and green)

- [x] **T2.1** CREATE `src/main/java/com/example/ecommerce/account/LengthLimitedPasswordEncoder.java` - `PasswordEncoder` wrapper per Contracts (delegating encoder inside; `matches` returns `false` for a `null` raw password, a `null` encoded hash or `UserAccount.passwordTooLong(raw)`; `upgradeEncoding` delegates). Covers: AC1, AC9
- [x] **T2.2** MODIFY `src/main/java/com/example/ecommerce/config/SecurityConfig.java` - add only the `@Bean PasswordEncoder passwordEncoder()` method returning `new LengthLimitedPasswordEncoder()` and its imports (`org.springframework.security.crypto.password.PasswordEncoder`, `com.example.ecommerce.account.LengthLimitedPasswordEncoder`); leave the filter chain, the `InMemoryUserDetailsManager` bean and the javadoc untouched. Covers: AC1, AC7, AC9
- [x] **T2.3** CREATE `src/main/java/com/example/ecommerce/account/AccountService.java` - `@Service` with constructor-injected `UserAccountRepository`, `PasswordEncoder`, `Clock`; nested `public static class DuplicateEmailException extends RuntimeException` (message `Email already registered`); `register(String email, String rawPassword)` exactly per Contracts (normalise, `existsByEmail` -> `DuplicateEmailException`, `saveAndFlush`, catch `DataIntegrityViolationException` -> `DuplicateEmailException`). Pattern: `src/main/java/com/example/ecommerce/config/ClockConfig.java:12-15` for the `Clock`, `src/main/java/com/example/ecommerce/checkout/EmptyCartException.java:3-8` for the exception. Covers: AC1, AC3

### Phase 3: Sign-up page
**Agent:** backend-developer
**Depends on:** Phase 2
**Verify:** `$env:JAVA_HOME="C:\Program Files\Java\jdk-21"; .\mvnw.cmd test` -> BUILD SUCCESS, 220 tests, 0 failures, 0 errors; `git diff --stat $(git merge-base HEAD feature/login) -- src/main/resources/templates/fragments` prints nothing

- [x] **T3.1** CREATE `src/main/java/com/example/ecommerce/account/SignUpForm.java` - mutable form bean with `email` and `password`, annotations and messages exactly as in Contracts; `setEmail` normalises via `UserAccount.normalizeEmail`; `toString()` without the password. Pattern: `src/main/java/com/example/ecommerce/checkout/CheckoutForm.java:15-71,169-177`. Covers: AC2, AC8
- [x] **T3.2** CREATE `src/main/resources/templates/account/signup.html` - sign-up page exactly per Contracts UI (`th:action="@{/signup}"`, `th:object="${signUpForm}"`, global-error block at the top of the form, `th:field` for email, plain password input without value, `th:errors` for both fields, no links to `/login` or `/signup`). Pattern: `src/main/resources/templates/checkout/form.html:1-11,37-51,109-111`. Covers: AC2, AC3, AC5, AC6
- [x] **T3.3** CREATE `src/main/java/com/example/ecommerce/account/AccountController.java` - `@Controller` with constructor-injected `AccountService`; `@InitBinder("signUpForm")` allow-list `email`, `password`; `GET /signup` and `POST /signup` (`@Valid @ModelAttribute("signUpForm") SignUpForm form, BindingResult result, RedirectAttributes redirectAttributes`) exactly per the Routes table and the `signUp` steps in Contracts; on `AccountService.DuplicateEmailException` call `result.reject("signup.failed", "Could not create an account with these details.")` (global error, never `rejectValue` on `email`, no wording that the email exists). Pattern: `src/main/java/com/example/ecommerce/checkout/CheckoutController.java:21-45,61-94`, flash as `src/main/java/com/example/ecommerce/cart/CartController.java:50`. Covers: AC1, AC2, AC3, AC4, AC5, AC8
- [x] **T3.4** MODIFY `src/main/resources/static/css/app.css` - insert the four `.account-form` rules from Contracts after line 73 (`.checkout-form .row input { max-width: 9rem; }`, the last `.checkout-form` rule; the pattern rules they mirror are `app.css:69-71`); change nothing else. Covers: AC5

### Phase 4: Tests
**Agent:** test-writer
**Depends on:** Phase 3
**Verify:** `$env:JAVA_HOME="C:\Program Files\Java\jdk-21"; .\mvnw.cmd test` -> BUILD SUCCESS, more than 220 tests, 0 failures, 0 errors; the pre-existing classes still report CartControllerTest 21, CartServiceTest 23, CartTest 11, ProductControllerTest 22, ProductRepositoryTest 15, CheckoutConcurrencyTest 3, CheckoutFlowIntegrationTest 14, CheckoutFormValidationTest 54, CheckoutGatewayErrorIntegrationTest 1, CheckoutServiceTest 8, MoneyFormatterTest 4, EcommerceApplicationTests 3, CardBrandTest 18, CardNumbersTest 15, FakePaymentGatewayTest 8 tests; `git status --porcelain src/test` shows only `?? src/test/java/com/example/ecommerce/account/` (if Phase 4 is already committed: `git diff --stat $(git merge-base HEAD feature/login) -- src/test` lists only new files under `src/test/java/com/example/ecommerce/account/`)

- [x] **T4.1** CREATE `src/test/java/com/example/ecommerce/account/AccountServiceTest.java` - `@SpringBootTest` with `AccountService`, `PasswordEncoder`, `ApplicationContext` and `JdbcTemplate` autowired; unique emails per test. Tests: `register("  Mixed.Case-<uuid>@Example.COM ", "s3cret-pass")` stores the trimmed lowercase email, a hash starting with `{bcrypt}`, not equal to the raw password, `passwordEncoder.matches` true, `created_at` not null; a second registration with different case and surrounding spaces throws `AccountService.DuplicateEmailException`, row count stays 1 and `password_hash` unchanged; a test that builds `new AccountService(mock(UserAccountRepository.class), new LengthLimitedPasswordEncoder(), Clock.systemUTC())`, stubs `existsByEmail(any())` -> `false` (Mockito `ArgumentMatchers.any()`; an unstubbed call with a different argument would also return `false`, so `any()` keeps the test independent of normalisation) and `saveAndFlush(any())` -> throws `DataIntegrityViolationException`, and asserts `DuplicateEmailException`; context: `context.getBean(PasswordEncoder.class)` is a `LengthLimitedPasswordEncoder`, `encode("x")` starts with `{bcrypt}`, `matches(null, hash)`, `matches("s3cret-pass", null)` and `matches("a".repeat(73), hash)` are `false` without exception, `matches` with the right password is `true`; `select count(*) from flyway_schema_history where success = true and version = '3'` equals 1 and `select count(*) from user_account` succeeds (no value assertion). Pattern: `src/test/java/com/example/ecommerce/EcommerceApplicationTests.java:42-47`. Covers: AC1, AC3, AC9
- [x] **T4.2** CREATE `src/test/java/com/example/ecommerce/account/SignUpControllerTest.java` - `@SpringBootTest @AutoConfigureMockMvc`, fresh `MockHttpSession` per test, unique emails. Tests: AC5 (`GET /signup` -> 200, view `account/signup`, body contains `<title>Sign up | Shop</title>`, `Create an account`, `action="/signup"`, `name="email"`, `name="password"`, `name="_csrf"`; the page legitimately contains `value=` elsewhere (hidden `_csrf` input, header search input), so extract only the password tag with the regex `<input[^>]*name="password"[^>]*>`, assert exactly one match, and assert that tag does not contain `value=`); AC1 (add 1 x `BOOK-001` via `POST /cart/items` with csrf, then `POST /signup` with `"  Jane.Doe-" + uuid + "@Example.com "` and `s3cret-pass` -> 302 `/products`, `flash().attribute("success", "Your account has been created.")`, `unauthenticated()`; DB row has the lowercase trimmed email and a `{bcrypt}` hash not equal to the raw password; next `GET /products` with the session contains `Your account has been created.`; `GET /cart` still lists the book); AC2 (one `@ParameterizedTest` with `@MethodSource` supplying 7 rows of (email, password, expected message, password may appear in body), with exactly the values in AC2; the blank-password row sets "may appear" to true, every other row false; the 255-character email built as 64 x `a` + `@` + 63 x `b` + `.` + 63 x `c` + `.` + 58 x `d` + `.com` with an assertion that its length is 255; each asserts 200, view `account/signup`, body (read as UTF-8) contains the message, no row for the normalised email (`select count(*) from user_account where email = ?` with `UserAccount.normalizeEmail(email)`), and, except for blank password, body does not contain the submitted password); AC3 (register first, then ` JANE.doe-...` upper-case variant -> 200, view `account/signup`, `model().attributeHasErrors("signUpForm")`; read the `BindingResult` from `result.getModelAndView().getModel()` (key `BindingResult.MODEL_KEY_PREFIX + "signUpForm"`) and assert `getGlobalError().getCode()` is `signup.failed` and `hasFieldErrors("email")` is false; body contains `Could not create an account with these details.` and contains neither `already exists` nor `already registered`; the password tag (same regex as AC5) has no `value=`; count 1, hash unchanged); AC4 (`POST /signup` without csrf and with `csrf().useInvalidToken()` -> 403, no row); AC6 (anonymous `GET /products`, `GET /cart` and `GET /signup` bodies do not contain `href="/signup"` or `href="/login"`, and `/products` contains `Cart (0)`); AC8 (after the AC1 flow and after an invalid sign-up with `not-an-email` / `Zq9#Valid-Pass` in a session that first added a cart item: session has at least one attribute; serialize every attribute as in `CheckoutFlowIntegrationTest.java:455-474` and assert neither the raw password nor (successful case) the hash read from `user_account` appears in the bytes or `toString()`); allow-list (`POST /signup` with extra `passwordHash=plain-injected`, `id=999999`, `createdAt=2000-01-01T00:00:00Z` -> 302, stored hash starts with `{bcrypt}` and is not `plain-injected`). Pattern: `src/test/java/com/example/ecommerce/cart/CartControllerTest.java:27-58,294-309`. Covers: AC1, AC2, AC3, AC4, AC5, AC6, AC7, AC8

### Phase 5: CI pipeline (user-approved addition, D10)
**Agent:** general-developer
**Depends on:** Phase 4
**Verify:** push the branch; `gh pr checks <PR>` -> `Build and test (JDK 21)` passes

- [x] **T5.1** CREATE `.github/workflows/ci.yml` - on push and pull_request to `main` and `feature/**`: checkout, Temurin JDK 21 with Maven cache, `bash ./mvnw -B -ntp verify` (mvnw is mode 644, so run via bash), upload surefire reports on failure. Covers: AC10

## Test plan
| AC | Test type | Test file | What it proves | Evidence | Evidence steps and expected result |
|---|---|---|---|---|---|
| AC1 | integration (MockMvc + JDBC), service | `src/test/java/com/example/ecommerce/account/SignUpControllerTest.java`, `src/test/java/com/example/ecommerce/account/AccountServiceTest.java` | Sign-up stores normalised email + bcrypt hash, redirects with flash, does not log in, keeps the cart | screenshot | App running (Run the app). Add any product to the cart, open http://localhost:8080/signup, enter `  Evidence-User@Example.com ` and a throwaway 10-character password, submit. Expected: lands on `/products` with the green flash `Your account has been created.`, header still `Cart (1)` and no `Signed in as`. Screenshot. (The stored row itself is proven by the tests; the in-memory H2 has no console.) |
| AC2 | integration (MockMvc) | `src/test/java/com/example/ecommerce/account/SignUpControllerTest.java` | Each validation rule rejects, no row, no echo of the password | screenshot | On http://localhost:8080/signup submit `not-an-email` with password `Zq9#x`. Expected: page re-rendered with `Email is invalid` and `Password must be between 8 and 72 characters`, password field empty. Screenshot. |
| AC3 | integration (MockMvc), service | `src/test/java/com/example/ecommerce/account/SignUpControllerTest.java`, `src/test/java/com/example/ecommerce/account/AccountServiceTest.java` | Case/whitespace-insensitive duplicate refused with the generic global error, nothing saved; concurrent duplicate mapped | screenshot | After the AC1 step, open `/signup` again and submit `EVIDENCE-USER@example.com` with any valid password. Expected: page re-rendered with the red box `Could not create an account with these details.` at the top of the form, no message under the email field, no text saying the email exists, password field empty. Screenshot. |
| AC4 | integration (MockMvc) | `src/test/java/com/example/ecommerce/account/SignUpControllerTest.java` | POST /signup without a valid CSRF token is refused and creates nothing | http | App running. `curl.exe -s -o NUL -w "%{http_code}" -X POST -d "email=csrf-check@example.com&password=longenough1" http://localhost:8080/signup` -> `403`. Then submit `csrf-check@example.com` with a valid password through the form in a browser: it is accepted (proves no row was created by the curl call). |
| AC5 | integration (MockMvc) | `src/test/java/com/example/ecommerce/account/SignUpControllerTest.java` | Sign-up page renders with a CSRF-protected POST form and no password value | screenshot | Open http://localhost:8080/signup. Expected: heading `Create an account`, Email and Password fields, `Sign up` button, tab title `Sign up | Shop`. Screenshot. In view-source confirm `action="/signup"`, `method="post"` and `<input type="hidden" name="_csrf"`. |
| AC6 | integration (MockMvc) | `src/test/java/com/example/ecommerce/account/SignUpControllerTest.java` | No visible entry point to sign-up or login yet; header unchanged | http | App running. `curl.exe -s http://localhost:8080/products \| Select-String -Pattern 'href="/signup"','href="/login"'` -> no output; `curl.exe -s http://localhost:8080/products \| Select-String -Pattern 'Cart \(0\)'` -> one match (`\|` is only the table escape; type a plain `|`). Paste both outputs. |
| AC7 | full regression | all pre-existing test classes (unmodified) | Guest flows and security setup unchanged | cli-output | Run `$env:JAVA_HOME="C:\Program Files\Java\jdk-21"; .\mvnw.cmd test`. Expected: BUILD SUCCESS, 0 failures/errors, pre-existing per-class counts as listed in the Phase 4 Verify; on the slice branch `git diff --stat $(git merge-base HEAD feature/login) -- src/test` lists only new files under `src/test/java/com/example/ecommerce/account/`. Paste the summary lines. |
| AC8 | integration (MockMvc) | `src/test/java/com/example/ecommerce/account/SignUpControllerTest.java` | No password or hash in serialized session attributes after sign-up (success or failure) | tests-only (session internals are not observable from a browser or HTTP client) | - |
| AC9 | context/service test | `src/test/java/com/example/ecommerce/account/AccountServiceTest.java` | Bcrypt encoder bean, over-long password safe, V3 applied, `validate` passes | log | Start the app (Run the app). Expected in the startup log: a Flyway line migrating to version `3 - create user account`, `Started EcommerceApplication`, and no line containing `Using generated security password`. Copy the relevant lines. |
| AC10 | CI | `.github/workflows/ci.yml` | Every PR runs the full build and tests on GitHub | cli-output | `gh pr checks <PR>` shows `Build and test (JDK 21)` pass; link the Actions run in the PR. |

## Edge cases and errors
- Email with surrounding spaces or upper case -> stored trimmed + lowercase; duplicates detected on the normalised value (AC1, AC3; T1.2, T3.1, T2.3).
- Password with leading/trailing spaces -> kept exactly, never trimmed (A1; T3.1).
- Password of at most 72 characters but over 72 UTF-8 bytes -> field error `Password is too long`, never a 500 (AC2; T3.3).
- `LengthLimitedPasswordEncoder.matches` with a `null` raw password, a `null` stored hash or a password over 72 bytes -> `false`, no exception (AC9; T2.1, T4.1).
- Two concurrent sign-ups with the same email -> unique constraint `uk_user_account_email`; the loser gets the duplicate message (AC3; T2.3, T4.1).
- Extra request parameters on `POST /signup` (`id`, `passwordHash`, `createdAt`) -> ignored by the `@InitBinder` allow-list (T3.3, T4.2).
- Invalid sign-up -> password cleared before re-render and never written into the page or the session (AC2, AC8; T3.3, T3.2).
- Email containing HTML -> rejected by `@Email` or rendered escaped through `th:field` (T3.2).
- `GET /login` in this slice -> unchanged behaviour (no handler, 404 page); nothing links to it (AC6).
- Database unavailable during sign-up -> existing generic error page, no stack trace (`application.properties:13-14`).
- Deployed environment built from `feature/login` -> the hidden `/signup` lets anyone who knows the URL create `user_account` rows, with no throttling (throttling is out of scope for the whole series). Accepted; with integration delivery this only affects environments built from `feature/login`, never `main` (D6).

## Rollback
- Code: revert the slice PR's commits on `feature/login` (`git revert`, no force-push); this removes the sign-up page, the account classes and the `PasswordEncoder` bean. No other behaviour depends on them in this slice. `main` is not affected (it changes only through the series release PR).
- Database: the default profile uses in-memory H2, so nothing persists. On any persistent MySQL (`prod`) where V3 ran, reverting the code while the `user_account` table and the version `3` row in `flyway_schema_history` remain makes Flyway validation fail at startup (applied migration not found locally). Either keep `V3__create_user_account.sql` in the reverted code (the unused table is harmless), or, as a deliberate manual step, run `DROP TABLE user_account;` and `DELETE FROM flyway_schema_history WHERE version = '3';`. Dropping the table is **irreversible**: all registered accounts and password hashes are lost. Take a backup first.
- Later slices (02-04) build on this one; revert them first if they have merged.

## Revision log
- v1 2026-11-30: initial draft, slice 01 of the `login` series, derived from the reviewed (PASS 8/10) over-limit `PRPs/user-login-logout.md`: kept its V3 DDL, entity, repository, encoder, service, sign-up form, validation ACs, duplicate handling, CSRF and session-secret checks; changed per the accepted slice proposal: success flash `Your account has been created.` without auto-login, no header change (hidden entry point), no `Log in` link on the sign-up page, `SecurityConfig` gains only the `PasswordEncoder` bean, `EcommerceApplicationTests` left unmodified (V3 and encoder context checks moved to `AccountServiceTest`), `DuplicateEmailException` nested in `AccountService` to stay within 12 tasks.
- v2 2026-11-30: user decision integration delivery (roadmap D8): `base_branch: feature/login` (base_commit unchanged), new D6, Goal and Rollback (revert on `feature/login`) updated. Review fixes (non-blocking): T4.2 AC5 checks only the password `<input>` tag via regex `<input[^>]*name="password"[^>]*>` for `value=`; T4.1 stubs `existsByEmail(any())` and `saveAndFlush(any())`; T4.2 AC2 cases as one `@ParameterizedTest` + `@MethodSource` (7 rows); Commands note that the 220 baseline comes from the predecessor PRP and the executor records the measured baseline as its first Execution log entry; new edge case for the hidden `/signup` on deployed `feature/login` environments. User decision D7 (roadmap D9) replaces A3: duplicate email gives the global error `Could not create an account with these details.` via `result.reject("signup.failed", ...)` (no field error, no wording that the email exists, password cleared, nothing saved); AC3, Contracts (Routes, `signUp` step 3, UI global-error block per `checkout/form.html:38-40`), T3.2, T3.3, T4.2 and the AC3 evidence row updated. Task count unchanged at 12.
- v3 2026-11-30: prp-reviewer round 2 (PASS, confidence 8), non-blocking fixes: D6 states `feature/login` is created at exactly `base_commit` and `main` is merged into it afterwards if it moved; every pinned-SHA diff check (test-file check command, Phase 3 Verify, Phase 4 Verify, AC7 evidence) now uses the slice start commit `$(git merge-base HEAD feature/login)`; T4.2 AC2 "no row" check queries `UserAccount.normalizeEmail(email)`; T3.4 inserts after line 73 (`.checkout-form .row input`); `LengthLimitedPasswordEncoder.matches` also returns `false` for `encoded == null` (Contracts, T2.1, T4.1 assertion, edge case); `confidence: 8`. Task count unchanged at 12.

## Execution log
(Written by /prp-execution only.)
- 2026-11-30: execution started. Integration branch `feature/login` created at 9f5fa530cb515633f36027d3582c8c96caec8a13 and pushed; slice branch `feature/login-01-signup` created from `origin/feature/login`; status in-progress. Slice start commit (merge-base with feature/login): 9f5fa530cb515633f36027d3582c8c96caec8a13.
- 2026-11-30: baseline measured on `feature/login-01-signup` with JDK 21 (`.\mvnw.cmd test`): 220 tests, 0 failures, 0 errors, 0 skipped (15 test classes). This is the baseline every Verify uses.
- 2026-11-30: Phase 1 done (T1.1-T1.3), Verify passed: 220 tests, 0 failures, 0 errors. No deviations.
- 2026-11-30: Phase 2 done (T2.1-T2.3), Verify passed: 220 tests, 0 failures, 0 errors; EcommerceApplicationTests unmodified and green. No deviations.
- 2026-11-30: Phase 3 done (T3.1-T3.4), Verify passed: 220 tests, 0 failures, 0 errors; templates/fragments unchanged. No deviations.
- 2026-11-30: Phase 4 done (T4.1-T4.2), Verify passed: 241 tests (220 pre-existing unchanged + 21 new), 0 failures, 0 errors; no pre-existing test file modified.
- 2026-11-30: evidence on 216c7bd: 8 cases PASS (AC1-AC7, AC9), 0 FAIL, 0 BLOCKED; AC8 tests-only. Report: .evidence/login-01-signup/report.md (local, not committed).
- 2026-11-30: prp-validator PASS: all 9 ACs MET; reran 241 tests and clean verify (JDK 21), 0 failures; scope, secrets and series rules OK; non-blocking notes only. Status done.
- 2026-11-30: pushed; draft PR https://github.com/aplintell/ecommerce-app/pull/7 (base feature/login). CI gate: NO_CI (no GitHub Actions workflows in the repo). Screenshots on branch evidence/login-01-signup.
- 2026-11-30: user decision D10 (every slice must have CI): AC10 + Phase 5/T5.1 added after review; status back to in-progress until CI is green.
- 2026-11-30: CI gate GREEN on e71b522: 'Build and test (JDK 21)' passed for push (run 46381093092) and pull_request (run 46381093164); 241 tests, 0 failures on GitHub. AC10 MET. Status done.
