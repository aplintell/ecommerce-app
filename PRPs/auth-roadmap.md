---
series: auth
title: Accounts created by email confirmation over Kafka, and session login and logout
base_branch: main
created: 2026-12-02
---

# Roadmap: Accounts created by email confirmation over Kafka, and session login and logout

## Goal
Shoppers sign up with an email address and a password. The account exists only after they confirm the address from a link in an email, which is sent through a Kafka-driven pipeline. Then they log in and log out with the standard HTTP session. The series starts fresh from `main` (3a5cc11) and stands alone: it does not build on the `login` series.

What ships across the series:
1. **Pending sign-up.** `GET/POST /signup` stores a **pending registration**: the normalised email, a bcrypt hash and timestamps. Every attempt gets its own row, and no attempt ever replaces another. No `user_account` row is created (D2).
2. **Confirmation creates the account.** Every sign-up attempt gets its own token (D11). Tokens are hashed, valid for 24 h and single use. The link opens a page that shows the address and the time of the attempt, with a `Confirm my email` button (a POST; opening the link changes nothing). Confirming creates the `user_account` row from **that attempt's** hash. It also deletes every pending attempt for the address, together with their tokens (best effort right after commit, A6; the A13 purge is the backstop). `user_account` therefore never holds an unconfirmed account. The residual takeover risk of one-click links is accepted by the user (A16).
3. **Requests with a flood limit.** Every sign-up and resend stores an `email_request` row, but only after an atomic per-address claim succeeds: a 60 s cooldown plus a daily cap, keyed by an HMAC of the normalised email. A throttled request gets the identical response and no email (D10).
4. **Kafka dispatch with idempotency.** After commit and off the request thread, the app publishes `{"eventId"}` to Kafka (idempotent producer, `acks=all`). The consumer loads the request row and claims it, so a redelivered event never sends a second email. It then decides which email to send. Kafka is mandatory in `prod` (A10); an in-process transport is only the default for tests and broker-less local runs. Tests use the embedded broker, so CI needs no Docker.
5. **Always an email (D9).** Every non-throttled sign-up and resend sends exactly one email to the typed address:
   - for a new or pending address, a confirmation link for that attempt. It shows the time of the attempt and says "If you did not sign up just now, ignore this email." (A16);
   - for a verified account, no link: "Someone tried to sign up with your email; click here to log in." (D14);
   - for a resend to an unknown address, "no account, sign up here".

   No form ever shows an "email already in use" error (D12). The gateway is SMTP in `prod` (Mailpit locally). The main-code default `LoggingMailGateway` logs only the request id and the email kind, and keeps nothing; a `RecordingMailGateway` exists only in test sources.
6. **Resend.** `/signup/resend` follows the same path and gives the same response for every address.
7. **Retention.** A scheduled purge deletes request rows, expired pending registrations, old tokens and old rate-limit rows (A13). It is in place before any entry point becomes visible.
8. **Login and logout.** These use the HTTP session (Spring Security form login, `HttpSessionSecurityContextRepository`), and the session id changes on login. A pending (unconfirmed) address has no account, so login fails with the same generic message as a wrong password. The login page shows every visitor a "Didn't get the email? Send it again" link. Logout is POST-only with CSRF and keeps the cart.
9. **Visible login state.** The header shows `Log in` / `Sign up`, or the signed-in email with `Log out`. Entry points stay hidden until this last slice.

