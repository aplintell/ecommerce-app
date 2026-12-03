---
name: auth-02-confirm-account
title: Confirming an emailed link creates the account - per-attempt hashed tokens, GET page plus POST button, no enumeration
type: feature
status: done
target: fullstack
base_branch: main
base_commit: 2ae90978b5112ef9a1b8e083110bac0b57f3bca8
branch: feature/auth-01-account-signup
created: 2026-12-03
confidence: 7            # copy-ready Contracts and APIs checked on the resolved jars; residual risk: UTC handling of DATETIME in hand-written JDBC, and MySQL lock behaviour argued, not tested (H2 only)
series: auth
slice: 02/09
depends_on: auth-01-account-signup
---

# PRP: Confirming an emailed link creates the account - per-attempt hashed tokens, GET page plus POST button, no enumeration

## Goal
Second slice of the `auth` series (`PRPs/auth-roadmap.md` v9). It ships in PR #13 on the same branch as slice 01 (roadmap A19). A pending sign-up attempt becomes an account only when its emailed link is confirmed (roadmap D2, D11). Nothing sends email yet, so in this slice tokens are issued by tests; slice 05's consumer will call the same `issueFor`.

1. **Schema.** `V4__create_user_account.sql` creates `user_account`, with a unique email. `V5__create_confirmation_token.sql` creates `confirmation_token`: one row per issued token, tied to its attempt with `ON DELETE CASCADE`, storing only the SHA-256 hash.
2. **Tokens.** `ConfirmationStore.issueFor(attemptId)` returns a random 43-character URL-safe token.
   - Only its hash is stored.
   - It is valid for 24 h but never beyond its attempt, and it is single use.
   - Issuing invalidates that attempt's older unused tokens (roadmap D4).
3. **Confirm page.** `GET /signup/confirm?token=...` changes nothing. For a usable token it shows the address, `Sign-up requested at <time> UTC` and a `Confirm my email` button; otherwise it shows `This link is invalid or has expired.`.
4. **Confirm action.** `POST /signup/confirm` (CSRF):
   - it claims the token once, and inserts `user_account` with **that attempt's** hash through `JdbcTemplate`;
   - a duplicate key means the account already exists, so nothing is created or changed, and the same page is shown;
   - it retries once on a lock failure, and a second lock failure shows the generic error page;
   - after commit it deletes the address's attempts (and their tokens), best effort;
   - it redirects to `/signup/confirmed`.
5. **Logging.** `logging.level.org.hibernate.orm.jdbc.error=OFF`, after a failing-first proof that this logger writes the email of a duplicate `user_account`.

## User stories
- As a shopper who signed up, I want the link in my email to show which address I am confirming and when I asked, so that I only confirm my own sign-up.
- As a shopper, I want my account to be created only when I press `Confirm my email`, so that a mail scanner opening the link cannot do it for me.
- As a shopper who already has an account, I want an old or extra link to change nothing about my account.
- As the shop owner, I want confirm links to be single use, short lived and stored only as hashes, so that a database leak or an old email cannot be replayed.

## Acceptance criteria
- **AC1 Schema.** Given a fresh application context:
  - `flyway_schema_history` has one successful row each for `version = '4'` (`create user account`) and `version = '5'` (`create confirmation token`);
  - the tables match Contracts "V4" and "V5";
  - a second `user_account` row with the same email gives a `DuplicateKeyException`;
  - a second `confirmation_token` row with the same `token_hash` gives a `DuplicateKeyException`;
  - a token row for a `pending_registration_id` that does not exist gives a `DataIntegrityViolationException`;
  - deleting a `pending_registration` row deletes its token rows;
  - `V1`-`V3` are byte-identical to the branch head `2ae9097`.
- **AC2 Account entity.** `UserAccountRepository.findByEmail` returns a saved account with equal email, hash and `createdAt` (fixed instant `2026-12-03T10:00:00.123456Z`), and `Optional.empty()` for an unknown email. `UserAccount.toString()` is `UserAccount[id=<id>]`.
- **AC3 SQL error logger.** Given two `UserAccount` rows with the same email saved through `UserAccountRepository.saveAndFlush`, then the second save throws `DataIntegrityViolationException`, and the captured log output does not contain the email.
  - The test fails before `logging.level.org.hibernate.orm.jdbc.error=OFF` is added, and passes after it (A4).
  - If it passes without the line, the build stops with `PLAN_DEFECT`.
- **AC4 Token codec.**
  - `TokenCodec.generate(random)` returns 43 characters from `[A-Za-z0-9_-]`, and two calls differ.
  - `isWellFormed` is `true` for such a value. It is `false` for `null`, `""`, 42 characters, 44 characters, and 43 characters containing `+`.
  - `sha256Hex("abc")` is `ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad`.
- **AC5 Issuing.** Given a live attempt, when `issueFor(attemptId)` runs, then:
  - exactly one token row exists with `token_hash = sha256Hex(raw)`, and no column of it contains `raw`;
  - `expires_at - created_at` is exactly `PT24H` when the attempt lives 7 days;
  - when the attempt expires in 2 h, the token's `expires_at` equals the attempt's;
  - issuing again for the same attempt sets `invalidated_at` on the first token only, and a token of another attempt for the same email stays usable (roadmap D4, D11);
  - for a missing or expired attempt it throws `IllegalStateException("Pending registration <id> is not live")` and writes nothing.