## Decisions shared by all slices
- **D1** (user decision, 2026-12-02) Start fresh. This is a new series based on `main` (3a5cc11ad33bd221e7cff5718eb85e5a89368d4c), and every slice branches from `main` as `feature/auth-NN-<slug>`. The series does not build on the `login` series. Its `PRPs/login-roadmap.md`, `PRPs/login-01-account-store.md` and code exist only on `origin/feature/login-01-account-store` (draft PR #11, unmerged). Ideas from that branch are reused here as plain, re-justified decisions:
  - the bcrypt 72-byte guard;
  - email normalisation and the ASCII-only rule;
  - mapping the unique key to a duplicate;
  - turning off the Hibernate SQL error logger.

  The two series **coexist**: this series does not close, supersede or modify that branch or PR #11 (user correction, 2026-12-02). See open decision **OD1**.
- **D2** (user decision, 2026-12-02; **revised in v4** by the user's scope change "pending registration") Sign-up never creates `user_account`; it stores a pending registration and an email is sent. The `user_account` row is created only when a valid link is confirmed, so the table never holds unconfirmed accounts.

  How the earlier decision ("unconfirmed users cannot log in; offer resend") plays out now:
  - an unconfirmed user simply has no account, so login fails with the generic `Invalid email or password.`;
  - the login failure never reveals that an address is pending;
  - the resend option survives as a link on the login page that every visitor sees.

  No response reveals whether an address is registered or pending: not on sign-up, resend, login or confirm.

  What is no longer needed:
  - `user_account.email_confirmed_at`;
  - a "please confirm your email" login check;
  - the Spring Security "enabled is checked before the password" workaround (Gotchas).
- **D3** (user decision, 2026-12-02) Infrastructure:
  - A `docker-compose.yml` with Kafka (KRaft, no ZooKeeper) and Mailpit serves local runs.
  - Tests use spring-kafka-test's embedded broker and a recording mail sender, so CI needs no Docker.
  - Real Kafka and real SMTP are switched on by property, following the `FakePaymentGateway` `@ConditionalOnProperty` pattern (`src/main/java/com/example/ecommerce/payment/FakePaymentGateway.java:15-17`).
  - All broker and SMTP settings come from environment variables in `prod`.
- **D4** (user decision, 2026-12-02) Token:
  - the confirmation link expires after 24 h and is single use;
  - a resend issues a new token and invalidates the older ones;
  - only a hash (SHA-256) of the token is stored;
  - time comes from the injected `Clock` (`src/main/java/com/example/ecommerce/config/ClockConfig.java:10-14`).

  *v5, applying D11:* tokens belong to an attempt (`confirmation_token.pending_registration_id`).
  - A resend issues a new token for the newest live attempt and invalidates that attempt's older tokens (A17).
  - A new sign-up never invalidates another attempt's token: attempts are independent.
  - Confirming any token removes every attempt and token for the address (best effort right after commit, A6; the A13 purge is the backstop).
  - A token never outlives its attempt: `expires_at = min(issued + 24 h, attempt.expires_at)`.
- **D5** (user decision, 2026-12-02) Session:
  - authentication uses the standard HTTP session: Spring Security with `HttpSessionSecurityContextRepository`, no Spring Session, no JWT;
  - the session id changes on login (session fixation protection);
  - logout is POST-only with CSRF.
- **D6** (planner decision on the user's stated lean, 2026-12-02) Logout keeps the cart and drops the rest:
  - the old session is invalidated and a new one starts;
  - the `Cart` contents are copied into the new session;
  - `PlacedOrders` is not carried over.

  Login keeps both, because `changeSessionId` keeps every session attribute.
- **D7** (prp-format) Every slice follows the same rules:
  - one PR into `main`, at most about 12 tasks;
  - TDD, with a RED task `Tn.0` by `qa-tester` per behaviour phase;
  - `clean verify` green, with 0 Checkstyle and 0 SpotBugs findings;
  - CI green and the SonarQube Cloud Quality Gate OK.

  Every `mvnw.cmd` command carries `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12";` (`docs/team-feedback.md`).
- **D8** (planner, testing-standards) If a RED test needs a type that does not exist yet, the RED task also creates a compile-only skeleton copied from the slice's Contracts. Logic bodies return `false`, `null` or `0`, or do nothing, and never throw. A compile error or a context failure is never recorded as RED.
- **D9** (user decision, 2026-12-02, "always email") Every sign-up and resend request sends one email to the typed address, and the HTTP response is identical in every case:

  | Request | Address state | Email |
  |---|---|---|
  | sign-up | new or pending | a confirmation link with this attempt's own token (D11); earlier attempts and their links stay valid |
  | sign-up | verified (confirmed) account | no link and no token: "Someone tried to sign up with your email; click here to log in." (D14) |
  | resend | pending | a new confirmation link for the newest live attempt; that attempt's older tokens are invalidated (A17) |
  | resend | no account and no pending registration | "There is no account for this address. Sign up at ..." |
  | resend | verified (confirmed) account | the same D14 email, no token (D14; this replaces the v4 planner default A15) |
  | any, throttled (A11) | any | none; the response is still identical |

  Every link email shows the address, the time of the attempt in UTC (for example `2026-12-03 10:02 UTC`) and the line `If you did not sign up just now, ignore this email. No account is created unless you open the link and press Confirm my email.` (A16).

  **Precedence (v7, review F4).** The consumer checks the address's state at handling time, in this order, and the first match wins:
  1. **Verified account.** A `user_account` row for the email gets the D14 email, whatever the kind and even if live attempts exist.
  2. **Live attempt.** An attempt counts as live if `expires_at > now`. For `SIGN_UP`, that is the row's own attempt (`pending_registration_id`); for `RESEND`, the newest live attempt for the email (A17). A match gets a link email with a new token for that attempt.
  3. **Otherwise, unknown.** This gets the "There is no account for this address. Sign up at ..." email. It also covers:
     - a resend when every attempt is expired but not yet purged, because expired attempts count as absent;
     - a `SIGN_UP` whose own attempt has expired or was purged before the event was handled, when no account exists.
- **D10** (user decision, 2026-12-02, "idempotency and flood protection", recommended option):
  - each request has a unique event id, and the consumer claims it with a conditional `sent_at` update, so a redelivered Kafka event never sends a second email (A7);
  - the producer runs idempotent with `acks=all`;
  - a per-address cooldown (60 s) plus a daily cap apply. They are keyed by the normalised email, not by the account, so addresses without an account are covered too. The claim is atomic on the request thread, uses a `:threshold` computed from the `Clock`, and works on H2 and MySQL (A11).

  *v5:* the user confirmed both details on 2026-12-03, so A11 (the cap) and A12 (the key) are now decided.
- **D11** (user decision, 2026-12-03; closes OD6 with option B) "Do not enforce uniqueness on pending sign-ups: allow multiple pending sign-ups for the same email address. Each new sign-up generates its own unique token and sends a new verification email."
  - Every sign-up attempt is its own `pending_registration` row with its own hash. The consumer issues **its own** token for that attempt and sends a new email. Earlier attempts and their tokens are not touched.
  - Confirming a valid token creates `user_account` from **that attempt's** hash. It also (v7: the first step in the confirm transaction, the second right after its commit, A6):
    - marks the token used;
    - deletes every pending attempt for the address, whose tokens go with them through `ON DELETE CASCADE` (best effort right after commit, A6; the A13 purge is the backstop). Even before that cleanup runs, every other token for the address can no longer create or change an account: it can only reach the "already exists" path.
  - A valid token for an address that already has an account creates nothing and changes no account. It still consumes the token and removes the address's attempts, and the user sees the **same** confirmation page as a successful confirm (`Your email address is confirmed. You can now log in.`). That page is true for both cases.
  - Confirmation needs no password. The confirm page (`GET /signup/confirm?token=...`) only shows the address and the time of the attempt, plus a `Confirm my email` button. The button POSTs `token` with CSRF, so opening the link alone never confirms (OD2).
  - The remaining takeover risk is accepted (A16).
- **D12** (user decision, 2026-12-03) "Do not show an 'Email already in use' error for unverified accounts. Always allow the legitimate user to submit the form and receive their own verification link."
  - Sign-up and resend never show an "already in use", "already registered" or "pending" error, for any address state.
  - A valid sign-up for a pending address is accepted like any other: a new attempt is stored, and an email with that attempt's own link is sent (D9, D11).
  - The only exception is the user-decided flood limit (A11). After 5 requests per address per UTC day, or within 60 s of the last one, the response is still identical but no email is sent. **Accepted risk (A18):** a stranger can spend an address's daily cap, and the owner then receives no link until the next UTC day.
- **D13** (user decision, 2026-12-03, "prevent account enumeration") One generic response. Sign-up (slice 01) and resend (slice 06) always end on `GET /signup/check-email`. That page shows exactly one message: `If this email is eligible, we've sent a verification link.`.
  - The response is identical for every address state: new, pending, verified, no account and throttled. That means the same status (`302`), the same `Location` (`/signup/check-email`), no flash attributes, and a byte-identical body for the followed `GET`. The **response** is identical; the request-thread **timing** is not exactly equal for throttled requests (accepted residual, A4).
  - Only a validation error (a malformed email or an invalid password) re-renders the form. That depends on the typed input alone, never on the address's state.
  - The page text is static template text, like every other page. The project keeps no page text in `messages.properties`, which holds only `typeMismatch` entries.
- **D14** (user decision, 2026-12-03) The verified-account email. When a sign-up or a resend targets an address that already has a verified account (`user_account` row), the consumer sends **no verification link**. It sends this email instead, worded exactly: `Someone tried to sign up with your email; click here to log in.`. (v6: the user approved dropping "or reset your password", OD7.)
  - It carries no token and creates no token row.
  - It goes through the same `email_request` row, the same flood limit (A11) and the same idempotent claim (A7) as every other email.
  - It never reads or writes the account's `password_hash` or any other `user_account` column. The sign-up's pending attempt stays untouched until the purge (A13) or a later confirm removes it. A test in slice 05 asserts that the account row is byte-identical before and after.
  - The email's single link is `<app.public-base-url>/login`, which exists from slice 08 (OD7 closed: login link only). The email mentions no password reset.
  - This replaces the v4 "You already have an account. Log in at ..." email for both sign-up and resend (A15 is closed).
- **A1** (assumption) Package `com.example.ecommerce.account` holds:
  - `AccountRules`, `LengthLimitedPasswordEncoder`, `PendingRegistration`, `PendingRegistrationRepository`, `SignUpService`, `SignUpForm`, `AccountController` (slice 01);
  - `UserAccount`, `UserAccountRepository` and the token and confirm types (02);
  - the request and limiter types (03);
  - the dispatch types (04);
  - the mail types (05);
  - the purge job (07);
  - the login types (08).

  Templates live in `templates/account/`. The table is `user_account` (`user` is reserved). Every account gets the single authority `ROLE_USER`. Impact if wrong: renames in later slices.
- **A2** (assumption) Email addresses are trimmed, lower-cased with `Locale.ROOT`, at most 254 characters and printable ASCII only. Their format is checked with `@Email`. Reason for ASCII only: MySQL 8's default collation `utf8mb4_0900_ai_ci` ignores accents and case, but H2 does not. Lower-case ASCII values compare the same in both databases, so the H2 tests prove the real behaviour. Impact if wrong: internationalised addresses cannot sign up.
- **A3** (assumption) Passwords are at least 8 characters and at most 72 UTF-8 bytes (bcrypt reads only 72 bytes), with no composition rules, and are never trimmed. `LengthLimitedPasswordEncoder.matches` never matches a password over 72 bytes. Impact if wrong: rule and message changes only.
- **A4** (assumption; **corrected in v7**, review F2) No account enumeration, and the request thread's work does not depend on the **account** state of the address. It is **not** identical for every request; see the residual below. The request thread runs:
  1. validate;
  2. compute one bcrypt hash, also when the request turns out throttled, in which case the hash is discarded;
  3. run the limiter claim in its own short transaction (A11). This is always the same two statements, the seed `INSERT` and the conditional `UPDATE`, whether the address is new or known;
  4. only if the claim succeeds, store the attempt and the `email_request` row in a second transaction, and hand off the event id after commit.

  It never reads `user_account` or `pending_registration`: **the consumer decides which email to send** (D9). So nothing on the request thread varies with whether an account or a pending attempt exists.

  **Accepted residual timing difference.** There are two:
  - a throttled request skips step 4 (two single-row inserts and the hand-off);
  - the seed `INSERT` costs a caught duplicate-key exception on a known address and an insert on a new one. Both are one indexed single-row statement.

  These differences are small next to bcrypt (about 100 ms and its jitter). They reveal at most that **requests** for the address were made recently (within 60 s, or 5 today), which an attacker can also cause themselves. They never reveal whether an account or a pending sign-up exists. Equalising further, for example with dummy inserts when throttled, would write junk rows and is not planned. Dispatch happens **after commit and off the request thread**:
  - the request thread hands only the event id to a `TaskExecutor`;
  - the executor runs `KafkaTemplate.send` (which can block on metadata for `max.block.ms`) or the in-process handler;
  - the request thread never talks to SMTP, waits for a Kafka ack or issues a token.

  Slices 04 and 06 each get an AC proving it: with a publisher stub that blocks, the POST still returns at once. Login uses Spring Security's default user-not-found timing mitigation, which encodes a dummy password for unknown users. Impact if wrong: a security finding; fix before merge.
- **A5** (assumption) Template login state comes from a model attribute (`currentUserEmail`) set by `GlobalModelAdvice` and `GlobalExceptionHandler.view(...)`. `thymeleaf-extras-springsecurity` stays out. Impact if wrong: none.
- **A6** (assumption implementing D11; **rewritten in v5**) The confirm flow, slice 02:
  - **`GET /signup/confirm?token=...`** changes nothing.
    - For a valid token (not expired, used or invalidated, and its attempt still live), it shows `<h1>Confirm your email address</h1>`, the address, `Sign-up requested at <attempt time> UTC`, the hint `If you did not sign up at that time, close this page.`, and a form with a hidden `token` field and `<button type="submit" class="button primary">Confirm my email</button>`. The form POSTs to `/signup/confirm` with CSRF.
    - Otherwise it shows `This link is invalid or has expired.`.
    - Only the holder of the token sees the address, and it is the address the email was sent to, so nothing leaks to an outsider.
  - **`POST /signup/confirm`** (field `token`) runs as follows (**revised in v7**, review F3):
    1. **One short confirm transaction.**
       1. Claim the token: `UPDATE confirmation_token SET used_at = :now WHERE token_hash = :hash AND used_at IS NULL AND invalidated_at IS NULL AND expires_at > :now`. If no row is updated, show the invalid-link page, so only one confirm per token can win.
       2. Insert the account with **`JdbcTemplate`**: a plain `INSERT INTO user_account (email, password_hash, created_at) VALUES (?, ?, ?)` carrying the token's attempt's hash. A `DuplicateKeyException` is caught and means "already exists" (D11).
       - Do **not** do this through the `EntityManager`. Hibernate marks the transaction rollback-only on the constraint violation, and the commit then fails with `UnexpectedRollbackException`, a 500. `JdbcTemplate` exceptions do not mark the transaction, and MySQL and H2 roll back only the failed statement.
       - Do **not** use `INSERT ... WHERE NOT EXISTS`: on MySQL its subquery takes shared next-key locks on the absent key, and two racing confirms then deadlock.
       - A deadlock or lock-wait failure (`PessimisticLockingFailureException`) rolls back the whole transaction; retry it once. On retry, a concurrent winner's account is seen as "already exists".
       - **How to retry (v8, review note R3).** The confirm service calls `transactionTemplate.execute(...)` from a method that is **not** `@Transactional`, catches the lock failure outside the template, and calls `execute(...)` once more. A retry inside a `@Transactional` method would run in the same, already rolled-back transaction.
       - **A second lock failure** propagates to `GlobalExceptionHandler`, which shows the generic error page. Nothing logged on this path may contain the token or the email; log the token row id at most.
       - The slice 02 test plan stubs one lock failure (retry succeeds, redirect to `/signup/confirmed`) and two lock failures (generic error page, and captured logs contain neither the token nor the email).
    2. **After the confirm transaction returns, in a separate `TransactionTemplate` call** (or `PROPAGATION_REQUIRES_NEW` if it runs from an `afterCommit` callback): delete every `pending_registration` row for the email (their tokens cascade).
       - This is kept out of the confirm transaction on purpose. Inside it, the cascade would lock other confirms' token rows while they wait on the account key, which is a lock-order deadlock on MySQL.
       - **The cleanup is best effort (v8, review note R4).** Any exception from it is caught and logged with the pending ids only (never the email or token). It never changes the redirect to `/signup/confirmed`. It is harmless: every other token for the address can only reach the "already exists" path, and the purge (A13) removes the rows.
       - Slice 02 gets an AC with a stubbed delete that throws: the response is still `302` to `/signup/confirmed`, the account exists, and the log line holds only ids.
  - **Then redirect** (PRG, the token is not in the URL) to `GET /signup/confirmed`, which shows `Your email address is confirmed. You can now log in.`. This page is the same whether the account was created or already existed (D11).
  - Both pages send `Referrer-Policy: no-referrer` and load no third-party resources.

  Impact if wrong: slice 02 is re-planned; slice 01 is unaffected.
- **A7** (assumption) Message, request row and idempotency (slices 03-06):
  - **The Kafka message is `{"eventId": "<uuid>"}`.** It never carries the email or a token.
  - **The request row.** `eventId` is the primary key of `email_request`. Its columns are:
    - `id CHAR(36)`;
    - `kind` (`SIGN_UP` or `RESEND`);
    - `email`;
    - `pending_registration_id`: the attempt for `SIGN_UP`, and NULL for `RESEND`. There is no foreign key, so that the purge order does not matter (D11);
    - `created_at`;
    - `sent_at` (nullable).

    The consumer loads this row.
  - **Claiming the row.** The consumer first claims it with `UPDATE email_request SET sent_at = :now WHERE id = :id AND sent_at IS NULL`. If no row is updated, the event is a redelivery (or the row was purged), and the consumer skips it without sending anything.
  - **After the claim.** The consumer decides the email per D9. For link emails it issues a token **for the attempt**: for `SIGN_UP`, the row's own attempt; for `RESEND`, the newest live attempt (A17). It stores only the hash, so the raw token exists only in its memory and in the email. Then it sends. The kind is chosen by the D9 precedence (verified account, then live attempt, then unknown), so an attempt that is gone (confirmed or purged) or expired falls through to the next rule.
  - **Slice 04 has no sender yet.** The consumer claims the row (`sent_at = :now`), decides the kind and issues tokens, but sends nothing until slice 05 adds the `MailGateway`. So `sent_at` means "handled", and an email requested while only slice 04 is deployed is never sent, not even after slice 05.
    - This is acceptable because no entry point is linked before slice 09 (A9), so only someone typing `/signup` could hit it.
    - Every such request is a throwaway: the user can sign up again once 05 is live.
    - The slice 04 PRP states this interim behaviour in an AC.
  - **When the send fails.** If the send throws, the consumer releases the claim (`sent_at = NULL`) and rethrows, for a bounded retry. If it crashes between the claim and the send, that email is lost (at most once); the user can resend.
  - **Links.** They are built from `app.public-base-url`, never from the request's `Host` header.

  Impact if wrong: a redesign of slices 03-06 before they are planned.
- **A8** (assumption) Checkout stays open to guests. Accounts are not linked to orders. Impact if wrong: a follow-up slice after 09.
- **A9** (assumption) Interim states on `main` are deliberate:
  - after 01, `/signup` (URL only) stores pending attempts; nothing is sent and nothing links to it. Attempts are **not yet rate-limited**, because the flood limit arrives in 03, before the first dispatch in 04 (D10);
  - after 02, confirm works with tokens issued by tests and creates the account;
  - after 03, sign-up runs the per-address claim and stores the attempt plus an `email_request` row; a throttled request stores nothing. Nothing is dispatched yet;
  - after 04, requests go over Kafka (mandatory in `prod`). The consumer claims the request, decides the email kind and issues tokens, but sends no email yet;
  - after 05, emails are sent (SMTP in `prod`, the logging gateway by default);
  - after 06, resend works by URL;
  - after 07, the purge runs;
  - after 08, login and logout work by URL;
  - after 09, the header and links are visible.

  No entry point is linked before the purge exists (A13). Impact if wrong: an earlier slice exposes a half-finished flow. The hidden-entry-point ACs check this.
- **A10** (assumption implementing D3 and the request "use kafka to handle send confirmation email") **Kafka is the production path for every email, and `prod` never bypasses it.**
  - Slice 04 sets these in `application-prod.properties`, with a test asserting `app.events.transport=kafka` for the `prod` profile:
    - `app.events.transport=kafka`;
    - `spring.kafka.bootstrap-servers=${KAFKA_BOOTSTRAP_SERVERS}`;
    - `spring.kafka.producer.acks=all`;
    - `spring.kafka.producer.properties.enable.idempotence=true`.
  - The in-process transport (the default) exists only for tests and local runs without a broker.
  - The compose run (README, slice 05) uses `app.events.transport=kafka` and `app.mail.sender=smtp`.
  - Kafka dispatch (04) lands before email delivery (05).

  Impact if wrong: if Kafka should be the default everywhere, local runs then need `docker compose up`.
- **A11** (**user decision, 2026-12-03**; an assumption in v4, implementing D10) Flood limit, slice 03. It allows 5 requests per address per UTC day plus a 60 s cooldown, shared by sign-up and resend. The D14 verified-account email counts too. Table `email_send_limit` has these columns: `email_key CHAR(64)` primary key (A12), `last_request_at DATETIME(6)`, `day_count INT`, `window_day DATE`. The claim (**rewritten in v7**, review F1) works like this:
  0. **Its own short transaction.** `EmailSendLimiter.tryClaim` runs in a `TransactionTemplate` with `PROPAGATION_REQUIRES_NEW` and `ISOLATION_READ_COMMITTED`, using `JdbcTemplate`. It commits **before** the separate transaction that stores the attempt and the `email_request` row (A4). Under `READ COMMITTED`, InnoDB takes no gap locks for searches, so the step 2 `UPDATE` locks only the one existing row.
  1. **Seed the row.** `INSERT INTO email_send_limit (email_key, last_request_at, day_count, window_day) VALUES (:key, :threshold, 0, :today)`.
     - A `DuplicateKeyException` means the row already exists; it is caught and ignored.
     - `JdbcTemplate` does not mark the transaction rollback-only, and MySQL and H2 both roll back only the failed statement.
     - The seed values always pass step 2's `WHERE`, so a seeded row is claimed exactly like an existing one.
  2. **Conditional update.** `UPDATE email_send_limit SET last_request_at = :now, day_count = CASE WHEN window_day = :today THEN day_count + 1 ELSE 1 END, window_day = :today WHERE email_key = :key AND last_request_at <= :threshold AND (window_day <> :today OR day_count < :dailyCap)`.
     - One updated row means claimed; zero means throttled.
     - `day_count` is assigned **before** `window_day`, because MySQL evaluates SET assignments left to right.
     - `:now`, `:today` (the UTC date) and `:threshold = now - cooldown` come from the injected `Clock`. There is no SQL date arithmetic.
  3. **Lock failures mean throttled.** A `PessimisticLockingFailureException` (deadlock victim 1213 / SQLState `40001`, or a lock-wait timeout 1205) from either statement means the request is throttled, not a 500.
     - **Cause (corrected in v8, review note R1).** On MySQL, **two** concurrent requests for an address whose `email_send_limit` row already exists are enough to deadlock:
       - each seed `INSERT`'s duplicate check takes a shared (S) record lock on the existing row;
       - each request then needs an exclusive (X) lock for the `UPDATE`;
       - both wait for the other to release its S lock, and InnoDB picks a victim.
     - The outcome is still correct. Failing closed is right here, because a concurrent request for the same address is claiming the slot, and the response stays the identical D13 302.
     - **Optional alternative for the slice 03 planner: UPDATE first under `READ COMMITTED`.** Run the conditional `UPDATE` first. Only if it updates 0 rows **and** the row is absent, seed it and repeat the `UPDATE`. On the common path (the row exists) no S lock is taken, so concurrent requests just queue on the X lock.
       - The cost is a statement-count difference between the first request for an address (within the 48 h purge window) and later ones.
       - Like the A4 residual, this reveals request history, never account state.
       - The choice is left to the slice 03 planner, and must be justified there.
     - **Isolation must be proven.** `ISOLATION_READ_COMMITTED` on a `TransactionTemplate` takes effect only through `JpaTransactionManager` with `HibernateJpaDialect`, which is Boot's default with JPA. Slice 03 must prove it with a test, for example by asserting `Connection.getTransactionIsolation() == Connection.TRANSACTION_READ_COMMITTED` inside the callback through `DataSourceUtils.getConnection(dataSource)`.
  4. **No refund.** A claimed slot is never given back, even if the later store transaction fails. The cap is a ceiling on requests, so a lost slot only makes it stricter.
  5. **Shared key.** Sign-up and resend use the same key, so together they cannot exceed the limit.

  **Why not a single `INSERT ... ON DUPLICATE KEY UPDATE`.** H2's MySQL mode accepts it, but whether the slot was claimed would have to be read from the affected-row count, and that differs:
  - MySQL Connector/J reports *found* rows by default (`useAffectedRows=false`), so an update that changes nothing still counts;
  - H2 reports its own counts.

  A throttled call would also need `IF()` expressions whose meaning depends on the order of the SET assignments. Seed-then-update gives a plain 1-or-0 answer on both databases.

  **Testing limits.** H2 cannot reproduce InnoDB gap and next-key locking. The MySQL locking argument above lives in the PRP and is reviewed there. Slice 03 tests:
  - every branch on H2;
  - a concurrent-first-request test on H2, where exactly one of N parallel claims returns `true`;
  - the lock-failure mapping with a stubbed `JdbcTemplate` that throws `CannotAcquireLockException`.

  Properties: `app.auth.request-cooldown=PT60S`, `app.auth.request-daily-cap=5`. Impact if wrong: email bombing of an address, or a 500 under contention on MySQL.
- **A12** (**user decision, 2026-12-03**; an assumption in v4) The rate-limit table stores only `HMAC-SHA256(secret, normalisedEmail)` as hex, never the email.
  - The secret comes from `app.auth.email-key-secret`: `${AUTH_EMAIL_KEY_SECRET}` in `prod`.
  - In the default profile and in tests it is blank, and a random key is generated at start-up. Rate limits then reset on restart, which is acceptable outside `prod`. Rotating the secret resets all limits.

  Reason: the limiter only needs equality, and a keyed hash cannot be reversed by a dictionary attack without the secret. Impact if wrong: if the plain email were needed for support, it is still available on `email_request` until purge.
- **A13** (assumption) Retention and purge, slice 07. An hourly `@Scheduled` job (`app.auth.purge-cron=0 15 * * * *`) uses the `Clock` and deletes:

  | Data | Deleted when |
  |---|---|
  | `email_request` rows (they hold emails, including addresses with no account) | 24 h after `created_at`, sent or not |
  | `pending_registration` | at `expires_at` (`app.auth.pending-registration-ttl=P7D`), and right after confirmation (best effort right after commit, A6; the A13 purge is the backstop) |
  | `confirmation_token` | 24 h after `expires_at`, used or not, and with its attempt (`ON DELETE CASCADE`, D11) |
  | `email_send_limit` | when `last_request_at` is more than 48 h old |

  `user_account` rows are kept (account deletion is out of scope). No entry point is visible before slice 07 has merged (A9). Impact if wrong: personal data kept longer than needed.
- **A14** (assumption implementing D11 and D12) Each attempt is independent. Repeat sign-ups for a pending address each store their own row with their own hash, and no attempt ever replaces or edits another.
  - Each attempt gets its own token and its own email.
  - Attempts stay valid until their `expires_at` or until any confirmation for the address (removal is best effort right after commit, A6; the A13 purge is the backstop).
  - The request thread stores an attempt for every valid, non-throttled request, also for a verified address (D13, A4). The consumer then sends the D14 email, and the stray attempt is purged later (A13).

  Impact if wrong: a slice 02 migration, not a change to V3.
- **A15** (closed in v5 by D14) In v4, a resend to a verified address sent "already have an account". The user's D14 email now covers both sign-up and resend to a verified address.
- **A16** (**accepted risk**, user decision D11, 2026-12-03) Pre-account takeover with one-click links. Here is how it happens:
  1. an attacker signs up with the owner's address and a password the attacker knows;
  2. the owner receives that attempt's email;
  3. the owner presses `Confirm my email` on it;
  4. the account is created with the attacker's password.

  It works whether the attacker's attempt came before or after the owner's own. The attacker never sees the token, so the owner must take the action.

  Mitigations, none of which add a password field:
  - every link email shows the time of the attempt and says plainly `If you did not sign up just now, ignore this email. No account is created unless you open the link and press Confirm my email.`;
  - the confirm page repeats the address and the attempt time, with `If you did not sign up at that time, close this page.`;
  - opening the link never confirms; only the POST button does (D11, A6).

  **Impact if the risk materialises:** the owner holds an account whose password the attacker knows. The attacker can then log in as the owner. No checkout data is linked to accounts (A8), but anything later tied to the account would be exposed.

  **Until a password-reset feature exists, the owner has no self-service recovery** (v6, OD7 closed without reset). The only fix is manual operator work in the database. Password reset is out of scope for this series; it is the likely follow-up after it (Out of scope).
- **A17** (**user decision, 2026-12-03 (v6)**; an assumption in v5) Resend to a pending address issues a new token for the **newest live attempt**. Only that attempt's older tokens are invalidated (D4); other attempts' links stay valid until they expire.
  - Why: a resend request carries no attempt id, and the newest attempt is most likely the one the requester just made.
  - The A16 risk applies equally: the newest attempt may be an attacker's. The email's attempt time is what lets the owner tell.

  Impact if wrong: slice 06 picks a different attempt, or sends one email per live attempt (more mail, still under the A11 cap).
- **A18** (**accepted risk**, user decision 2026-12-03 (v6)) The shared limit can block an address for a day. It allows 5 requests per address per UTC day plus a 60 s cooldown, shared by sign-up and resend (A11). A stranger can send 5 requests for someone else's address. The owner's own sign-ups and resends then get the identical D13 response but no email until 00:00 UTC.

  **Impact:** the owner cannot finish signing up, or get a new link, for up to one UTC day. No account or password is changed, and no address is revealed. The user accepts this in exchange for the protection against email bombing. Slice 03 documents it in an AC; no extra mitigation is planned.

## Open decisions for the user
- **OD1** (coexistence with the `login` series, user decision needed) The `login` series stays as it is: `origin/feature/login-01-account-store`, draft PR #11. This series does not touch them. Both series add an account table and an account package: `user_account`, `UserAccount`, `UserAccountRepository`, `LengthLimitedPasswordEncoder`, `AccountService` in `com.example.ecommerce.account`, and a `PasswordEncoder` bean in `SecurityConfig`. **Both also add Flyway `V3`:** that branch has `V3__create_user_account.sql`, and auth slice 01 has `V3__create_user_account.sql` with an extra `email_confirmed_at` column. The latest migration on `main` is `V2__seed_catalog.sql`. Consequences:
  - whichever series merges second must renumber its migration (for example to `V4`);
  - its table creation would then fail, because `user_account` already exists. It must instead reconcile with the other series' table, for example with an `ALTER TABLE` migration, and merge or rename the overlapping account classes and their tests;
  - that is a re-plan of the second series' account-store slice, not a mechanical rebase.

  No recommendation is made here. The user decides the order and how the overlap is resolved.

  *Factual note added in v4, decision unchanged:* auth slice 01 now adds `V3__create_pending_registration.sql`, and `user_account` (without `email_confirmed_at`) arrives in auth slice 02 as `V4`. The Flyway version `V3` still clashes, and so do `user_account`, `UserAccount`, `UserAccountRepository`, `LengthLimitedPasswordEncoder` and the `PasswordEncoder` bean. There is no `AccountService` in auth any more: the service is `SignUpService`.
- **OD2** (confirmation UX; **closed in v5**) The user chose OD6 option B, so confirmation needs no password. The confirm link opens a page that shows the address and the attempt time and has a `Confirm my email` button (a POST with CSRF). Opening the link alone never confirms (D11, A6). This is one of the A16 mitigations, and it also stops mail scanners that prefetch links from confirming. The user can still ask for confirm-on-open, at the cost of losing that mitigation.
- **OD3** (repeat sign-up; **closed**, decided by D2, D9, D11, D12 and D14) A repeat sign-up for a pending address stores a new, independent attempt and sends that attempt's own link. For a verified account it sends the D14 email. No error is ever shown, and earlier attempts never change (A14).
- **OD4** (slicing) The user suggested 4 slices. This roadmap now uses 9 (the v4 scope adds request rows, the flood limit, idempotency, the three email kinds and retention). Planner default: 9 (OD7 closed without a reset slice), because each suggested slice exceeds 12 tasks once RED tasks are counted.
- **OD5** does not exist; the numbering skipped it in v4.
- **OD6** (pre-account takeover; **closed 2026-12-03: the user chose option B**, see D11 and the accepted risk A16). The v4 text is kept below for the record.

  **The risk.** An attacker can sign up first with the owner's address, or after the owner, with a password the attacker knows. If the owner then clicks a link from the attacker's attempt (the emails look identical), the account gets the attacker's password. The options:
  - **A (recommended) Confirm with the password.** The link opens a page that asks for the password chosen at sign-up. The account is created only if that password matches one live pending attempt for the address, and it takes that attempt's hash.
    - Safe even when the owner clicks a link that an attacker's attempt triggered: the owner types their own password, so the account gets their hash.
    - The attacker never receives a token, so the attacker cannot confirm.
    - Cost: one extra field at confirmation. Someone who forgot the password they just chose signs up again, which creates a new attempt.
  - **B One click per attempt.** Each attempt gets its own token, and confirming creates the account from the attempt whose token was used.
    - No extra typing.
    - But clicking the link from an attacker-triggered attempt hands the account to the attacker. "Newest attempt wins" does not help, because the attacker can always be newest.
  - **C First attempt wins** (later attempts never replace it). An attacker who signs up first both locks the owner out until expiry and captures the account if the owner clicks. Not recommended.

  Slice 01 works under A and B (one row per attempt, nothing replaced). Slice 02 is planned after the answer.
- **OD7** (password reset; **closed 2026-12-03 (v6): the user chose option B, login link only**).
  - There is no password-reset slice in this series; the proposed slice 10 is removed.
  - The D14 email is `Someone tried to sign up with your email; click here to log in.`, with a single link to `/login`. The user approved dropping "or reset your password".
  - Slice 05 is unblocked.
  - Password reset is named as a likely follow-up outside this series (A16, Out of scope).

  The v5 text is kept below for the record.

  D14's email said `click here to log in or reset your password`, but password reset is out of scope (Out of scope list). The options:
  - **A (recommended) Add a password-reset slice to this series** as slice 10, `PRPs/auth-10-password-reset.md`, after 09. It would provide:
    - `GET/POST /password-reset`: the email only, with the D13-style generic response `If this email is eligible, we've sent a password reset link.`;
    - its own token: hashed, single use, `PT1H`, in its own table or a `purpose` column;
    - the same flood limit (A11, the same HMAC key and cap) and the same enumeration rules (A4, D13), via the `email_request` row (kind `PASSWORD_RESET`) and Kafka;
    - `GET/POST /password-reset/confirm` with a new password under the A3 rules.

    Why: it makes D14's sentence true, and it is the owner's only recovery from A16. About 12 tasks.
  - **B Link only to the login page until a reset feature exists.** No new slice. The D14 email would have to drop "or reset your password", because promising a feature that does not exist is misleading. That changes the user's wording, so the user must approve the new text, for example `Someone tried to sign up with your email; click here to log in.`.

  **What works for both options, and is the plan until the user decides:**
  - the D14 email has one link, `<app.public-base-url>/login`, and that page exists from slice 08;
  - under A, slice 10 adds `Forgot your password?` on the login page, so the email's wording becomes true without changing the email;
  - slice 05 builds the email text from one constant, so B is a one-line text change.

  Slice 05 is planned only after the answer.

## Slices
| # | PRP | Ships (what a user or test can check) | Scope | ~Tasks | Depends on | Status | PR |
|---|---|---|---|---|---|---|---|
| 01 | `PRPs/auth-01-account-signup.md` | `GET/POST /signup` (URL only) stores one pending registration per attempt: normalised ASCII email, `{bcrypt}` hash, `created_at`, `expires_at` (+7 days). No `user_account`. Identical response for every address: `302` to `/signup/check-email`, which shows only `If this email is eligible, we've sent a verification link.` (D13). No "already in use" error (D12). A repeat attempt is independent and never changes an earlier one. Validation messages; the password is never echoed or logged. CSRF 403. No link to `/signup` anywhere | V3 `pending_registration`, `AccountRules`, `LengthLimitedPasswordEncoder` + `PasswordEncoder` bean, `PendingRegistration` + repository, `SignUpService.signUp`, `SignUpForm`, `AccountController`, two templates, `.account-form` CSS | 12 | - | draft | |
| 02 | `PRPs/auth-02-confirm-account.md` | `GET /signup/confirm?token=` shows the address, the attempt time and a `Confirm my email` button, and changes nothing. `POST /signup/confirm` (CSRF) creates `user_account` from the token's attempt, once (A6, D11). An address that already has an account gets the same `/signup/confirmed` page and nothing changes. Tokens are per attempt, hashed, last 24 h (never beyond the attempt) and are single use (conditional update). After the confirm transaction returns, the address's attempts and tokens are deleted in a separate `TransactionTemplate` call. This is best effort: a failure is logged by pending ids only and never changes the redirect, with an AC using a failing delete stub. The A13 purge is the backstop. A lock failure retries the confirm once from outside the template; a second one shows the generic error page, with tests stubbing one and two failures (A6). Invalid, expired or used tokens show "This link is invalid or has expired.". The Hibernate SQL error logger is off, with proof. `Referrer-Policy: no-referrer` | V4 `user_account` (`id`, `email` unique, `password_hash`, `created_at`), V5 `confirmation_token` (`pending_registration_id` FK `ON DELETE CASCADE`, `email`, `token_hash` unique, `created_at`, `expires_at`, `used_at`, `invalidated_at`), `UserAccount` + repository, `ConfirmationTokenService.issueFor(attemptId)` / `confirm(token)`, the account insert via `JdbcTemplate` with `DuplicateKeyException` mapped to "already exists" and one retry on a lock failure (A6; not through the `EntityManager`, not `WHERE NOT EXISTS`), controller routes, templates, and an explicit task that updates or removes slice 01's `PendingRegistrationSchemaTest.noUserAccountTableShouldExist` (V4 creates the table) | ~12 | 01 | planned | |
| 03 | `PRPs/auth-03-email-requests-flood-limit.md` | Sign-up claims the per-address slot (60 s, 5 per UTC day, A11) by HMAC key (A12). On success it stores the attempt plus an `email_request` row (`SIGN_UP`, with the attempt's id) in one transaction. A throttled request stores nothing and gets the identical response (bcrypt still computed). The claim commits in its own `READ_COMMITTED` transaction before the store transaction; lock failures mean throttled, and a claimed slot is not refunded (A11). No dispatch yet | V6 `email_request` + `email_send_limit`, `EmailKeyHasher`, `EmailSendLimiter.tryClaim(normalisedEmail)` (`TransactionTemplate` `REQUIRES_NEW` + `READ_COMMITTED`, `JdbcTemplate` seed `INSERT` then conditional `UPDATE`; MySQL locking argued in the PRP, not testable on H2; a test proves the claim runs at `READ_COMMITTED`; seed-first or UPDATE-first chosen and justified by the planner, A11), `EmailRequest` + repository, the `SignUpService` change, properties | ~11 | 02 | planned | |
| 04 | `PRPs/auth-04-kafka-dispatch.md` | After commit and off the request thread (A4), `{"eventId"}` goes to topic `auth.email-requested` (key = event id). The idempotent producer uses `acks=all`. `@KafkaListener` (group `ecommerce-auth-mail`) claims the row (`sent_at`), skips redeliveries, decides the D9 kind and issues tokens for link kinds; no email yet. The in-process transport is the default; `prod` is Kafka (A10, with a test). An embedded-broker round trip and a redelivery test exist. Compose with Kafka (KRaft) | `spring-boot-starter-kafka` + `spring-boot-starter-kafka-test` (Boot BOM: spring-kafka 4.1.2, kafka 4.2.2), publisher (Kafka and in-process, conditional), after-commit executor hand-off, listener and topic beans (conditional), `EmailRequestHandler`, error handler (bounded retries), prod properties + test, `docker-compose.yml` | ~12 | 03 | planned | |
| 05 | `PRPs/auth-05-email-delivery.md` | The handler sends the D9 emails: (1) the per-attempt confirmation link, with the attempt time and the A16 "ignore this email" line; (2) the D14 verified-account email `Someone tried to sign up with your email; click here to log in.` (no token, single link to `/login`; a test proves the account row is unchanged); (3) "no account", used from 06. `SmtpMailGateway` (`app.mail.sender=smtp`, `prod` with `SMTP_*` env vars). The default `LoggingMailGateway` logs only the request id and the email kind, and keeps nothing. Test-only `RecordingMailGateway` (`@TestConfiguration`). The claim is released on send failure (A7). Compose adds Mailpit; the README documents the Kafka + SMTP local run | `spring-boot-starter-mail` (Boot BOM, angus-mail 2.0.5), `MailGateway`, the two gateways, the three email texts with links from `app.public-base-url`, prod properties, compose Mailpit, README | ~11 | 04 | planned | |
| 06 | `PRPs/auth-06-resend.md` | `GET/POST /signup/resend` (URL only): the same claim and request path (`RESEND`) and the identical D13 response for every address (`302` to `/signup/check-email`). The consumer sends one of three emails: a new link for the newest live attempt (pending, A17), the D14 email (verified), or "no account, sign up here" (unknown). `/signup/check-email` and the invalid-link page link to resend | resend form and controller, the `SignUpService` (or `EmailRequestService`) resend method, handler branches, templates | ~8 | 05 | planned | |
| 07 | `PRPs/auth-07-retention-purge.md` | An hourly purge deletes per A13, tested with a fixed `Clock` for each table and boundary | `AuthDataPurgeJob` (`@Scheduled`, cron property), the scheduling config, repository delete queries, tests | ~7 | 06 | planned | |
| 08 | `PRPs/auth-08-login-logout.md` | `GET/POST /login` (form login, `email` + `password`): the session id changes, and the cart and `PlacedOrders` are kept. A wrong password, an unknown email or a **pending** email all give `Invalid email or password.`. The login page shows everyone "Didn't get the confirmation email? Send it again" -> `/signup/resend`. Nothing is stored in the session on failure. `POST /logout` (CSRF) -> new session, cart copied, `PlacedOrders` dropped (D6); `GET /logout` -> 404 | `AccountUserDetailsService`, `SecurityConfig` form login and logout (the `InMemoryUserDetailsManager` is removed, with an explicit task that updates `EcommerceApplicationTests.shouldNotGenerateDefaultSecurityPassword`), a redirect-only failure handler, `CartPreservingLogoutSuccessHandler`, `account/login.html` | ~11 | 07 | planned | |
| 09 | `PRPs/auth-09-login-state-header.md` | The header shows `Log in` / `Sign up` when anonymous, and `Signed in as <email>` + `Log out` when signed in, also on error pages. Signed-in visits to `/login` and `/signup` redirect to `/products`. README and the `SecurityConfig` javadoc describe accounts | `GlobalModelAdvice` / `GlobalExceptionHandler` `currentUserEmail` (A5), `fragments/layout.html`, CSS, redirects, README | ~10 | 08 | planned | |

Status: `planned` -> `draft` -> `approved` -> `in-progress` -> `done` -> `merged` (or `dropped`).

### Notes for the slice planners
- Plan each slice against `main` after the previous slice has merged, and re-verify every `path:line`.
- Pin every new dependency through the Boot 4.1.2 BOM; managed versions were checked on 2026-12-02 (`spring-kafka` 4.1.2, `kafka` 4.2.2, `angus-mail` 2.0.5, `spring-security` 7.1.2). Starters available in the BOM: `spring-boot-starter-kafka`, `spring-boot-starter-kafka-test`, `spring-boot-starter-mail`, `spring-boot-starter-mail-test`. Each needs a D/A entry.
- Pin the Docker images to exact tags checked on Docker Hub: `apache/kafka` in slice 04, `axllent/mailpit` in slice 05. Never use `latest`.
- Slice 04: make every Kafka bean conditional on `app.events.transport=kafka`. The default mode must start without a broker and without connection warnings.

## Gotchas known now
- **No "enabled" mapping is needed any more (v4).** Every `user_account` row is confirmed, so slice 08 keeps `isEnabled()` true and adds no confirmation check. A pending address has no `UserDetails`: `retrieveUser` throws `UsernameNotFoundException`, which `hideUserNotFoundExceptions` (default `true`) turns into `BadCredentialsException`, the same message as a wrong password. The earlier gotcha still describes how the provider works (checked with `javap` on `spring-security-core-7.1.2`: `DefaultPreAuthenticationChecks` runs `isEnabled()` before the password check), but nothing in this series depends on it any more. Do not reintroduce an "unconfirmed" flag on `user_account`.
- **MySQL UPDATE assignment order.** MySQL evaluates single-table `SET` assignments left to right, using values already updated; H2 uses the old values. A11 orders `day_count` before `window_day`, so both databases compute the same result. Keep that order.
- **bcrypt and 72 bytes.** `DelegatingPasswordEncoder.matches` compares only the first 72 bytes, and `encode` throws above 72 bytes. `LengthLimitedPasswordEncoder` guards `matches` (slice 01).
- **Hibernate SQL error logger.** It logs the database message of a failed statement at WARN, and for a unique-key violation that message contains the email. The logger is `org.hibernate.orm.jdbc.error` (`SQLExceptionLogging`, hibernate-core 7.4.13). Slice 02 turns it off when `user_account` and its unique email key arrive, and proves the need with a failing log assertion first. Slice 01 has no unique email key.
- **The token is in the URL** (slice 02). No third-party resources, `Referrer-Policy: no-referrer`, and never written to logs, exception messages, flash attributes or the session.
- The `prod` session cookie is `Secure` (`src/main/resources/application-prod.properties:5`), so login in `prod` needs HTTPS.
- `SimpleUrlAuthenticationFailureHandler` stores the exception in the session, and since Spring Security 6.5 it can carry the credentials. Slice 08 uses a redirect-only failure handler.

## Out of scope for the whole series
- Checkout requiring login, orders linked to accounts, order history (A8).
- Password reset (OD7 closed: not in this series; the likely follow-up after it, A16), password change, account deletion, remember-me, account lockout or login throttling, CAPTCHA, IP-based rate limiting.
- Spring Session, JWT, OAuth/social login.
- `thymeleaf-extras-springsecurity` (A5).
- Internationalised email addresses (A2).
- Kafka security (SASL/TLS), schema registry, a dead-letter topic UI, and production Kafka/SMTP provisioning.
- Any change to `origin/feature/login-01-account-store` or PR #11 (D1, OD1).

## Log
- 2026-12-02: roadmap created from the user's request ("login and logout using session, Kafka to send the confirmation email, the user confirms on email") and decisions D1-D5. Cut into 7 slices instead of the suggested 4 (OD4), for these reasons:
  - token/confirm, email sending and the Kafka transport are each about 11-12 tasks with their RED tasks;
  - resend must exist before login links to it (D2);
  - the visible header is split from login so that each stays at or under 12 tasks.

  Slice 01 drafted as `PRPs/auth-01-account-signup.md` (status `draft`), branch `feature/auth-01-account-signup` from `main` 3a5cc11. Baseline on 3a5cc11: `.\mvnw.cmd -B -ntp clean verify` -> 238 tests, 0 failures, `You have 0 Checkstyle violations.`, `BugInstance size is 0`, BUILD SUCCESS (about 53 s, JDK 21.0.12).
- 2026-12-02: user correction applied before hand-off. The series coexists with the `login` series and does not supersede it or close PR #11. The overlap (V3 and the account classes) is recorded as open decision OD1, without a recommendation.
- 2026-12-02 (v2, review round 1 NEEDS_CHANGES): changes applied; status stays `draft`, and OD1 stays open with no recommendation.
  - R2: Kafka is the mandatory `prod` path (new A10). `application-prod.properties` sets `app.events.transport=kafka`, a test asserts it, and the compose run documents Kafka. In-process is only the default for tests and broker-less local runs. Slices 03 and 04 are swapped (03 Kafka confirmation request with a fake mail gateway, 04 SMTP and Mailpit), so no `main` state sends email outside Kafka in `prod`.
  - R6: A4 now requires dispatch after commit and off the request thread, with an AC in slices 03 and 05.
  - R7: V4 gets `created_at`. The resend cooldown uses a request-side `confirmation_requested_at` claimed by an atomic conditional update (new A11), not the newest token.

  Slice 01 is revised to v2 (JDK 21 prefix on every command, jspecify `@Nullable`, binder and `toString` tests, A5 proof, AC8 setup).
- 2026-12-02 (v3, review round 2 NEEDS_CHANGES, last round): changes applied; status stays `draft`, and OD1 stays open with no recommendation.
  - N1: the `confirmation_requested_at` migration (V5) and the atomic claim move from slice 05 to slice 03, the first slice that dispatches. Both sign-up dispatches (new account, OD3 repeat) use the claim, and slice 05 reuses it. A9 and A11 are updated: a `POST /signup` loop can no longer send unlimited emails once SMTP lands in 04.
  - N2: `MailGateway`, the gateways and the link text move to slice 04. Slice 03's consumer only issues the token (03 is about 12 tasks, 04 about 11, 05 about 8).
  - N3: there is no recording fake in main code. The main default `LoggingMailGateway` logs only the account id and keeps nothing; `RecordingMailGateway` is a test-only bean.
  - N6: A1 now places the login types in slice 06.
  - N7: the claim binds `:threshold = Instant.now(clock).minus(cooldown)`, computed in Java, instead of SQL date arithmetic (`app.auth.confirmation-request-cooldown=PT60S`).

  Slice 01 is revised to v3 (N4: a passing A5 proof is a PLAN_DEFECT; N5: AC4 test-plan count).
- 2026-12-02 (v4, user scope change after round 3 passed): status stays `draft`; OD1's decision text is unchanged, with only a factual note on the new file names.
  - A) **Pending registration.** D2 is revised: no `user_account` before confirmation. `email_confirmed_at`, the "please confirm" login check and the enabled-before-password workaround are dropped. Login for a pending address gives the generic message, and the login page shows a resend link to everyone.
  - B) **Always email.** New D9 (with A15 for resend to a confirmed account). The consumer, not the request thread, decides which email to send.
  - C) **Idempotency and flood protection.** New D10:
    - an event id points at an `email_request` row, claimed via `sent_at` (A7);
    - an idempotent producer with `acks=all` (A10);
    - a per-address cooldown and daily cap keyed by HMAC (A11, A12).
  - Retention and purge are defined (A13, slice 07).
  - Pre-account takeover: OD6 is new, with option A recommended; slice 02 waits for the answer. OD2 and OD3 are updated (mostly or fully decided). OD4 now counts 9 slices.
  - Re-sliced into 9: 01 pending sign-up, 02 confirm creates the account, 03 request rows and flood limit, 04 Kafka dispatch and idempotent consumer, 05 email delivery, 06 resend, 07 purge, 08 login/logout, 09 header. The flood limit (03) lands before the first dispatch (04).
  - Slice 01 is revised to v4 with the same file and branch: the slug `account-signup` still describes signing up for an account.
- 2026-12-03 (v5, user answers to the v4 questions plus a new "prevent account enumeration" requirement): status stays `draft`; OD1 is unchanged.
  - **OD6 closed with option B (new D11).** Multiple pending sign-ups are allowed. Each attempt gets its own token and its own email, and confirming creates the account from that attempt's hash. Confirming also deletes all the address's attempts and tokens (`ON DELETE CASCADE`). A token for an address that already has an account changes nothing and shows the same confirmed page. D4 got a v5 note: tokens are per attempt, and a token never outlives its attempt.
  - **Accepted risk (new A16)** for clicking an attacker-triggered link. The mitigations need no password field: the attempt time and an "ignore this email" line in every link email, the address and attempt time on the confirm page, and a POST `Confirm my email` button (A6 rewritten). OD2 is closed accordingly.
  - **New D12** ("never an 'already in use' error"). It records the tension with the user-kept daily cap: a stranger can spend the owner's 5 requests for the day.
  - **Generic response (new D13).** Sign-up and resend always end on `/signup/check-email` with only `If this email is eligible, we've sent a verification link.`, identical for new, pending, verified, unknown and throttled addresses.
  - **Verified-account email (new D14).** For a verified address, sign-up and resend send `Someone tried to sign up with your email; click here to log in or reset your password.`. It has no token, uses the same limit and idempotency, and never touches the account. It replaces the v4 "already have an account" email; A15 is closed.
  - **New OD7 (password reset).** The recommendation is option A, a new proposed slice 10. Until the user answers, the D14 link points to `/login`, which works for both options. Slice 05 waits for OD7.
  - **Resend (new A17).** A resend for a pending address binds the new token to the newest live attempt. This is an assumption the user may change.
  - A11 (5 per UTC day plus 60 s, shared) and A12 (HMAC-SHA256, `AUTH_EMAIL_KEY_SECRET`) are marked as user decisions.
  - `email_request` gains `pending_registration_id` (A7). The slice 02, 03, 05 and 06 rows are updated. OD3 is closed. OD5 is noted as never having existed.
  - Slice 01 is revised to v5: the D13 check-email text, an AC8 identical-body check, and "each attempt is independent" wording.
- 2026-12-03 (v6, user answers to the v5 questions): status stays `draft`; OD1 is unchanged.
  - **OD7 closed with option B, login link only.** The proposed slice 10 (password reset) is removed. D14's email is now `Someone tried to sign up with your email; click here to log in.`, with a single link to `/login` (the user approved dropping "or reset your password"). Slice 05 is unblocked. Password reset is out of scope and named as a likely follow-up outside this series.
  - **A16 updated.** Until a reset feature exists, the owner has no self-service recovery from the accepted takeover risk; the only fix is manual operator work.
  - **New A18 (accepted risk).** The shared limit (5 per address per UTC day plus a 60 s cooldown, A11) lets a stranger block one address's emails for up to a UTC day. The user accepts this. D12's "tension" note now points to A18.
  - **A17 decided.** A resend binds a new link to the newest live attempt, and other attempts' links stay valid until they expire.
  - OD4 stays at 9 slices. The slice 01 PRP gets a v6 Revision log entry; its content needs no change, since it neither shows nor sends the D14 email.
- 2026-12-03 (v7, review round 1 of the new loop, NEEDS_CHANGES F1-F7): status stays `draft`; OD1 is unchanged.
  - **F1, the A11 flood limit and row 03.** "UPDATE, else INSERT, duplicate = throttled" could deadlock on MySQL (gap lock plus insert-intention lock) and turn into a 500. The claim now runs in its own `REQUIRES_NEW` + `READ_COMMITTED` transaction before the store transaction: always a seed `INSERT` (duplicate ignored), then the conditional `UPDATE`, where 1 row means claimed. Lock failures (`40001`, 1213, 1205) mean throttled, and a claimed slot is not refunded. `INSERT ... ON DUPLICATE KEY UPDATE` was rejected, with the reasons stated, because affected-row counts differ between Connector/J and H2. The MySQL locking is argued in the PRP, not tested on H2.
  - **F2, A4 and D13.** The overclaim "same work for every address" is removed. The request-thread work does not depend on account state, and the claim always runs the same two statements. The remaining throttled and duplicate-key timing difference is an accepted residual that reveals only recent request activity. D13 now says the *response*, not the timing, is identical.
  - **F3, A6, D11 and row 02.** The account insert goes through `JdbcTemplate`, with `DuplicateKeyException` meaning "already exists" and one retry on a lock failure. The `EntityManager` (which marks the transaction rollback-only) and `WHERE NOT EXISTS` (deadlocks on MySQL) are both ruled out. Deleting the address's attempts and tokens moves to its own transaction after the confirm commits, to avoid a lock-order deadlock.
  - **F4, D9 and A7.** A precedence rule is added: verified account, then live attempt, then unknown; expired-but-unpurged attempts count as absent. A7 records that slice 04 marks `sent_at` while sending nothing, and why that is acceptable.
  - **F5, row 02.** Its scope now includes updating or removing slice 01's `noUserAccountTableShouldExist`.
  - **F7.** The `LoggingMailGateway` wording is unified as "the request id and the email kind".
  - **F6** is fixed in the slice 01 PRP (v7).
- 2026-12-03 (v8, the reviewer's four remaining notes after the v7 review PASSED): roadmap only. The user approved slice 01, and its PRP is not touched by this revision. Status stays `draft`; OD1 is unchanged.
  - **R1, A11 step 3.** The deadlock cause is corrected: on MySQL, two concurrent requests for an address whose limit row already exists are enough, because each seed `INSERT`'s duplicate check holds an S lock that must be upgraded to X for the `UPDATE`. The outcome (fail closed, throttled, the same 302) is unchanged.
    - UPDATE-first under `READ COMMITTED` is offered as an option; the slice 03 planner chooses.
    - `READ_COMMITTED` needs `JpaTransactionManager` with `HibernateJpaDialect`, and slice 03 must prove the isolation with a test.
    - Row 03 is updated to match.
  - **R2.** "Best effort right after commit (A6); the A13 purge is the backstop" is added to the Goal (item 2), D4, D11, the A13 table and A14. D11 now says other tokens "can no longer create or change an account".
  - **R3, A6.** The confirm retry re-runs the `TransactionTemplate` from a non-transactional method. A second lock failure shows the generic error page through `GlobalExceptionHandler`, and nothing logged contains the token or the email. The slice 02 tests stub one and two lock failures.
  - **R4, A6 and row 02.** The cleanup is a separate `TransactionTemplate` call after the confirm returns (or `REQUIRES_NEW` from `afterCommit`). Its exception is caught, logged by pending ids only, and never changes the redirect to `/signup/confirmed`. Slice 02 gets an AC with a failing delete stub.