- **AC6 GET confirm page.** Given a usable token for `conf-<uuid>@example.com`, when `GET /signup/confirm?token=<raw>`, then:
  - the response is `200`, view `account/confirm`, with the header `Referrer-Policy: no-referrer`;
  - the HTML has exactly one `<title>` `Confirm your email address | Shop` and `<h1>Confirm your email address</h1>`;
  - it contains `<strong>conf-<uuid>@example.com</strong>`, `<p>Sign-up requested at <yyyy-MM-dd HH:mm> UTC</p>` (the attempt's `created_at` in UTC; the test inserts the attempt with a fixed instant, `2026-12-03T10:02:30Z`, so the exact substring is `<p>Sign-up requested at 2026-12-03 10:02 UTC</p>`), `<p class="muted">If you did not sign up at that time, close this page.</p>`, a form posting to `/signup/confirm` with a `_csrf` input, `<input type="hidden" name="token" value="<raw>">` and `<button type="submit" class="button primary">Confirm my email</button>`;
  - afterwards no `user_account` row exists for the email, and the token's `used_at` is still NULL.
- **AC7 Unusable tokens on GET.** When the token is missing, malformed (`abc`), unknown (well-formed but never issued), used, invalidated or expired, then the response is `200` with view `account/confirm-invalid` and `<h1>This link is invalid or has expired.</h1>`. Nothing changes.
- **AC8 POST confirm creates the account from that attempt.** Given two attempts for one email (`Zq9#x123`, then `Other#9876`) and a token issued for the **first** one, when `POST /signup/confirm` runs with `token=<raw>` and CSRF, then:
  - the response is `302` to `/signup/confirmed`, with header `Referrer-Policy: no-referrer`;
  - `user_account` has exactly one row for the email, and its hash `matches("Zq9#x123")` and not `Other#9876`;
  - no `pending_registration` row and no `confirmation_token` row remains for the email.
- **AC9 Existing account.** Given an account already exists for the email with hash `H0`, and a usable token for a new attempt on that email, when the token is POSTed, then:
  - the response is the same `302` to `/signup/confirmed`;
  - the account row is unchanged (same id, `password_hash = H0`, same `created_at`);
  - there is still exactly one row for that email (roadmap D11).
- **AC10 Single use.** When a token that was already confirmed is POSTed again, then the response is `302` to `/signup/confirm/invalid`, and that page shows `<h1>This link is invalid or has expired.</h1>`. Nothing changes.
- **AC11 CSRF.** `POST /signup/confirm` without CSRF gives `403`, no account is created, and the token stays unused.
- **AC12 Pages.**
  - `GET /signup/confirmed` returns `200`, view `account/confirmed`, title `Email confirmed | Shop`, `<h1>Email confirmed</h1>` and `<p>Your email address is confirmed. You can now log in.</p>`.
  - `GET /signup/confirm/invalid` returns `200`, view `account/confirm-invalid`, title `Link not valid | Shop`, `<p>Each link works once, for at most 24 hours. If you have already confirmed your address, you can log in.</p>` and `<p>Otherwise, sign up again to receive a new link.</p>`. The text is static and the same for every cause, so it reveals nothing about the address.
  - None of the three new pages contains `href="/signup`.
- **AC13 Retry and lock failure.** For `ConfirmAccountService` with a mocked store:
  - one `CannotAcquireLockException` followed by a successful claim gives `true`, with the claim called twice;
  - two lock failures propagate the second exception, with cleanup never called.

  End to end, a `ConfirmAccountService` that throws `new CannotAcquireLockException("lock-detail-<uuid>")` makes `POST /signup/confirm` return `503` with view `error/error` and the header `Referrer-Policy: no-referrer`. The captured output then contains exactly one line with `Confirmation failed after retry: CannotAcquireLockException`, and contains neither the token, nor the email, nor `lock-detail-<uuid>` (the exception message).

  The handler is local to `ConfirmController` (A6): `src/main/java/com/example/ecommerce/web/GlobalExceptionHandler.java` is unchanged against `base_commit`, so checkout's lock failures keep their current handling.
- **AC14 Best-effort cleanup.** Given `PendingRegistrationCleanup.cleanUpAttemptsOf` throws `DataAccessResourceFailureException`, when a usable token is POSTed, then:
  - the response is still `302` to `/signup/confirmed`, and the account exists;
  - the attempts are still there;
  - the captured output contains `Cleanup after confirming attempt <id> failed` and does not contain the email.
- **AC15 Sign-up alone creates no account.** After `SignUpService.signUp(email, ...)`, no `user_account` row exists for that email. This replaces slice 01's `noUserAccountTableShouldExist`, which is removed because V4 creates the table.
- **AC16 Privacy.** Nothing logged by the new code contains a raw token, a token hash or an email (security grep step 2). `PendingConfirmation.toString()` and `ConfirmationResult.toString()` omit the email.
- **AC17 Gates.** `.\mvnw.cmd -B -ntp clean verify` passes: 294 baseline tests − 1 removed + 45 new = **338** (floor 331), 0 failures and 0 errors, `You have 0 Checkstyle violations.`, `BugInstance size is 0`, `jacoco.xml` present. No suppression is added; the only new SpotBugs exclusions are the two named entries of A11 (user decision, v3), and `spotbugs-exclude.xml` gains exactly those two `<Match>` blocks.
- **AC18 CI and Sonar.** On PR #13 after this slice's push:
  - `gh pr checks 13` shows all five checks passing;
  - the Sonar quality gate for `pullRequest=13` is `"status":"OK"`;
  - the `TO_REVIEW` hotspot total is 0, or the keys are handed to the user.

## Out of scope
- Sending email and issuing tokens in production code paths (slices 05-06). Here only tests call `issueFor`.
- Login and logout (slice 03). The confirmed page says "You can now log in." because PR #13 ships login too; slice 03 adds the link.
- Purge (07), the `Sign up` link (08), resend (09) (roadmap v10, OD8 closed).
- Any change to `origin/feature/login-01-account-store` or PR #11 (roadmap OD1).

## Decisions and assumptions
- **D1** (user decisions, 2026-12-02/03; roadmap D11, A6) One-click link per attempt with a POST button. GET never changes state. The account takes the confirmed attempt's hash. An existing account is never changed, and the user sees the same confirmed page.
- **D2** (user decision, 2026-12-03; roadmap A19) This slice is built on `feature/auth-01-account-signup` and ships in PR #13. Commits are tagged `[auth 02/09]`.
- **D3** (roadmap D8) RED skeletons: T2.0 and T3.0 create compile-only skeletons per Contracts "RED skeletons". One deliberate refinement of D8: skeleton methods returning `String` return `""`, not `null`, so that the RED tests fail on assertions (`expected size: 43 but was: 0`) instead of erroring with a `NullPointerException` inside test code.
- **A1** (roadmap A6, review F3) The account is inserted with **`JdbcTemplate`**, never through the `EntityManager`.
  - Hibernate marks a transaction rollback-only on a constraint violation, so the commit would fail with `UnexpectedRollbackException` (a 500).
  - `JdbcTemplate`'s `DuplicateKeyException` does not mark the transaction, and H2 and MySQL roll back only the failed statement.
  - `INSERT ... WHERE NOT EXISTS` is not used, because on MySQL its subquery takes shared next-key locks, and two racing confirms deadlock.

  Impact if wrong: AC9 or a concurrent confirm gives a 500.
- **A2** (roadmap A6, review notes R3 and R4) Transaction boundaries. The roadmap describes "re-executing a `TransactionTemplate` from outside". This slice uses the equivalent **`@Transactional` methods on separate beans** (`ConfirmationStore.claimAndCreateAccount`, `PendingRegistrationCleanup.cleanUpAttemptsOf`), called from the **non-transactional** `ConfirmAccountService`.
  - Each call is its own transaction.
  - The retry is a second call after the first transaction has rolled back.
  - The cleanup is a separate call after the confirm transaction has committed.

  This keeps the retry and cleanup logic unit-testable with plain Mockito (AC13). Impact if wrong: none, because the semantics are the same.
- **A3** (assumption) Time in hand-written SQL. Hibernate writes `Instant` as UTC wall-clock time (`application.properties:8-9`). A raw `java.sql.Timestamp` from JDBC would use the JVM's default zone. `ConfirmationStore` therefore binds `LocalDateTime.ofInstant(instant, ZoneOffset.UTC)` and reads `rs.getObject(col, LocalDateTime.class).toInstant(ZoneOffset.UTC)`, so JDBC and JPA rows compare correctly on any JVM zone. Tests insert time values the same way, never with `CURRENT_TIMESTAMP`. Impact if wrong: tokens expire hours early or late on a non-UTC JVM.
- **A4** (assumption; roadmap Gotchas "Hibernate SQL error logger") `logging.level.org.hibernate.orm.jdbc.error=OFF`.
  - The confirm path inserts through `JdbcTemplate`, which that logger never sees.
  - But `UserAccountRepository` is a `JpaRepository`, so any JPA write of a duplicate `user_account` would make Hibernate log the database message at WARN. H2's message contains the email.
  - The line is defence in depth. Its need is proven first, by AC3 failing without it.

  This turns logging down; it does not relax a quality or security gate. Impact if wrong: AC3 passes without the line, which is a `PLAN_DEFECT`.
- **A5** (assumption) The GET page puts the raw token into the hidden form field, which is required for the POST. Every response carrying a token sends `Referrer-Policy: no-referrer`, and Spring Security already sends `Cache-Control: no-cache, no-store`. The token is never logged, never put in a flash attribute and never put in the session. Impact if wrong: a privacy finding.
- **A6** (assumption; **revised in v2**, review R2-1, roadmap A6 v10) A second lock failure is handled by a **controller-local** `@ExceptionHandler(PessimisticLockingFailureException.class)` in `ConfirmController`. It renders `error/error` with status `503` and logs one safe line, `Confirmation failed after retry: <exception class simple name>`, never the message (it may contain SQL).
  - It is not in `GlobalExceptionHandler`: checkout locks products with `PESSIMISTIC_WRITE` (`src/main/java/com/example/ecommerce/catalog/ProductRepository.java:32`), and a global handler would turn those lock failures into a silent 503 too.
  - `ExceptionHandlerExceptionResolver` itself logs nothing by default (no warn log category), so the one line above is the only log.

  Impact if wrong: AC13's output assertion fails.
- **A7** (assumption) Tokens are 32 random bytes from `SecureRandom`, Base64url without padding (43 characters), hashed with SHA-256 as 64 lower-case hex characters. With 256 bits of entropy, an unsalted fast hash is sufficient. Impact if wrong: none.
- **A8** (assumption) The invalid page is reached by redirect after a failed POST (PRG, web-mvc-standards), and rendered directly for a failed GET, which changes nothing. Impact if wrong: none.
- **A9** (A11 of slice 01) Every `mvnw.cmd` call starts with `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12";`.
- **A10** (assumption) No new Maven dependency: `spring-jdbc` and `spring-tx` come with `spring-boot-starter-data-jpa`, and `HexFormat`, `MessageDigest` and `SecureRandom` are JDK classes. Impact if wrong: a `PLAN_DEFECT`.
- **A11** (**user decision, 2026-12-03 (v3)**, after the T2.1 `PLAN_DEFECT`; project rule: "a new exclusion needs a D/A entry") Two SpotBugs exclusions, both justified false positives of the same kind as the existing `CartController.cartService` entry (a Spring-injected singleton collaborator):
  1. `EI_EXPOSE_REP2`, class `com.example.ecommerce.account.ConfirmationStore`, field `jdbc`;
  2. `EI_EXPOSE_REP2`, class `com.example.ecommerce.account.PendingRegistrationCleanup`, field `jdbc`.

  Why it is a false positive: the `JdbcTemplate` is the context's shared singleton, injected by constructor. Sharing that reference is the purpose of dependency injection, and neither class reconfigures it or hands it out. Each entry names one class and one field, never a package or a whole pattern (header rule of `spotbugs-exclude.xml`).

  **`ConfirmationStore` also stores a `Clock`.** It is not flagged: SpotBugs 4.8.6's `MutableClasses` treats the whole `java.time` package as immutable. The measured T2.1 run flagged only `jdbc` (`BugInstance size is 1`, Execution log), and `SignUpService`, `CheckoutService` and `FakePaymentGateway` already store a `Clock` with no entry. So no `Clock` entry is added. If a later run does flag `clock`, that is a `PLAN_DEFECT`, not a third entry added by the builder.

  Impact if wrong: if a reviewer rejects these entries, the alternative is to stop storing `JdbcTemplate` (for example, inject the `JdbcOperations` interface, whose declared methods `query`, `update`, `execute` and `batchUpdate` do not match the A12 heuristic; to be proven by a SpotBugs run before relying on it); that changes the Contracts of two classes and their tests. If an entry matched more than intended, a real exposure in that one field could be hidden; the one-class-one-field form limits this.
- **A12** (assumption, v3; found while checking A11) SpotBugs decides "mutable" from the names of the methods a class itself declares: any method starting with `set`, `add`, `put`, `remove`, `delete`, `insert`, `clear`, `replace`, `write`, `append`, `push`, `pop`, `enqueue`, `dequeue` or `erase` (checked with `javap` on `spotbugs-4.8.6.jar`, `MutableClasses`). The v2 method `PendingRegistrationCleanup.deleteAllFor` starts with `delete`. That would have made `ConfirmAccountService.cleanup` a third `EI_EXPOSE_REP2` finding in Phase 3. The method is therefore renamed to **`cleanUpAttemptsOf(String)`** in the Contracts, tests and ACs, a fix in code rather than a third exclusion. The other collaborators this slice stores pass the heuristic:
  - `ConfirmationStore` (`issueFor`, `findPending`, `claimAndCreateAccount`), held by `ConfirmAccountService.store`;
  - `ConfirmAccountService` (`preview`, `confirm`), held by `ConfirmController`;
  - `UserAccountRepository` (an interface that declares only `findByEmail`; `SignUpService.repository` already shows that inherited `JpaRepository` methods do not count).

  Impact if wrong: Phase 3 or 4 hits another `EI_EXPOSE_REP2`. The builder then stops with `PLAN_DEFECT` and does not add an exclusion on their own.

## Context
### Stack
- As slice 01: Spring Boot 4.1.2, Java 21, Spring Framework 7.0.10 (`spring-jdbc`, `spring-tx`), Spring Security 7.1.2, Hibernate 7.4.13.Final, H2 2.4.240 in MySQL mode, `ddl-auto=validate`.
- The transaction manager is `JpaTransactionManager` (Boot's default with JPA). `JdbcTemplate` joins its transactions.
- The `Clock` bean is `Clock.systemUTC()` (`src/main/java/com/example/ecommerce/config/ClockConfig.java:12-15`).
- Baseline at `2ae9097` (Commands): 294 tests.

### Patterns to follow
- Migrations: `src/main/resources/db/migration/V1__create_schema.sql:1-26` (upper-case keywords, named constraints, `ix_` indexes) and `V3__create_pending_registration.sql`.
- Entity: `src/main/java/com/example/ecommerce/account/PendingRegistration.java` (fields, protected constructor, `toString` without the email).
- Service with logger and fixed messages: `src/main/java/com/example/ecommerce/account/SignUpService.java`.
- Controller: `src/main/java/com/example/ecommerce/account/AccountController.java:38-88`.
- Templates: `src/main/resources/templates/account/check-email.html:1-16`, `signup.html`.
- Error view model (copied into the controller-local handler, file not changed): `src/main/java/com/example/ecommerce/web/GlobalExceptionHandler.java:33-38`.
- Tests:
  - Flyway history: `src/test/java/com/example/ecommerce/account/PendingRegistrationSchemaTest.java:73-79`;
  - MockMvc and constants: `AccountControllerTest.java:42-60`;
  - output capture: `SignUpSecurityTest.java:36-72`;
  - Mockito strict stubs: `SignUpServiceTest.java`.

### Contracts

**V4** - CREATE `src/main/resources/db/migration/V4__create_user_account.sql` (exact, LF, trailing newline):
```sql
CREATE TABLE user_account (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  email VARCHAR(254) NOT NULL,
  password_hash VARCHAR(255) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT uk_user_account_email UNIQUE (email)
);
```

**V5** - CREATE `src/main/resources/db/migration/V5__create_confirmation_token.sql`:
```sql
CREATE TABLE confirmation_token (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  pending_registration_id BIGINT NOT NULL,
  token_hash CHAR(64) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  used_at DATETIME(6),
  invalidated_at DATETIME(6),
  CONSTRAINT uk_confirmation_token_hash UNIQUE (token_hash),
  CONSTRAINT fk_confirmation_token_registration FOREIGN KEY (pending_registration_id)
    REFERENCES pending_registration(id) ON DELETE CASCADE
);
CREATE INDEX ix_confirmation_token_registration ON confirmation_token(pending_registration_id);
```
The token row stores no email; the email comes from the attempt.

**`application.properties`** - MODIFY: append after line 20 (exact):
```properties
# auth-02 A4: Hibernate logs a failed statement's database message at WARN; for a duplicate user_account that message
# contains the email. SQL failures still surface as exceptions.
logging.level.org.hibernate.orm.jdbc.error=OFF
```

**`UserAccount`** - `src/main/java/com/example/ecommerce/account/UserAccount.java`:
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
 * A confirmed shopper account. Rows are created only by confirming an emailed link (auth slice 02).
 */
@Entity
@Table(name = "user_account")
public class UserAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "email", length = 254, nullable = false)
    private String email;

    @Column(name = "password_hash", length = 255, nullable = false)
    private String passwordHash;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected UserAccount() {
        // for JPA
    }

    public UserAccount(String email, String passwordHash, Instant createdAt) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.createdAt = createdAt;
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

    /** Never contains the email or the password hash. */
    @Override
    public String toString() {
        return "UserAccount[id=" + id + "]";
    }
}
```

**`UserAccountRepository`** - `src/main/java/com/example/ecommerce/account/UserAccountRepository.java`:
```java
package com.example.ecommerce.account;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {

    Optional<UserAccount> findByEmail(String email);
}
```

**`TokenCodec`** - `src/main/java/com/example/ecommerce/account/TokenCodec.java`:
```java
package com.example.ecommerce.account;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * Confirmation tokens: 32 random bytes as 43 URL-safe characters; only their SHA-256 hash is ever stored.
 */
public final class TokenCodec {

    private static final int TOKEN_BYTES = 32;
    private static final Pattern WELL_FORMED = Pattern.compile("[A-Za-z0-9_-]{43}");

    private TokenCodec() {
    }

    public static String generate(SecureRandom random) {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static boolean isWellFormed(String raw) {
        return raw != null && WELL_FORMED.matcher(raw).matches();
    }

    /** Lower-case hex SHA-256 of the token's ASCII bytes. */
    public static String sha256Hex(String raw) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(raw.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
```

**`PendingConfirmation`** - `src/main/java/com/example/ecommerce/account/PendingConfirmation.java`:
```java
package com.example.ecommerce.account;

import java.time.Instant;

/** What the confirm page shows for a usable token. {@link #toString()} omits the email. */
public record PendingConfirmation(String email, Instant requestedAt) {

    @Override
    public String toString() {
        return "PendingConfirmation[requestedAt=" + requestedAt + "]";
    }
}
```

**`ConfirmationResult`** - `src/main/java/com/example/ecommerce/account/ConfirmationResult.java`:
```java
package com.example.ecommerce.account;

/** A claimed token: its attempt, its email and whether an account was created. {@link #toString()} omits the email. */
public record ConfirmationResult(long attemptId, String email, boolean created) {

    @Override
    public String toString() {
        return "ConfirmationResult[attemptId=" + attemptId + ", created=" + created + "]";
    }
}
```

**`ConfirmationStore`** - `src/main/java/com/example/ecommerce/account/ConfirmationStore.java`:
```java
package com.example.ecommerce.account;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Confirmation tokens and account creation in plain JDBC (auth-02 A1). Times are bound and read as UTC
 * {@link LocalDateTime}, the same wall-clock values Hibernate writes for {@link Instant} (A3).
 */
@Component
public class ConfirmationStore {

    static final Duration TOKEN_LIFETIME = Duration.ofHours(24);

    private static final String ATTEMPT_OF_TOKEN = "SELECT p.id, p.email, p.password_hash FROM confirmation_token t "
            + "JOIN pending_registration p ON p.id = t.pending_registration_id WHERE t.token_hash = ?";

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public ConfirmationStore(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Issues a new token for a live attempt and returns the raw token, which is stored only as its SHA-256 hash.
     * The attempt's older unused tokens are invalidated; other attempts' tokens are untouched.
     *
     * @throws IllegalStateException if the attempt does not exist or has expired (message holds only the id)
     */
    @Transactional
    public String issueFor(long pendingRegistrationId) {
        Instant now = Instant.now(clock);
        List<LocalDateTime> attemptExpiry = jdbc.queryForList(
                "SELECT expires_at FROM pending_registration WHERE id = ? AND expires_at > ?",
                LocalDateTime.class, pendingRegistrationId, utc(now));
        if (attemptExpiry.isEmpty()) {
            throw new IllegalStateException("Pending registration " + pendingRegistrationId + " is not live");
        }
        Instant attemptExpiresAt = instant(attemptExpiry.get(0));
        Instant tokenExpiresAt = now.plus(TOKEN_LIFETIME);
        Instant expiresAt = tokenExpiresAt.isBefore(attemptExpiresAt) ? tokenExpiresAt : attemptExpiresAt;
        jdbc.update("UPDATE confirmation_token SET invalidated_at = ? WHERE pending_registration_id = ? "
                + "AND used_at IS NULL AND invalidated_at IS NULL", utc(now), pendingRegistrationId);
        String raw = TokenCodec.generate(random);
        jdbc.update("INSERT INTO confirmation_token (pending_registration_id, token_hash, created_at, expires_at) "
                + "VALUES (?, ?, ?, ?)", pendingRegistrationId, TokenCodec.sha256Hex(raw), utc(now), utc(expiresAt));
        return raw;
    }

    /** The email and attempt time for a usable token (not used, not invalidated, not expired). */
    @Transactional(readOnly = true)
    public Optional<PendingConfirmation> findPending(String tokenHash) {
        return jdbc.query("SELECT p.email, p.created_at FROM confirmation_token t "
                        + "JOIN pending_registration p ON p.id = t.pending_registration_id "
                        + "WHERE t.token_hash = ? AND t.used_at IS NULL AND t.invalidated_at IS NULL AND t.expires_at > ?",
                (rs, rowNum) -> new PendingConfirmation(rs.getString("email"),
                        instant(rs.getObject("created_at", LocalDateTime.class))),
                tokenHash, utc(Instant.now(clock))).stream().findFirst();
    }

    /**
     * Claims a usable token (single use) and inserts the account with that attempt's hash. A duplicate key means the
     * account already exists: nothing is created or changed. Empty if the token was not usable.
     */
    @Transactional
    public Optional<ConfirmationResult> claimAndCreateAccount(String tokenHash) {
        LocalDateTime now = utc(Instant.now(clock));
        int claimed = jdbc.update("UPDATE confirmation_token SET used_at = ? WHERE token_hash = ? "
                + "AND used_at IS NULL AND invalidated_at IS NULL AND expires_at > ?", now, tokenHash, now);
        if (claimed == 0) {
            return Optional.empty();
        }
        Attempt attempt = jdbc.queryForObject(ATTEMPT_OF_TOKEN, (rs, rowNum) -> new Attempt(
                rs.getLong("id"), rs.getString("email"), rs.getString("password_hash")), tokenHash);
        boolean created;
        try {
            jdbc.update("INSERT INTO user_account (email, password_hash, created_at) VALUES (?, ?, ?)",
                    attempt.email(), attempt.passwordHash(), now);
            created = true;
        } catch (DuplicateKeyException alreadyExists) {
            // The account exists (earlier or concurrent confirm): it is never changed (roadmap D11).
            created = false;
        }
        return Optional.of(new ConfirmationResult(attempt.id(), attempt.email(), created));
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant instant(LocalDateTime utcDateTime) {
        return utcDateTime.toInstant(ZoneOffset.UTC);
    }

    private record Attempt(long id, String email, String passwordHash) {

        @Override
        public String toString() {
            return "Attempt[id=" + id + "]";
        }
    }
}
```
`queryForObject` cannot return null here: the claimed token row and its attempt exist in the same transaction, and the FK cascade cannot remove them mid-transaction.

**`PendingRegistrationCleanup`** - `src/main/java/com/example/ecommerce/account/PendingRegistrationCleanup.java`:
```java
package com.example.ecommerce.account;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Removes every pending attempt of an address; their tokens go with them (ON DELETE CASCADE). */
@Component
public class PendingRegistrationCleanup {

    private final JdbcTemplate jdbc;

    public PendingRegistrationCleanup(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public int cleanUpAttemptsOf(String normalisedEmail) {
        return jdbc.update("DELETE FROM pending_registration WHERE email = ?", normalisedEmail);
    }
}
```
The method name must not start with a SpotBugs "setter-like" prefix such as `delete` or `remove` (A12).

**`spotbugs-exclude.xml`** - MODIFY `spotbugs-exclude.xml` (repo root; A11). Insert each block after line 55 (the end of the `OrderService` / `placedOrders` `<Match>`) and before the `OrderItem` comment, with one blank line before each block, in this order. The comment style matches the existing entries (`spotbugs-exclude.xml:8`).

Entry 1, added in **T2.1**:
```xml

    <!-- Spring-injected singleton JdbcTemplate; sharing the reference is the point of DI (auth-02 A11) -->
    <Match>
        <Bug pattern="EI_EXPOSE_REP2"/>
        <Class name="com.example.ecommerce.account.ConfirmationStore"/>
        <Field name="jdbc"/>
    </Match>
```

Entry 2, added in **T3.1**, directly after entry 1:
```xml

    <!-- Spring-injected singleton JdbcTemplate; sharing the reference is the point of DI (auth-02 A11) -->
    <Match>
        <Bug pattern="EI_EXPOSE_REP2"/>
        <Class name="com.example.ecommerce.account.PendingRegistrationCleanup"/>
        <Field name="jdbc"/>
    </Match>
```
Nothing else in the file changes: the header, the 8 existing entries and their order stay as they are.

**`ConfirmAccountService`** - `src/main/java/com/example/ecommerce/account/ConfirmAccountService.java`:
```java
package com.example.ecommerce.account;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;

/**
 * Confirms a token. Deliberately not transactional: the claim and the cleanup each run in their own transaction
 * (auth-02 A2), and a lock failure is retried once from outside the failed transaction.
 */
@Service
public class ConfirmAccountService {

    private static final Logger log = LoggerFactory.getLogger(ConfirmAccountService.class);

    private final ConfirmationStore store;
    private final PendingRegistrationCleanup cleanup;

    public ConfirmAccountService(ConfirmationStore store, PendingRegistrationCleanup cleanup) {
        this.store = store;
        this.cleanup = cleanup;
    }

    /** The address and attempt time for a usable token; empty for anything else. Changes nothing. */
    public Optional<PendingConfirmation> preview(String rawToken) {
        if (!TokenCodec.isWellFormed(rawToken)) {
            return Optional.empty();
        }
        return store.findPending(TokenCodec.sha256Hex(rawToken));
    }

    /**
     * True if the token was usable: the account was created, or already existed and was left unchanged.
     *
     * @throws PessimisticLockingFailureException if the claim hits a lock failure twice
     */
    public boolean confirm(String rawToken) {
        if (!TokenCodec.isWellFormed(rawToken)) {
            return false;
        }
        Optional<ConfirmationResult> result = claimWithOneRetry(TokenCodec.sha256Hex(rawToken));
        result.ifPresent(this::cleanUp);
        return result.isPresent();
    }

    private Optional<ConfirmationResult> claimWithOneRetry(String tokenHash) {
        try {
            return store.claimAndCreateAccount(tokenHash);
        } catch (PessimisticLockingFailureException firstFailure) {
            log.info("Confirmation hit a lock failure; retrying once");
            return store.claimAndCreateAccount(tokenHash);
        }
    }

    /** Best effort (roadmap A6): a failure is logged by attempt id only and never changes the response. */
    private void cleanUp(ConfirmationResult result) {
        try {
            int removed = cleanup.cleanUpAttemptsOf(result.email());
            log.info("Attempt {} confirmed ({}); {} pending attempts removed", result.attemptId(),
                    result.created() ? "account created" : "account already existed", removed);
        } catch (RuntimeException e) {
            log.warn("Cleanup after confirming attempt {} failed; the purge removes the rows", result.attemptId());
        }
    }
}
```

**`ConfirmController`** - `src/main/java/com/example/ecommerce/account/ConfirmController.java`:
```java
package com.example.ecommerce.account;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;

import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

@Controller
public class ConfirmController {

    static final String CONFIRM_VIEW = "account/confirm";
    static final String INVALID_VIEW = "account/confirm-invalid";
    static final String CONFIRMED_VIEW = "account/confirmed";

    private static final Logger log = LoggerFactory.getLogger(ConfirmController.class);
    private static final String REFERRER_POLICY = "Referrer-Policy";
    private static final String NO_REFERRER = "no-referrer";
    private static final DateTimeFormatter REQUESTED_AT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'", Locale.ROOT).withZone(ZoneOffset.UTC);

    private final ConfirmAccountService confirmAccountService;

    public ConfirmController(ConfirmAccountService confirmAccountService) {
        this.confirmAccountService = confirmAccountService;
    }

    /** Shows what would be confirmed; never changes state (a mail scanner may open this link). */
    @GetMapping("/signup/confirm")
    public String confirmPage(@RequestParam(name = "token", required = false) String token, Model model,
            HttpServletResponse response) {
        response.setHeader(REFERRER_POLICY, NO_REFERRER);
        Optional<PendingConfirmation> pending = confirmAccountService.preview(token);
        if (pending.isEmpty()) {
            return INVALID_VIEW;
        }
        model.addAttribute("email", pending.get().email());
        model.addAttribute("requestedAt", REQUESTED_AT.format(pending.get().requestedAt()));
        model.addAttribute("token", token);
        return CONFIRM_VIEW;
    }

    @PostMapping("/signup/confirm")
    public String confirm(@RequestParam(name = "token", required = false) String token, HttpServletResponse response) {
        response.setHeader(REFERRER_POLICY, NO_REFERRER);
        return confirmAccountService.confirm(token) ? "redirect:/signup/confirmed" : "redirect:/signup/confirm/invalid";
    }

    @GetMapping("/signup/confirm/invalid")
    public String invalid() {
        return INVALID_VIEW;
    }

    @GetMapping("/signup/confirmed")
    public String confirmed() {
        return CONFIRMED_VIEW;
    }

    /**
     * A lock failure that survived the one retry (roadmap A6, auth-02 A6). Local to this controller on purpose: a global
     * handler would also catch checkout's PESSIMISTIC_WRITE lock failures. Logs the exception class only, never its
     * message (it may contain SQL).
     */
    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ModelAndView lockFailure(PessimisticLockingFailureException ex, HttpServletResponse response) {
        response.setHeader(REFERRER_POLICY, NO_REFERRER);
        log.warn("Confirmation failed after retry: {}", ex.getClass().getSimpleName());
        ModelAndView mav = new ModelAndView("error/error");
        mav.setStatus(HttpStatus.SERVICE_UNAVAILABLE);
        mav.addObject("status", HttpStatus.SERVICE_UNAVAILABLE.value());
        return mav;
    }
}
```
The error view's model matches `GlobalExceptionHandler.view` (`src/main/java/com/example/ecommerce/web/GlobalExceptionHandler.java:33-38`), which is **not** changed by this slice.

**`templates/account/confirm.html`** - CREATE (exact):
```html
<!DOCTYPE html>
<html lang="en" xmlns:th="http://www.thymeleaf.org">
<head th:replace="~{fragments/layout :: head('Confirm your email address')}"></head>
<body>
<header th:replace="~{fragments/layout :: header}"></header>
<main class="container">
    <div th:replace="~{fragments/layout :: flash}"></div>

    <h1>Confirm your email address</h1>
    <p>Email address: <strong th:text="${email}">email</strong></p>
    <p th:text="'Sign-up requested at ' + ${requestedAt}">Sign-up requested at time</p>
    <p class="muted">If you did not sign up at that time, close this page.</p>

    <form class="account-form" th:action="@{/signup/confirm}" method="post">
        <input type="hidden" name="token" th:value="${token}">
        <button type="submit" class="button primary">Confirm my email</button>
    </form>
</main>
<footer th:replace="~{fragments/layout :: footer}"></footer>
</body>
</html>
```

**`templates/account/confirm-invalid.html`** - CREATE (exact):
```html
<!DOCTYPE html>
<html lang="en" xmlns:th="http://www.thymeleaf.org">
<head th:replace="~{fragments/layout :: head('Link not valid')}"></head>
<body>
<header th:replace="~{fragments/layout :: header}"></header>
<main class="container">
    <div th:replace="~{fragments/layout :: flash}"></div>

    <h1>This link is invalid or has expired.</h1>
    <p>Each link works once, for at most 24 hours. If you have already confirmed your address, you can log in.</p>
    <p>Otherwise, sign up again to receive a new link.</p>

    <a class="button" th:href="@{/products}">Continue shopping</a>
</main>
<footer th:replace="~{fragments/layout :: footer}"></footer>
</body>
</html>
```

**`templates/account/confirmed.html`** - CREATE (exact):
```html
<!DOCTYPE html>
<html lang="en" xmlns:th="http://www.thymeleaf.org">
<head th:replace="~{fragments/layout :: head('Email confirmed')}"></head>
<body>
<header th:replace="~{fragments/layout :: header}"></header>
<main class="container">
    <div th:replace="~{fragments/layout :: flash}"></div>

    <h1>Email confirmed</h1>
    <p>Your email address is confirmed. You can now log in.</p>

    <a class="button" th:href="@{/products}">Continue shopping</a>
</main>
<footer th:replace="~{fragments/layout :: footer}"></footer>
</body>
</html>
```

**DELETE from `src/test/java/com/example/ecommerce/account/PendingRegistrationSchemaTest.java`** (T1.1, an explicit change to an existing test, testing-standards): remove the method `noUserAccountTableShouldExist` (lines 64-71). Its intent ("sign-up creates no account") moves to AC15. Nothing else in the file changes.

**RED skeletons (D3).** These keep the Contracts' package, javadoc, annotations, fields and signatures:
- **`TokenCodec`**: `generate` returns `""`, `isWellFormed` returns `false`, `sha256Hex` returns `""`.
- **`ConfirmationStore`**: `issueFor` returns `""`, `findPending` returns `Optional.empty()`, `claimAndCreateAccount` returns `Optional.empty()`. No `ATTEMPT_OF_TOKEN`, no `Attempt`, no helpers.
- **`PendingConfirmation`** and **`ConfirmationResult`**: created final in T2.0, since records have no logic.
- **`PendingRegistrationCleanup`**: `cleanUpAttemptsOf` returns `0`.
- **`ConfirmAccountService`**: `preview` returns `Optional.empty()`, `confirm` returns `false`. No logger.

**Test classes** (package `com.example.ecommerce.account`, package-private, AssertJ, Given/When/Then; secrets named `GOOD_SECRET`-style, never `*PASSWORD*`). Every time value is bound as UTC `LocalDateTime` (A3). Shared test helper, defined privately in each class that needs it:

```java
// inserts a pending attempt directly; returns its id
private long insertAttempt(String email, String hash, Instant createdAt, Instant expiresAt) {
    KeyHolder keys = new GeneratedKeyHolder();
    jdbc.update(con -> {
        PreparedStatement ps = con.prepareStatement("INSERT INTO pending_registration "
                + "(email, password_hash, created_at, expires_at) VALUES (?, ?, ?, ?)", new String[] {"id"});
        ps.setString(1, email);
        ps.setString(2, hash);
        ps.setObject(3, LocalDateTime.ofInstant(createdAt, ZoneOffset.UTC));
        ps.setObject(4, LocalDateTime.ofInstant(expiresAt, ZoneOffset.UTC));
        return ps;
    }, keys);
    return keys.getKey().longValue();
}
```

1. **`ConfirmationSchemaTest`** (T1.0, `@SpringBootTest`, `JdbcTemplate`, 4 tests). Each first asserts that V4 and V5 were applied (`flyway_schema_history`, the descriptions of AC1). Covers AC1.
   - `userAccountEmailShouldBeUnique`;
   - `tokenHashShouldBeUnique`;
   - `tokenShouldRequireAnExistingAttempt`;
   - `deletingAnAttemptShouldDeleteItsTokens`.
2. **`UserAccountRepositoryTest`** (T1.2, `@SpringBootTest @ExtendWith(OutputCaptureExtension.class)`, not `@DataJpaTest`, so that `saveAndFlush` commits; 4 tests). Covers AC2 and AC3.
   - `savedAccountShouldBeFoundByEmail`;
   - `unknownEmailShouldGiveEmpty`;
   - `toStringShouldHideEmailAndHash`;
   - `duplicateThroughJpaShouldNotLogTheEmail(CapturedOutput output)`: save `dup-<uuid>@example.com` twice; the second `saveAndFlush` throws `DataIntegrityViolationException`; `output.getAll()` does not contain the uuid.
3. **`TokenCodecTest`** (T2.0, plain JUnit, 9 executions). Covers AC4.
   - `generateShouldGive43UrlSafeCharacters`;
   - `generateShouldGiveDifferentTokens`;
   - `@ParameterizedTest isWellFormedShouldAcceptOnlyThe43CharacterAlphabet` (6 cases: one valid token `"A".repeat(42) + "_"` → true, and `null`, `""`, 42 characters, 44 characters, `"+".repeat(43)` → false; `null` comes from an explicit `@NullSource` method);
   - `sha256HexShouldMatchTheKnownVector`.
4. **`ConfirmationStoreTest`** (T2.0, `@SpringBootTest`, real `ConfirmationStore`, `JdbcTemplate`, `PasswordEncoder`; a uuid email per test; 9 tests). Covers AC5, AC8, AC9 and AC10 at the store level.
   - `issueForShouldStoreOnlyTheHashForTwentyFourHours`;
   - `issueForShouldNotOutliveTheAttempt`;
   - `issueForShouldInvalidateOnlyThatAttemptsOlderTokens`;
   - `issueForShouldRejectAnAttemptThatIsNotLive` (a missing id and an expired attempt, with the message `Pending registration <id> is not live`, and the token count unchanged);
   - `findPendingShouldReturnTheEmailAndAttemptTime`;
   - `findPendingShouldIgnoreUsedInvalidatedAndExpiredTokens` (issue three tokens for three attempts; **first assert that `findPending` returns a value for each**, so the test cannot pass against the skeleton; then set `used_at`, `invalidated_at` and a past `expires_at` by direct `UPDATE`, one per token, and assert all three are empty);
   - `claimShouldCreateTheAccountFromThatAttemptsHash`;
   - `claimShouldBeSingleUse`;
   - `claimForAnExistingAccountShouldCreateNothing` (pre-insert the account with hash `H0`; the result is `created == false`; the row is unchanged).
5. **`ConfirmAccountServiceTest`** (T3.0, `@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})`, `@Mock ConfirmationStore store`, `@Mock PendingRegistrationCleanup cleanup`, 7 tests). Covers AC13, AC14 and AC16.
   - `previewShouldNotTouchTheStoreForAMalformedToken`;
   - `confirmShouldNotTouchTheStoreForAMalformedToken`;
   - `confirmShouldBeFalseWhenTheClaimIsEmpty` (no stub, see Gotchas; the claim is verified once with the token's hash; cleanup never called; result `false`);
   - `confirmShouldCleanUpAfterTheClaim` (`InOrder`: claim, then `cleanUpAttemptsOf(email)`);
   - `confirmShouldRetryOnceAfterALockFailure` (`thenThrow(new CannotAcquireLockException("lock")).thenReturn(Optional.of(result))`; claim called twice; result `true`);
   - `confirmShouldPropagateASecondLockFailure` (cleanup never called);
   - `confirmShouldSucceedWhenCleanupFails(CapturedOutput output)` (cleanup throws `DataAccessResourceFailureException`; result `true`; the output contains `Cleanup after confirming attempt 7 failed` and not the email).
6. **`ConfirmControllerTest`** (T4.0, `@SpringBootTest @AutoConfigureMockMvc`, with `SignUpService`, `PendingRegistrationRepository`, `ConfirmationStore`, `JdbcTemplate`, `PasswordEncoder`; every POST `.with(csrf())` unless stated; **10 executions**). Tokens are issued with `signUpService.signUp(...)`, then `repository.findByEmailOrderByIdAsc(email)`, then `store.issueFor(id)`, except in the AC6 test.
   - `getWithAUsableTokenShouldShowTheAddressTimeAndButtonAndChangeNothing` (AC6; the attempt is inserted with the shared `insertAttempt` helper, `createdAt = 2026-12-03T10:02:30Z` and `expiresAt = Instant.now().plus(Duration.ofDays(7))`, then `store.issueFor(id)`, so the page must contain exactly `<p>Sign-up requested at 2026-12-03 10:02 UTC</p>`);
   - `@ParameterizedTest getWithAnUnusableTokenShouldShowTheInvalidPage` (AC7: missing, `abc`, unknown well-formed; 3);
   - `postShouldCreateTheAccountFromThatAttemptAndRemoveAllAttempts` (AC8);
   - `postForAnAddressThatHasAnAccountShouldCreateNothing` (AC9);
   - `postingAUsedTokenShouldRedirectToTheInvalidPage` (AC10, and then a GET with the same token shows the invalid page);
   - `postWithoutCsrfShouldBeForbiddenAndCreateNothing` (AC11);
   - `confirmedAndInvalidPagesShouldShowTheirText` (AC12);
   - `signUpAloneShouldCreateNoAccount` (AC15).
7. **`ConfirmLockFailureTest`** (T4.0, `@SpringBootTest @AutoConfigureMockMvc @ExtendWith(OutputCaptureExtension.class)`, `@MockitoBean ConfirmAccountService`, 1 test). `secondLockFailureShouldShowTheGenericErrorPage`: `confirm(any())` throws `new CannotAcquireLockException("lock-detail-" + uuid)`. The POST with a well-formed token returns `503` with view `error/error` and `Referrer-Policy: no-referrer`. The output contains `Confirmation failed after retry: CannotAcquireLockException` exactly once (`StringUtils.countOccurrencesOf`), and contains neither the token, nor the email used, nor `lock-detail-<uuid>`. Covers AC13.
8. **`ConfirmCleanupFailureTest`** (T4.0, `@SpringBootTest @AutoConfigureMockMvc @ExtendWith(OutputCaptureExtension.class)`, `@MockitoBean PendingRegistrationCleanup`, 1 test). `failingCleanupShouldStillConfirm`: `cleanUpAttemptsOf` throws `DataAccessResourceFailureException`; the rest is AC14. Covers AC14.

Expected: 4 + 4 + 9 + 9 + 7 + 10 + 1 + 1 = 45 new, 1 removed: **338** in total (294 − 1 + 45).

### Gotchas
- **UTC (A3).** Never bind `Timestamp.from(instant)` or use `CURRENT_TIMESTAMP` in this slice's SQL or tests. A non-UTC developer machine would shift times by its offset.
- **`@SpringBootTest` contexts are shared and not rolled back.** Use unique emails, and never count whole tables.
- **The two `@MockitoBean` classes** each start their own context (about 3 s each). That is expected.
- **`queryForList(sql, LocalDateTime.class, ...)`** works because Spring's `SingleColumnRowMapper` reads JSR-310 types with `rs.getObject(i, type)`.
- **Hibernate `validate`.** `confirmation_token` has no entity, so `ddl-auto=validate` ignores it; `user_account` must match `UserAccount` exactly.
- **RED for T4.0.** There is no handler yet: `GET /signup/confirm` gives 404, and the POST gives 404 or 405. That is an assertion failure on the status. The two `@MockitoBean` tests compile because `ConfirmAccountService` and `PendingRegistrationCleanup` exist since T3.1. Two tests pass already and are recorded as guards, not RED: `postWithoutCsrfShouldBeForbiddenAndCreateNothing` (the CSRF filter answers 403 before any handler) and `signUpAloneShouldCreateNoAccount` (slice 01 behaviour).
- **Strict stubs and RED (T3.0).** `confirmShouldBeFalseWhenTheClaimIsEmpty` must **not** stub the claim: a Mockito mock already returns `Optional.empty()` for an `Optional` method, and an unused stub against the skeleton would fail with `UnnecessaryStubbingException` instead of an assertion. It verifies `store.claimAndCreateAccount(TokenCodec.sha256Hex(raw))` was called once and `verifyNoInteractions(cleanup)`.
- **Mockito strict stubs.** Every stub must be used after GREEN.
- **Sonar S2068.** No `*PASSWORD*` constant holds a string.
- **JDK (A9).** Every `mvnw.cmd` call needs the JDK 21 prefix.

## Commands
Every row runs in its own PowerShell call with `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12";` first (A9).

| Purpose | Command | Baseline |
|---|---|---|
| build + all gates | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp clean verify` | `Tests run: 294, Failures: 0, Errors: 0, Skipped: 0`, `You have 0 Checkstyle violations.`, `BugInstance size is 0`, `BUILD SUCCESS` (50.8 s, measured 2026-12-03 on `2ae9097`) |
| static | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp compile checkstyle:check spotbugs:check` | passes on `2ae9097` (part of the build above) |
| focused Phase 1 | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=ConfirmationSchemaTest,UserAccountRepositoryTest,PendingRegistrationSchemaTest,EcommerceApplicationTests"` | `PendingRegistrationSchemaTest` 4/4 and `EcommerceApplicationTests` 3/3 on `2ae9097` |
| AC3 proof | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=UserAccountRepositoryTest#duplicateThroughJpaShouldNotLogTheEmail"` | new |
| focused Phase 2 | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=TokenCodecTest,ConfirmationStoreTest"` | new |
| focused Phase 3 | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=ConfirmAccountServiceTest"` | new |
| focused Phase 4 | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=ConfirmControllerTest,ConfirmLockFailureTest,ConfirmCleanupFailureTest,Template*,Rendered*"` | `Template*` and `Rendered*` pass on `2ae9097` |
| migrations untouched | Git Bash: `git diff --exit-code 2ae9097 -- src/main/resources/db/migration/V1__create_schema.sql src/main/resources/db/migration/V2__seed_catalog.sql src/main/resources/db/migration/V3__create_pending_registration.sql` | exit 0 |
| global handler untouched | Git Bash: `git diff --exit-code 2ae9097 -- src/main/java/com/example/ecommerce/web/GlobalExceptionHandler.java` | exit 0 (AC13, A6) |
| security grep | the six checklist commands of `.claude/skills/security-privacy-standards/SKILL.md`, then the account log check below | slice 01: 3 pre-existing explained hits; account log check empty |
| coverage | after `clean verify`: `Select-String -Path target\site\jacoco\jacoco.csv -Pattern ',com\.example\.ecommerce\.account,'` | each new class at or above 80% of lines |
| PR checks | `gh pr checks 13 --watch` | green at `2ae9097` |
| Sonar (read-only) | `curl.exe -s "https://sonarcloud.io/api/qualitygates/project_status?projectKey=aplintell_ecommerce-app&pullRequest=13"` and `curl.exe -s "https://sonarcloud.io/api/hotspots/search?projectKey=aplintell_ecommerce-app&pullRequest=13&status=TO_REVIEW"` | OK at `2ae9097` |

**Account log check** (PowerShell; several `-Pattern` values, no `|` in a table):
```powershell
Get-ChildItem src\main\java\com\example\ecommerce\account -Filter *.java | Select-String -CaseSensitive:$false -Pattern 'log\.\w+\(.*email\(\)', 'log\.\w+\(.*token', 'log\.\w+\(.*password', 'log\.\w+\(.*hash'
```
Expected: no output.

## Run the app
End-to-end runtime evidence is **not possible in this slice**: no production code issues a token until slice 05, and nothing sends email until slice 06 (roadmap A9). The rendered pages are proven by MockMvc (AC6-AC12). The full browser path, including these pages at desktop and 375 px, is slice 06's runtime evidence. T5.1 still starts the app once to check that it boots with V4 and V5 and that `GET /signup/confirm?token=abc` shows the invalid page.

## Phases

### Phase 1: Schema, account entity and the SQL error logger
**Agent:** `qa-tester` (T1.0, T1.2), `fullstack-dev` (T1.1, T1.3)
**Depends on:** branch head `2ae9097`
**Red:**
- T1.0: the 4 `ConfirmationSchemaTest` tests fail in the V4/V5 history assertion with `expected: 1 but was: 0`.
- T1.2 (after T1.1, before T1.3): `duplicateThroughJpaShouldNotLogTheEmail` fails on `doesNotContain` (the AC3 proof). The other three `UserAccountRepositoryTest` tests pass at once, because T1.1 already created the entity from Contracts (an entity skeleton would break `ddl-auto=validate`); they are recorded as guards, not RED.

**Verify** (each in its own call, A9):
1. Focused Phase 1 → `Tests run: 14, Failures: 0, Errors: 0`. That is 4 + 4 + 3 (`PendingRegistrationSchemaTest` after the removal) + 3.
2. The Execution log holds the AC3 proof: a failing run, then a passing one.
3. Static → 0 Checkstyle violations, `BugInstance size is 0`.
4. Commit `feat(account): user_account and confirmation_token tables, account entity [auth 02/09]`.

- [x] **T1.0** TEST CREATE `src/test/java/com/example/ecommerce/account/ConfirmationSchemaTest.java` per "Test classes" 1. Run focused Phase 1 and record the RED. Pattern: `PendingRegistrationSchemaTest.java:73-79`. Covers: AC1
- [x] **T1.1** CREATE `V4__create_user_account.sql`, `V5__create_confirmation_token.sql`, `UserAccount.java` and `UserAccountRepository.java` exactly per Contracts. DELETE the `noUserAccountTableShouldExist` method from `PendingRegistrationSchemaTest.java` (lines 64-71) per Contracts (assigned to `fullstack-dev` because the table that broke it lands in this task; record it in the Execution log). Pattern: `V3__create_pending_registration.sql`, `PendingRegistration.java`. Covers: AC1, AC2, AC15
- [x] **T1.2** TEST CREATE `src/test/java/com/example/ecommerce/account/UserAccountRepositoryTest.java` per "Test classes" 2. Run the AC3 proof command **before** T1.3. Expected: it fails on `output.getAll()` ... `doesNotContain`. Record the failure line. If it passes, stop with `PLAN_DEFECT` (A4). Covers: AC2, AC3
- [x] **T1.3** MODIFY `src/main/resources/application.properties`: append the three lines of Contracts "application.properties". Re-run the AC3 proof → 1/1. If it still fails, the email comes from another logger: stop with `PLAN_DEFECT` and quote the captured line's logger name (do not add other logging levels on your own). Covers: AC3

### Phase 2: Token codec and confirmation store
**Agent:** `qa-tester` (T2.0), `fullstack-dev` (T2.1)
**Depends on:** Phase 1
**Red:** T2.0. No compile errors. Against the skeletons, 13 of the 18 executions fail on assertions and 5 pass as guards:
- `TokenCodecTest`, 4 fail: both `generate` tests (`expected size: 43 but was: 0`; two `""` values are equal), the valid case of `isWellFormedShouldAcceptOnlyThe43CharacterAlphabet` (`Expecting value to be true`) and `sha256HexShouldMatchTheKnownVector`. The 5 `false` cases (`null`, `""`, 42, 44, `+`) pass, because the skeleton returns `false`; they are recorded as guards.
- `ConfirmationStoreTest`, all 9 fail: no token row is written (`expected: 1 but was: 0`), `issueForShouldRejectAnAttemptThatIsNotLive` raises nothing (`Expecting code to raise a throwable`), and every `findPending` and claim test fails on `Expecting Optional to contain a value`, including `findPendingShouldIgnoreUsedInvalidatedAndExpiredTokens` through its "usable first" precondition.

**Verify:**
1. Focused Phase 2 → `Tests run: 18, Failures: 0, Errors: 0`.
2. Static → 0 Checkstyle violations, `BugInstance size is 0` (it was 1 before entry 1, Execution log).
3. Git Bash: `git diff 2ae9097 -- spotbugs-exclude.xml` → only the entry 1 block of Contracts is added; no line is removed.
4. Commit `feat(account): hashed per-attempt confirmation tokens [auth 02/09]` with `TokenCodec.java`, `ConfirmationStore.java`, `PendingConfirmation.java`, `ConfirmationResult.java`, `TokenCodecTest.java`, `ConfirmationStoreTest.java` and `spotbugs-exclude.xml`.

- [x] **T2.0** TEST CREATE `TokenCodecTest.java` and `ConfirmationStoreTest.java` per "Test classes" 3-4. Also CREATE the skeletons `TokenCodec.java` and `ConfirmationStore.java`, and the final records `PendingConfirmation.java` and `ConfirmationResult.java`. Run focused Phase 2 and record the RED. Covers: AC4, AC5, AC8, AC9, AC10
- [x] **T2.1** MODIFY `TokenCodec.java` and `ConfirmationStore.java` to Contracts exactly. MODIFY `spotbugs-exclude.xml`: add entry 1 (`ConfirmationStore` / `jdbc`) of Contracts "spotbugs-exclude.xml" (A11), and nothing else. Pattern: `SignUpService.java` (constructor injection, `Clock`), `spotbugs-exclude.xml:8-13`. Covers: AC4, AC5, AC8, AC9, AC10, AC16, AC17

### Phase 3: Confirm service with retry and best-effort cleanup
**Agent:** `qa-tester` (T3.0), `fullstack-dev` (T3.1)
**Depends on:** Phase 2
**Red:** T3.0. Against the skeletons, 5 of the 7 tests fail on assertions and 2 pass as guards:
- fail: `confirmShouldBeFalseWhenTheClaimIsEmpty` and `confirmShouldCleanUpAfterTheClaim` (`Wanted but not invoked: store.claimAndCreateAccount(...)`), `confirmShouldRetryOnceAfterALockFailure` and `confirmShouldSucceedWhenCleanupFails` (`expected: true but was: false`), `confirmShouldPropagateASecondLockFailure` (`Expecting code to raise a throwable`). `MockitoExtension` skips its unnecessary-stubbing check when a test has already failed, so these RED results are plain assertion failures. `confirmShouldBeFalseWhenTheClaimIsEmpty` has no stub (Gotchas): with a stub, its assertions would pass against the skeleton and only `UnnecessaryStubbingException` would be reported.
- pass (guards): `previewShouldNotTouchTheStoreForAMalformedToken` and `confirmShouldNotTouchTheStoreForAMalformedToken`, because the skeleton touches nothing.

**Verify:**
1. Focused Phase 3 → `Tests run: 7, Failures: 0, Errors: 0`.
2. Static → 0 Checkstyle violations, `BugInstance size is 0`.
3. Git Bash: `git diff 2ae9097 -- spotbugs-exclude.xml` → exactly the two blocks of Contracts are added (entry 1, then entry 2); no line is removed.
4. Commit `feat(account): confirm with one retry and best-effort cleanup [auth 02/09]` with `PendingRegistrationCleanup.java`, `ConfirmAccountService.java`, `ConfirmAccountServiceTest.java` and `spotbugs-exclude.xml`.

- [x] **T3.0** TEST CREATE `ConfirmAccountServiceTest.java` per "Test classes" 5, plus the skeletons `PendingRegistrationCleanup.java` and `ConfirmAccountService.java`. Run focused Phase 3 and record the RED. Pattern: `SignUpServiceTest.java`. Covers: AC13, AC14, AC16
- [x] **T3.1** MODIFY `PendingRegistrationCleanup.java` and `ConfirmAccountService.java` to Contracts exactly (the cleanup method is `cleanUpAttemptsOf`, A12). MODIFY `spotbugs-exclude.xml`: add entry 2 (`PendingRegistrationCleanup` / `jdbc`) directly after entry 1 (A11), and nothing else. If SpotBugs reports any other finding, stop with `PLAN_DEFECT`. Covers: AC13, AC14, AC16, AC17

### Phase 4: Confirm pages
**Agent:** `qa-tester` (T4.0), `fullstack-dev` (T4.1, T4.2)
**Depends on:** Phase 3
**Red:** T4.0.
- `ConfirmControllerTest`: 8 of the 10 executions fail on status assertions (404/405; Gotchas). `postWithoutCsrfShouldBeForbiddenAndCreateNothing` and `signUpAloneShouldCreateNoAccount` pass and are recorded as guards.
- `ConfirmLockFailureTest` fails on `Status expected:<503> but was:<404>` (or `<405>`: there is no handler for `POST /signup/confirm` yet).
- `ConfirmCleanupFailureTest` fails on `Status expected:<302> but was:<404>` (or `<405>`).

**Verify:**
1. Focused Phase 4 → 0 failures and 0 errors: `ConfirmControllerTest` 10/10, both failure tests 1/1, and all `Template*` and `Rendered*` tests pass.
2. Global handler untouched → exit 0.
3. Static → 0 / 0.
4. Commit `feat(account): confirm page, POST button and confirmed page [auth 02/09]`.

- [x] **T4.0** TEST CREATE `ConfirmControllerTest.java`, `ConfirmLockFailureTest.java` and `ConfirmCleanupFailureTest.java` per "Test classes" 6-8. Run focused Phase 4 and record the RED. Pattern: `AccountControllerTest.java:42-60`, `SignUpSecurityTest.java:36-72`. Covers: AC6, AC7, AC8, AC9, AC10, AC11, AC12, AC13, AC14, AC15
- [x] **T4.1** CREATE `ConfirmController.java` per Contracts, including its local lock-failure handler. Do **not** modify `GlobalExceptionHandler.java` (A6). Pattern: `AccountController.java:38-88`, `GlobalExceptionHandler.java:33-38` (view model only). Covers: AC6, AC7, AC8, AC10, AC11, AC13
- [x] **T4.2** CREATE `templates/account/confirm.html`, `confirm-invalid.html` and `confirmed.html` (exact Contracts text). Pattern: `check-email.html:1-16`. Covers: AC6, AC7, AC12

### Phase 5: Evidence
**Agent:** `qa-tester`
**Depends on:** Phase 4
**Red:** none (evidence only).

**Verify:**
1. Build → at least 331 tests (338 planned), 0 failures and 0 errors, 0 Checkstyle violations, `BugInstance size is 0`, `jacoco.xml` present.
2. Security grep and account log check → no unexplained hit.
3. Coverage → each new account class at or above 80% of lines.
4. Migrations-untouched and global-handler-untouched checks → exit 0.

- [x] **T5.1** RUN and record in the Execution log:
  1. Phase 5 Verify 1-4.
  2. `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd spring-boot:run`: the app starts (Flyway applies V4 and V5), and http://localhost:8080/signup/confirm?token=abc shows `This link is invalid or has expired.`. Stop with Ctrl+C.
  3. Push to `feature/auth-01-account-signup`. Then `gh pr checks 13 --watch` → all five checks pass, and the two Sonar calls → `"status":"OK"` and 0 `TO_REVIEW` hotspots. Otherwise fix in code, or hand hotspots to the user.
  4. Set `status: done` after 1-3.

  Covers: AC17, AC18

## Test plan
| AC | Test type | Test file | What it proves | Evidence | Evidence steps and expected result |
|---|---|---|---|---|---|
| AC1 | integration (JDBC) | `ConfirmationSchemaTest` | V4/V5 applied; unique keys, FK and cascade | cli-output | Focused Phase 1 → 4/4; migrations-untouched → exit 0 |
| AC2 | integration | `UserAccountRepositoryTest` | Entity mapping and lookup; `toString` | cli-output | Focused Phase 1 |
| AC3 | integration + output capture | `UserAccountRepositoryTest` | The SQL error logger leaked the email, and no longer does | cli-output | AC3 proof: RED without the line, then GREEN with it (Execution log) |
| AC4 | unit | `TokenCodecTest` | Format, randomness, hash | tests-only | Focused Phase 2 |
| AC5 | integration | `ConfirmationStoreTest` | Only the hash is stored; 24 h cap at the attempt; per-attempt invalidation; not-live rejection | cli-output | Focused Phase 2 → 18/18 |
| AC6 | MockMvc | `ConfirmControllerTest` | GET page content and header; changes nothing | cli-output | Focused Phase 4 |
| AC7 | MockMvc + store | `ConfirmControllerTest`, `ConfirmationStoreTest` | Every unusable token gives the invalid page | cli-output | Focused Phase 2 and 4; Run the app step 2 |
| AC8 | MockMvc + store | `ConfirmControllerTest`, `ConfirmationStoreTest` | The account takes that attempt's hash; attempts and tokens are removed | cli-output | Focused Phase 2 and 4 |
| AC9 | MockMvc + store | `ConfirmControllerTest`, `ConfirmationStoreTest` | An existing account is unchanged; same page | cli-output | Focused Phase 2 and 4 |
| AC10 | MockMvc + store | `ConfirmControllerTest`, `ConfirmationStoreTest` | Single use | cli-output | Focused Phase 2 and 4 |
| AC11 | MockMvc | `ConfirmControllerTest` | CSRF 403 and no change | cli-output | Focused Phase 4 |
| AC12 | MockMvc | `ConfirmControllerTest` | Confirmed and invalid page text; no sign-up link | cli-output | Focused Phase 4 |
| AC13 | unit + MockMvc + diff | `ConfirmAccountServiceTest`, `ConfirmLockFailureTest` | One retry; the second failure gives a 503 generic page with one safe log line; the global handler is unchanged | cli-output | Focused Phase 3 and 4; global handler untouched → exit 0 |
| AC14 | unit + MockMvc | `ConfirmAccountServiceTest`, `ConfirmCleanupFailureTest` | Cleanup failure never changes the redirect; logs ids only | cli-output | Focused Phase 3 and 4 |
| AC15 | MockMvc | `ConfirmControllerTest` | Sign-up alone creates no account (replaces the removed test) | cli-output | Focused Phase 4 |
| AC16 | unit + grep | `ConfirmAccountServiceTest`, grep | No email or token in logs or `toString` | cli-output | Focused Phase 3; account log check prints nothing |
| AC17 | full suite + static | all | No regression | cli-output | Build → `Tests run: N`, N ≥ 331 (338 planned), 0 failures; 0 Checkstyle; 0 SpotBugs |
| AC18 | CI + Sonar | PR #13 | Green CI, quality gate OK | cli-output / http | `gh pr checks 13`; Sonar calls |

## Edge cases and errors
- **Two tokens of different attempts confirmed at the same time** → one insert wins. The other gets `DuplicateKeyException`, meaning "already exists", and the same page. The account has the winner's hash (A1).
- **Lock failure** (a MySQL deadlock between the token claim and the account insert) → retried once (A2); a second failure gives the generic 503 page (A6).
- **Confirming after the attempt was purged or deleted by another confirm** → the token row went with it (cascade), so the invalid page is shown.
- **A token whose attempt expires before 24 h** → its `expires_at` is the attempt's (AC5).
- **A token in the wrong format or with extra characters** → invalid page, and no database call (`TokenCodec.isWellFormed`).
- **A mail scanner GETting the link** → nothing changes (AC6).
- **Back button after confirming** → the GET with the used token shows the invalid page.
- **Double click on `Confirm my email`** → the first POST creates the account and redirects to `/signup/confirmed`. The second POST finds the token used and redirects to `/signup/confirm/invalid`, even though the account now exists. Which page the browser ends on depends on timing. The invalid page therefore says `Each link works once, for at most 24 hours. If you have already confirmed your address, you can log in.` (AC12), which explains this case without revealing anything about the address.
- **A lock failure in checkout** → unchanged: the confirm lock handler is local to `ConfirmController` (A6).
- **Cleanup failure** → the account exists and the redirect is unchanged. The remaining attempts can only reach "already exists" (AC14).

## Rollback
- Before merge: revert this slice's commits on `feature/auth-01-account-signup` (`git revert <sha>...`, newest first) in a new commit. PR #13 then contains slice 01 again.
- After merge, before a production deploy: revert the PR #13 merge in a PR. H2 is in memory.
- After a production deploy: V4 and V5 stay; never edit them. Dropping `confirmation_token`, then `user_account`, needs its own migration and PRP. `user_account` then holds real accounts, so decide with the user first.

## Revision log
- v1 2026-12-03: first draft, written after the roadmap v9 reorder (slice 02 of PR #13, A19). It includes the roadmap v7/v8 notes:
  - the `JdbcTemplate` insert with `DuplicateKeyException` meaning "already exists";
  - one retry from outside the failed transaction;
  - best-effort cleanup logged by ids;
  - the failing-first logger proof;
  - removal of `noUserAccountTableShouldExist`;
  - the GET page plus POST button;
  - per-attempt hashed 24 h single-use tokens, issued by tests.

  A2 records that `@Transactional` methods on separate beans are used as the equivalent of re-executing a `TransactionTemplate`.
- v2 2026-12-03: review round 1 (NEEDS_CHANGES) applied, with roadmap v10. Status stays `draft`.
  - R2-1: the second-lock-failure handler moves from `GlobalExceptionHandler` into `ConfirmController` (local `@ExceptionHandler`), so checkout's `PESSIMISTIC_WRITE` lock failures are not turned into a silent 503. It logs one safe line, `Confirmation failed after retry: <class name>`, never the message. A6, AC13, the Contracts, T4.1, `ConfirmLockFailureTest` and the Test plan are updated, and a "global handler untouched" diff check is added.
  - R2-2: `ConfirmControllerTest` has 10 executions, so the slice adds 45 tests: 338 in total, floor 331 (AC17, Test classes, Phase 4 and 5 Verify, Test plan).
  - R2-3: the RED predictions of Phases 1-4 now list which tests fail and which pass as guards. `findPendingShouldIgnoreUsedInvalidatedAndExpiredTokens` first asserts the tokens are usable. `confirmShouldBeFalseWhenTheClaimIsEmpty` no longer stubs the claim (strict stubs). `ConfirmLockFailureTest` expects 404 or 405 at RED.
  - R2-4: `confirm.html` renders the whole `<p>` with `th:text`, and AC6 and its test give the exact substring `<p>Sign-up requested at 2026-12-03 10:02 UTC</p>` from a fixed attempt time.
  - R2-5: the double-click edge case is listed, and the invalid page text explains a used link (AC12, `confirm-invalid.html`).
  - R2-6: `base_commit` is the full SHA `2ae90978b5112ef9a1b8e083110bac0b57f3bca8`.
  - The Out of scope numbers follow roadmap v10 (07 purge, 08 `Sign up` link, 09 resend).
- v3 2026-12-03: `PLAN_DEFECT` at T2.1 (Execution log). SpotBugs reported `EI_EXPOSE_REP2` on `ConfirmationStore.jdbc`, and the PRP had no D/A entry for an exclusion. Status stays `draft`.
  - New A11 (user decision): two named exclusions, `EI_EXPOSE_REP2` on `ConfirmationStore` / `jdbc` and on `PendingRegistrationCleanup` / `jdbc`, each one class and one field. A11 also records why the stored `Clock` is not flagged (`java.time` is immutable to SpotBugs; the measured run flagged only `jdbc`).
  - The exact XML is in Contracts. Entry 1 is added in T2.1 and entry 2 in T3.1, by merging into the existing tasks (still 12 tasks). The Phase 2 and 3 Verify steps gain a `git diff` check of `spotbugs-exclude.xml`, and their commits list it. AC17 no longer says "no exclusion"; it names these two.
  - New A12: SpotBugs treats a type as mutable when it declares a method starting with `delete`, `remove`, `set` and similar (checked on `spotbugs-4.8.6.jar`). So `PendingRegistrationCleanup.deleteAllFor` is renamed to `cleanUpAttemptsOf`, which avoids a third finding on `ConfirmAccountService.cleanup` without another exclusion. AC14, A2, the Contracts, the skeletons and the test descriptions use the new name. The other stored collaborators were checked against the same heuristic.

## Execution log
(Written during the build only.)
- 2026-12-03 approved by the user (slices 02 and 03 together); build started on feature/auth-01-account-signup at 2ae9097 (PR #13); status approved -> in-progress.
- 2026-12-03 baseline on 4903ac8: clean verify 294 tests, 0 Checkstyle violations, BugInstance size is 0, BUILD SUCCESS. PRP files had been double-encoded by an orchestrator edit and were repaired in 4903ac8.
- 2026-12-03 Phase 1 RED (T1.0): ConfirmationSchemaTest 4/4 fail with '[Flyway V4 create user account applied] expected: 1 but was: 0'. T1.1: V4, V5, UserAccount, UserAccountRepository created; PendingRegistrationSchemaTest.noUserAccountTableShouldExist deleted (explicit T1.1 task, slice 01 test replaced by AC15 in slice 02); ConfirmationSchemaTest 4 + PendingRegistrationSchemaTest 3 + EcommerceApplicationTests 3 = 10/10, V1-V3 untouched.
- 2026-12-03 AC3 proof (A4): before T1.3, UserAccountRepositoryTest.duplicateThroughJpaShouldNotLogTheEmail FAILS at :75 on doesNotContain; the email was printed by logger org.hibernate.orm.jdbc.error (WARN, 'Unique index or primary key violation ... VALUES ( ''dup-...@example.com'' )'). After T1.3 (logging.level.org.hibernate.orm.jdbc.error=OFF): 1/1 pass. The other 3 repository tests are guards (pass before the fix). Phase 1 focused 14/14; full clean verify 301 tests, 0 Checkstyle violations, BugInstance size is 0.
- 2026-12-03 Phase 1 commit 0092ce7. Phase 2 RED (T2.0): TokenCodecTest 4/9 and ConfirmationStoreTest 9/9 fail on assertions (13 of 18, as predicted; the 5 isWellFormed false cases are guards).
- 2026-12-03 PLAN_DEFECT at T2.1 (reported by fullstack-dev, confirmed by the orchestrator): with TokenCodec and ConfirmationStore written exactly per Contracts, ConfirmationStoreTest and TokenCodecTest pass 18/18 and the full build runs 319 tests, but SpotBugs fails: `BugInstance size is 1`, `Medium: new ConfirmationStore(JdbcTemplate, Clock) may expose internal representation by storing an externally mutable object into ConfirmationStore.jdbc [EI_EXPOSE_REP2] ConfirmationStore.java:32`. spotbugs-exclude.xml has 7 entries, all for named injected session beans, and its header requires a D/A entry for any new one; this PRP has none. PendingRegistrationCleanup (Contracts, Phase 3) has the same JdbcTemplate constructor and will hit the same bug. Build stopped; status in-progress -> draft. T2.1 code (TokenCodec, ConfirmationStore) is in the working tree, uncommitted.
- 2026-12-03 Re-planned as v3 (A11: two named EI_EXPOSE_REP2 exclusions; A12: cleanup method renamed to cleanUpAttemptsOf). Approved by the user ("approve it and continue build") without a separate reviewer pass; the orchestrator checked A11, A12 and the Contracts XML against the defect. status draft -> in-progress.
- 2026-12-03 Phase 2 GREEN: spotbugs-exclude.xml entry 1 (ConfirmationStore / jdbc) added exactly per Contracts; git diff 2ae9097 -- spotbugs-exclude.xml shows 7 lines added, none removed. Focused TokenCodecTest + ConfirmationStoreTest 18/18. Full clean verify: 319 tests, 0 failures, 0 errors; 0 Checkstyle violations; BugInstance size is 0; BUILD SUCCESS.
- 2026-12-03 Phase 2 commit bdec780. Phase 3 RED (T3.0): ConfirmAccountServiceTest 7 run, 5 fail ('Wanted but not invoked: store.claimAndCreateAccount(...)', 'Expecting value to be true but was false', 'Expecting code to raise a throwable'); the 2 malformed-token tests are guards.
- 2026-12-03 Phase 3 GREEN (T3.1): PendingRegistrationCleanup.cleanUpAttemptsOf and ConfirmAccountService per Contracts; spotbugs-exclude.xml entry 2 (PendingRegistrationCleanup / jdbc) added; git diff 2ae9097 -- spotbugs-exclude.xml = the two planned blocks only. ConfirmAccountServiceTest 7/7 (captured log lines carry attempt ids only). Full clean verify: 326 tests, 0 failures, 0 errors; 0 Checkstyle violations; BugInstance size is 0; account log grep (email, password, hash, token) prints nothing.
- 2026-12-03 Phase 3 commit 722fda8. Phase 4 RED (T4.0): ConfirmControllerTest 10 run, 8 fail ('Status expected:<200|302> but was:<404>'), guards postWithoutCsrfShouldBeForbiddenAndCreateNothing and signUpAloneShouldCreateNoAccount pass; ConfirmLockFailureTest 1/1 fails (expected 503, was 404); ConfirmCleanupFailureTest 1/1 fails (expected 302, was 404). POSTs gave 404 ('No static resource signup/confirm'), within the PRP's 404-or-405.
- 2026-12-03 Phase 4 GREEN (T4.1, T4.2): ConfirmController with its local lock-failure handler, confirm.html, confirm-invalid.html, confirmed.html. Focused ConfirmControllerTest 10/10, ConfirmLockFailureTest 1/1, ConfirmCleanupFailureTest 1/1, Template*/Rendered* 14/14 (26 total). Captured logs: only 'Confirmation failed after retry: CannotAcquireLockException' and 'Cleanup after confirming attempt <id> failed; the purge removes the rows'. Full clean verify: 338 tests, 0 failures, 0 errors; 0 Checkstyle violations; BugInstance size is 0. git diff --exit-code 2ae9097 -- GlobalExceptionHandler.java exits 0. Template grep (th:utext, href="/signup, @{/signup}) finds nothing.
- 2026-12-03 Phase 4 commit 428eeb8. Phase 5 QA (qa-tester): build 338/0, security grep 3 known hits (same as slice 01), account log check empty, V1-V3 and GlobalExceptionHandler diffs exit 0; app run: Flyway applied V4 and V5, GET /signup/confirm?token=abc shows 'This link is invalid or has expired.' with Referrer-Policy no-referrer; the confirmed and invalid pages contain no href="/signup; POST without CSRF gives 403. AC1-AC15 and AC17 MET; AC18 MANUAL. QA FAIL on evidence only: Verify 3 (at least 80% per class) missed for TokenCodec 7/9 (unreachable NoSuchAlgorithmException catch), PendingConfirmation 1/2, ConfirmationResult 1/2 and ConfirmationStore.Attempt 1/2 (toString never called), so AC16's toString clause had no test.
- 2026-12-03 Phase 5 code review (prp-reviewer, Mode 2): PASS, no blockers or majors. R1 minor: the claim's invalidated/expired predicates were untested. R2 minor: ConfirmationStore differs from its Contract without changing behaviour: now() truncates to microseconds (so DATETIME(6) cannot round a time past now), ATTEMPT_OF_TOKEN is inlined, columns are read by index, and the min-expiry ternary is reversed. The 1048 entry's "exactly per Contracts" is wrong on these points; this entry records the shipped form, and later slices copy the code, not the Contract text. R3 nit: confirmShouldCleanUpAfterTheClaim ignored the return value. R4 nit, for slice 05: issueFor and cleanUpAttemptsOf take locks in opposite orders, so on MySQL a concurrent issue and cleanup of the same address can deadlock; slice 05's issuing consumer must retry or lock the pending_registration row first.
- 2026-12-03 Fix round (orchestrator, test first). Tests added: ConfirmationRecordsTest (3: the toString of PendingConfirmation, ConfirmationResult and ConfirmationStore.Attempt omits the email and hash), TokenCodecTest.newDigestShouldRejectAnUnknownAlgorithm, ConfirmationStoreTest.claimShouldRejectInvalidatedAndExpiredTokens, and the return-value assertion in confirmShouldCleanUpAfterTheClaim. RED: test-compile fails ('Attempt has private access', 'cannot find symbol newDigest'). Mutation check: with the claim's 'invalidated_at IS NULL AND expires_at > ?' removed, only claimShouldRejectInvalidatedAndExpiredTokens fails ([invalidated]); restored. GREEN, two Contract deviations: TokenCodec.sha256Hex delegates to a package-private newDigest(String algorithm) whose catch is now reachable and tested, and ConfirmationStore.Attempt is package-private (was private) so its toString can be tested. Full clean verify: 343 tests (338 + 5), 0 failures, 0 errors; 0 Checkstyle violations; BugInstance size is 0. Line coverage: every account class is 100% (TokenCodec 10/10, PendingConfirmation 2/2, ConfirmationResult 2/2, Attempt 2/2, ConfirmationStore 40/40). Slice 03's N02 baseline is now 343, not 338.
- 2026-12-03 Fix-round commit bed666d pushed to PR #13. CI: Checkstyle, SpotBugs and Tests and coverage pass. The Sonar gate is ERROR on new_reliability_rating 3 from one issue, java:S8700 at ConfirmationStoreTest.java:58 (Duration.between on two LocalDateTime values). Other conditions: coverage 99.6, duplication 0.0, security rating 1, hotspots reviewed 100 with 0 TO_REVIEW. Fixed in code by converting both values to UTC Instants before Duration.between; ConfirmationStoreTest 10/10.
- 2026-12-03 Commit 06b41dc pushed. gh pr checks 13: Build and test (JDK 21), Checkstyle, SpotBugs, Tests and coverage, SonarQube Cloud analysis and SonarCloud Code Analysis all pass (run 47061686929). Sonar PR 13: gate OK (reliability 1, security 1, maintainability 1, new coverage 99.6, duplication 0.0, hotspots reviewed 100), 0 open issues, 0 TO_REVIEW hotspots. AC16 MET (ConfirmationRecordsTest), AC18 MET. T5.1 done; status in-progress -> done.
