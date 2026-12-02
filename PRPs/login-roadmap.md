---
series: login
title: User sign-up, login and logout with checkout requiring login (database users, HTTP session)
base_branch: main
created: 2026-12-01
---

# Roadmap: User sign-up, login and logout with checkout requiring login (database users, HTTP session)

## Goal
Add customer accounts to the server-rendered ecommerce-app. A shopper can sign up with an email and a password. The account is stored in the database: a Flyway migration `V3`, a JPA entity and a bcrypt hash. The shopper can then log in and log out. Authentication lives in the normal container HTTP session (Spring Security `HttpSessionSecurityContextRepository`).

Guests can still browse and use the session cart, but checkout needs a signed-in user. An anonymous visitor who opens checkout is sent to `/login` and, after logging in, comes back to checkout with the cart kept. Logout ends the session but keeps the cart contents.

The series replaces the deleted login series (integration delivery on `feature/login`). It re-implements that series' reviewed and proven design from `main`, in trunk slices and under TDD. Every slice starts from a `main` that already has CI and the Checkstyle/SpotBugs/JaCoCo gates (`PRPs/quality-01-static-gate.md`).

## Decisions shared by all slices
- **D1** (user decision) Users and bcrypt password hashes are stored in the database:
  - Flyway `V3__create_user_account.sql` creates table `user_account`.
  - JPA entity `UserAccount`.
  - A custom `UserDetailsService` over JPA (from slice 03).

  Authentication is kept in the normal container HTTP session through `HttpSessionSecurityContextRepository`. Spring Session JDBC is not used.
- **D2** (user decision) Self-service sign-up page, plus login and logout.
- **D3** (user decision) Checkout requires login. Guests can still browse (`/`, `/products`, `/products/{id}`) and use the cart (`/cart` and the cart POSTs). `GET /checkout` and `POST /checkout` require an authenticated user. An anonymous visitor who opens checkout is redirected to `/login`. After login the visitor goes back to checkout (saved request) with the cart kept.

  Access to the order confirmation stays session-based (`PlacedOrders`, `src/main/java/com/example/ecommerce/order/PlacedOrders.java`), see A12. This changes existing behaviour: the existing checkout tests that run anonymously are switched to an authenticated user in slice 05 (A15).
- **D4** (user decision) Logout keeps the cart contents (product id -> quantity) in the new session. The old session is invalidated (new session id) and the security context is cleared. `PlacedOrders` is not carried over.
- **D5** (user decision) Generic error messages:
  - Duplicate email on sign-up: the page re-renders (`200`, view `account/signup`) with the global (not field) error `Could not create an account with these details.`. The password is cleared and nothing is saved. No wording reveals that the email exists.
  - Login failure: `Invalid email or password.` (the same text for a wrong password and for an unknown email).
- **D6** (user decision) Trunk only (prp-format "Branching: trunk only"):
  - Every slice branches from `main` as `feature/login-NN-<slug>` and opens its PR into `main`. No integration branch, no stacked branches.
  - `main` must be shippable after every slice. Unfinished entry points stay hidden: no link to `/signup` or `/login` and no Log out button until slice 04.
  - Checkout never requires login before login is usable and linked (slice 05 comes after slice 04).
- **D7** (user decision) Every slice follows the same rules:
  - TDD: a RED task `T<n>.0` for every phase that changes behaviour (prp-format rule 4).
  - The `static` Commands row (`.\mvnw.cmd -B checkstyle:check spotbugs:check`, or the exact form `PRPs/quality-01-static-gate.md` puts on `main`) in every phase Verify, with 0 findings (rule 13).
  - The AC "the CI check is green on this PR" (rule 12). The pipeline comes from quality slice 01, so login slices add no CI task.
  - Once quality slice 02 (`PRPs/quality-02-sonarcloud.md`) has merged, every later login PR must also pass the SonarQube Cloud Quality Gate. That gate includes coverage and duplication on new code.
- **A1** (assumption) Password policy:
  - 8 to 72 characters and at most 72 bytes in UTF-8 (bcrypt only uses the first 72 bytes).
  - No composition rules. The password is never trimmed.
  - `LengthLimitedPasswordEncoder` makes `matches` return `false` for a null password or one over 72 bytes, so an over-long password at login gives `/login?error`, never a 500.

  Impact if wrong: change `UserAccount.MAX_PASSWORD_BYTES`, the `SignUpForm` annotations and the messages. No schema change.
- **A2** (assumption) Email normalisation:
  - `trim()` then `toLowerCase(Locale.ROOT)`, on sign-up and on the login lookup.
  - At most 254 characters. Format checked with `@Email`.
  - Uniqueness (`uk_user_account_email`) is on the normalised value.

  Impact if wrong: users who rely on case-sensitive local parts would collide; a different unique key would be needed.
- **D9** (user decision, accepted 2026-12-01; was A3; resolves earlier review note R1) Emails are restricted to printable ASCII without spaces. Sign-up rejects anything else with `Email is invalid`. Reason: Java lowercases, but MySQL 8's default collation `utf8mb4_0900_ai_ci` ignores accents and case. Without the restriction, `josé@x.com` and `jose@x.com` would be distinct in H2 tests but would collide on the MySQL unique key, a difference the H2-based test suite cannot see. With ASCII-only lowercase values, the MySQL collation and a binary comparison agree, so H2 tests prove the real behaviour. The V3 DDL stays portable (no `COLLATE` clause that H2 might reject).

  Consequence: users with internationalised (non-ASCII) addresses cannot sign up. Supporting them later needs a MySQL-only migration that sets `utf8mb4_bin` on `user_account.email` (for example through a profile-specific Flyway location) plus a MySQL-backed test.
- **A4** (assumption) Table `user_account` (`user` is reserved in H2 and MySQL). Every account gets the single authority `ROLE_USER`. No role column and no `enabled` column.

  Impact if wrong: add columns in a later migration. Rename the table only before the first production deployment.
- **A5** (assumption) Login form: the username field is named `email` (`usernameParameter("email")`). The principal name is the stored normalised email.

  Impact if wrong: rename the field in the template and the config.
- **A6** (assumption) Redirects:
  - Login success uses `defaultSuccessUrl("/products")` with `alwaysUse = false`. A saved GET request (from slice 05: `GET /checkout`) wins, otherwise the user goes to `/products`.
  - Login failure goes to `/login?error`, through a redirect-only failure handler (A9).
  - Logout goes to `/login?logout`.
  - Sign-up success goes to `/products` with the flash `Your account has been created.` in slices 02-04. From slice 05 the user is signed in automatically and goes to the saved checkout request if there is one, otherwise to `/products` with the flash `Your account has been created. You are now signed in.`
  - From slice 04, signed-in visits to `GET /login` or `GET /signup` go to `/products`.

  Impact if wrong: change the URLs in `SecurityConfig` and `AccountController` and their tests.
- **A7** (assumption) Messages:
  - The logout message is `You have been logged out. Your cart has been kept.`
  - The login page shows no extra "log in to check out" message when it is reached from the checkout redirect.
  - The cart page's `Proceed to checkout` link (`src/main/resources/templates/cart/view.html:69`) is unchanged for guests.

  Impact if wrong: text-only changes in templates and tests.
- **A8** (assumption) Login keeps Spring Security's default session-fixation protection, `changeSessionId`. The session id changes and every attribute is kept, so the cart, `PlacedOrders` and a saved request survive login. Programmatic sign-in after sign-up (slice 05) rotates the session id with `HttpServletRequest.changeSessionId()` and drops the CSRF token. It also saves the `SecurityContext` explicitly through a `SecurityContextRepository` bean.

  Impact if wrong: the cart is lost on login. Slice 03 and slice 05 tests catch it.
- **A9** (assumption) A failed login stores nothing in the session. The redirect-only `failureHandler` replaces `failureUrl(...)`. Reason: `SimpleUrlAuthenticationFailureHandler` saves the exception as `SPRING_SECURITY_LAST_EXCEPTION`, and since Spring Security 6.5 that exception can carry the submitted credentials. No raw password or hash appears in any serialized session attribute, which the tests check by serialization.

  Impact if wrong: none functionally.
- **A10** (assumption) Only `POST /logout` with a valid CSRF token logs out. `GET /logout` reaches MVC, has no handler and gives the 404 page.

  Impact if wrong: none for security.
- **A11** (assumption) The checkout gate:
  - It covers `/checkout` only (GET and POST). The cart, the catalog and `/orders/{n}/confirmation` stay public.
  - Spring Security's default request cache saves only GET requests. An anonymous `GET /checkout` is saved. After login the redirect target is `/checkout?continue`: since Spring Security 6 `HttpSessionRequestCache` adds the `continue` parameter, and `CheckoutController` ignores it.
  - An anonymous `POST /checkout` (for example after a session timeout in the middle of the form) is redirected to `/login` and is not saved. Card data is never stored in the session. After login that user lands on `/products`, and the cart is still there.

  Impact if wrong: a saved POST would put card data in the session. Do not change this without a security review.
- **A12** (assumption) Order confirmation stays session-based through `PlacedOrders`. It is not tied to the account, because orders linked to accounts are out of scope. A confirmation placed in a session survives login (A8) and is lost on logout (D4).

  Impact if wrong: a later series links orders to accounts.
- **A13** (assumption) The checkout form's `email` field stays independent of the account email. It is not pre-filled or locked, and the order is not linked to the account.

  Impact if wrong: a later slice pre-fills it.
- **A14** (assumption) The earlier project decision forbids `thymeleaf-extras-springsecurity`. The current user therefore reaches templates as the model attribute `currentUserEmail` (String or null). `GlobalModelAdvice` sets it for controller views, and `GlobalExceptionHandler.view(...)` (`src/main/java/com/example/ecommerce/web/GlobalExceptionHandler.java:33-38`) sets it for its error views, because `@ModelAttribute` advice does not apply to `@ExceptionHandler` views. Both get the value from `AccountSession.currentEmail()`, without a database query.

  Impact if wrong: none (the dependency stays forbidden).
- **A15** (assumption, existing tests) No pre-existing test file changes in slices 01, 02 and 04. Slice 03 updates `src/test/java/com/example/ecommerce/EcommerceApplicationTests.java`: exactly one `UserDetailsService`, which is `AccountUserDetailsService`, once the empty `InMemoryUserDetailsManager` (`src/main/java/com/example/ecommerce/config/SecurityConfig.java:27-33`) is removed.

  Slice 05 switches the anonymous checkout tests to an authenticated user: `src/test/java/com/example/ecommerce/checkout/CheckoutFlowIntegrationTest.java` (the `checkoutPost` helpers at `:90-118`, plus the `GET /checkout` calls), `src/test/java/com/example/ecommerce/checkout/CheckoutGatewayErrorIntegrationTest.java` (which uses `checkoutPost` at `:76`) and `src/test/java/com/example/ecommerce/cart/CartControllerTest.java:280`. This happens in the same phase and commit as the `/checkout` rule, so the suite stays green after every commit. Only the authentication setup changes; every existing assertion is kept. `CheckoutConcurrencyTest` calls the service directly and is unaffected.

  Impact if wrong: the slice-05 plan must list any other test that reaches `/checkout` anonymously.
- **A16** (assumption) `SpotBugs` may report `EI_EXPOSE_REP2` on the session-scoped `Cart` proxy injected into `CartPreservingLogoutSuccessHandler` (slice 03), and on `AccountSession` injected into controllers or advice (slices 04-05). These are the same kind as the reviewed exclusions of quality D4 (Spring-injected collaborators). A slice may add exact class + field `Match` entries to `spotbugs-exclude.xml` only with its own A entry and reason (quality A2, rule 13). Package-wide matches are never allowed.

  Impact if wrong: none (no finding, no entry).
- **A17** (assumption) The series keeps the slice-01 names of the deleted series, so the proven design carries over:
  - Package `com.example.ecommerce.account`.
  - `UserAccount`, with static `MAX_PASSWORD_BYTES`, `normalizeEmail` and `passwordTooLong`.
  - `UserAccountRepository` (`findByEmail`, `existsByEmail`), `LengthLimitedPasswordEncoder`, `DuplicateEmailException`, `AccountService.register`, `SignUpForm`, `AccountController`.
  - `AccountUserDetailsService`, `CartPreservingLogoutSuccessHandler`, `AccountSession` (`currentEmail`, and `signIn` from slice 05).
  - Templates `templates/account/signup.html` and `templates/account/login.html`. CSS classes `.account-form` and `.account-nav`.

  Impact if wrong: later slices rename on top of merged code.
- **A18** (assumption, interim states on `main`) These states are deliberate and consistent:
  - After 01: nothing is visible. The table and the service exist, proven by tests.
  - After 02: `/signup` works by URL only. Nothing links to it, and nobody can log in.
  - After 03: `/login`, `POST /login` and `POST /logout` work by URL only. Nothing links to them, signing in has no visible effect, and checkout is still open to guests.
  - After 04: the header shows the account links and the Log out button. Login is optional and checkout is still open to guests.
  - After 05: checkout requires login, and sign-up signs the user in.

  `README.md` (`:13`, `:90` say "CSRF and headers only" and "no accounts") is updated in slice 03 for accounts and in slice 05 for the checkout gate. The `SecurityConfig` javadoc (`SecurityConfig.java:10-13`) is rewritten whenever the chain changes (03, 05).

  Impact if wrong: an earlier slice exposes a half-finished flow. The hidden-entry-point ACs of 02 and 03 check this.
- **D8** (user decision, accepted 2026-12-01; was A19) The series is cut into 5 slices as in the Slices table, not the 4 suggested ones. The proven sign-up slice of the deleted series already used 12 tasks without RED tasks; the TDD RED tasks (one per behaviour phase) push sign-up alone to about 14. So the account store (data, encoder, service) is an enabling slice 01, and the sign-up page is slice 02. The suggested polish slice is spread out: the redirect away from `/login` and `/signup` goes to 04, and auto-login after sign-up goes to 05, where it completes the checkout return flow.

  Note: 01 and 02 cannot be merged without breaking the 12-task limit. Only 04 and 05 could be re-cut.
- Operational fact: the `prod` profile sets the session cookie `Secure` (`src/main/resources/application-prod.properties:5`), so login in `prod` needs HTTPS. Runtime evidence uses the default profile (local H2, fake payment gateway).

## Slices
| # | PRP | Ships (what a user or test can check) | Scope | ~Tasks | Depends on | Status | PR |
|---|---|---|---|---|---|---|---|
| 01 | `PRPs/login-01-account-store.md` | Enabling slice, proven by tests. Flyway applies V3. `AccountService.register` stores a normalised, ASCII-only email with a `{bcrypt}` hash, and rejects duplicates (also a concurrent duplicate through the unique key) with `DuplicateEmailException`. The `PasswordEncoder` bean is `LengthLimitedPasswordEncoder` (no exception over 72 bytes). No UI or route change; all existing tests unchanged | P1 RED + `V3__create_user_account.sql`, `UserAccount`, `UserAccountRepository`, `LengthLimitedPasswordEncoder`, `PasswordEncoder` bean in `SecurityConfig` (chain and `InMemoryUserDetailsManager` untouched). P2 RED + `DuplicateEmailException`, `AccountService`. P3 test-writer | 12 | `quality-01-static-gate` merged into `main` | done | https://github.com/aplintell/ecommerce-app/pull/11 |
| 02 | `PRPs/login-02-signup.md` | `GET/POST /signup`, by URL only: validation messages, generic duplicate error (D5), CSRF 403, password never echoed, flash `Your account has been created.` on `/products`. No page links to `/signup` or `/login`; the header is unchanged. No secret in the serialized session | P1 RED + `SignUpForm`, `AccountController` (sign-up only), `account/signup.html`, `.account-form` in `app.css`. P2 test-writer (hidden entry point, session serialization, CSRF) | 7 | 01 | planned | |
| 03 | `PRPs/login-03-login-logout.md` | By URL only: `/login` page, `POST /login` signs in (session id rotated, cart and confirmations kept), generic `/login?error` (also for unknown email and over-long password), redirect-only failure handler (nothing in the session). Cart-preserving `POST /logout` -> `/login?logout` (D4). `GET /logout` gives 404. Still no links; checkout still open to guests. README and javadoc describe accounts | P1 RED (incl. the `EcommerceApplicationTests` update) + `AccountUserDetailsService`, `SecurityConfig` form login (`InMemoryUserDetailsManager` removed, javadoc), `AccountController` `GET /login`, `account/login.html`. P2 RED + `CartPreservingLogoutSuccessHandler`, logout config (`invalidateHttpSession(false)`), README. P3 test-writer (no credentials or hash in the session, CSRF 403, hidden entry points) | 11 | 02 | planned | |
| 04 | `PRPs/login-04-accounts-visible.md` | The header shows `Log in` / `Sign up` when anonymous, and `Signed in as <email>` + `Log out` (CSRF POST form) when signed in, also on 404 pages. The login and sign-up pages link to each other. Signed-in visits to `/login` and `/signup` go to `/products`. Login is still optional | P1 RED + `AccountSession.currentEmail`, `GlobalModelAdvice` and `GlobalExceptionHandler` `currentUserEmail`, `fragments/layout.html` header nav, `.account-nav` CSS (its own Log out colour, since `.link-button` is red). P2 RED + `AccountController` redirect for signed-in users, links in `login.html` and `signup.html`. P3 test-writer | 11 | 03 | planned | |
| 05 | `PRPs/login-05-checkout-requires-login.md` | An anonymous `GET /checkout` goes to `/login`; after login the user returns to `/checkout?continue` with the cart kept. An anonymous `POST /checkout` goes to `/login`, with nothing saved. Signed-in checkout works end to end. Sign-up signs the user in (session id and CSRF token rotated) and returns to a saved checkout, otherwise to `/products` with `Your account has been created. You are now signed in.` README and javadoc describe the gate | P1 RED (new gate tests, plus the existing checkout tests switched to an authenticated user, A15) + `SecurityConfig` `/checkout` authenticated. P2 RED + `SecurityContextRepository` and `CsrfTokenRepository` beans wired into the chain, `AccountSession.signIn`, `AccountController` auto-login using the request cache. P3 docs (README, `SecurityConfig` javadoc; config-only, no RED). P4 test-writer (no secrets after auto-login, full regression) | 11 | 04 | planned | |

Status: `planned` -> `draft` -> `approved` -> `in-progress` -> `done` -> `merged` (or `dropped`).

Notes for the slice planners:
- Plan each slice against `main` after the previous slice has merged. Re-verify every path and line cited here. The line references are at `d108ebb0141cddeb6613fcff4f493e51ed6a81df` and will move when quality slice 01 merges.
- Reuse the reviewed contracts and gotchas of the deleted series. The design is proven (the deleted slice 01 passed 241 tests, 9/9 ACs, a clean review and 0 Checkstyle/SpotBugs findings), but every slice is re-implemented from `main` test-first. Do not copy that series' integration-branch fields, its optional-login decision (old D3) or its duplicate-email field error (old A3).
- Slices 03 and 05 change `SecurityConfig` and are the most security-sensitive. Each keeps CSRF on, uses the lambda DSL only (Spring Security 7.x as resolved by Boot 4.1.2; confirm with `.\mvnw.cmd dependency:tree`), and keeps exactly one `UserDetailsService` bean.
- If a detailed plan exceeds 12 tasks, re-cut it here before writing the PRP:
  - 03: the README task moves to 04.
  - 05: auto-login after sign-up (its P2) becomes a slice 06 that depends on 05. The checkout gate stays in 05. Until 06 merges, a new user who signs up from the checkout redirect logs in once by hand and is still returned to checkout, because the saved request stays in the session.

## Out of scope for the whole series
- Orders linked to accounts, order history, pre-filling checkout from the account.
- Remember-me, account lockout or brute-force throttling, password reset, email verification, password change, account deletion.
- Spring Session JDBC or any persisted session store.
- `thymeleaf-extras-springsecurity` (forbidden by the project's earlier decision).
- Roles or authorization rules beyond the single `ROLE_USER`; admin pages.
- A persisted cart, or merging carts across devices or sessions.
- A "confirm password" field, password strength meters, CAPTCHA.
- Internationalised (non-ASCII) email addresses (D9).
- Reusing the deleted series' branches or PR (`feature/login`, `feature/login-01-signup`, PR #7). Closing them is a user action. The quality roadmap's D9 step "merge `main` into `feature/login`" no longer applies to this series.

## Log
- 2026-12-01: roadmap created. It replaces the deleted `login` series (the 4-slice roadmap of 2026-11-30 with integration delivery on `feature/login`, whose slice 01 was done as PR #7 but never merged into `main`). The series is re-planned for trunk delivery (D6) with checkout requiring login (D3, new), cart-preserving logout (D4), generic errors (D5), TDD, static checks, CI and Sonar (D7). It is cut into 5 slices (A19). Slice 01 will be planned in detail after `PRPs/quality-01-static-gate.md` has merged into `main`. All slices `planned`.
- 2026-12-01: user accepted the 5-slice cut (D8) and ASCII-only email (D9).
- 2026-12-01: order decided by the user (1A): quality slice 02 (SonarQube Cloud) is planned and merged before login slice 01, so every login slice is scanned from its first PR.
- 2026-12-02: slice 01 planned in detail as `PRPs/login-01-account-store.md` (status `draft`) against `main` 3a5cc11, with quality-01 and quality-02 merged. It has 12 tasks (P1 6, P2 3, P3 3), not the ~10 estimated earlier; the row now says 12 (review round 1). Corrections and refinements:
  - **A1 correction**, verified against the Spring Security 7.1.2 jar. `DelegatingPasswordEncoder.matches` does not throw above 72 bytes: it silently compares only the first 72 bytes, so `"a"` x 73 matches the hash of `"a"` x 72. Only `encode` throws (`IllegalArgumentException`, "password cannot be more than 72 bytes"). The `LengthLimitedPasswordEncoder.matches` guard is therefore a security control against prefix matches, not a way to avoid a 500. Slice 03's outcome (`/login?error`) is unchanged.
  - `AccountService.register` enforces the domain invariants itself, as defence in depth: the email after normalisation must be non-empty, at most 254 characters and printable ASCII without spaces (D9), and the password 8 to 72 characters and at most 72 bytes. It throws `IllegalArgumentException` with fixed messages that never echo the input. The `@Email` format check stays in slice 02's `SignUpForm`.
  - The concurrent duplicate is proven in two deterministic halves: a unique-key test, and a mocked test that maps the `DataIntegrityViolationException` from `saveAndFlush`. A real two-thread race test is out of scope, because the losing thread's exception type depends on H2 locking and timing.
  - `DuplicateEmailException` is top-level (A17) and does not chain the SQL cause, because the cause's message contains the email.
- 2026-12-02: slice 01 PRP v2/v3 after review rounds 1-2. The concurrent duplicate is now proven in three deterministic parts: the unique-key test, the mocked mapping test, and a real-repository mapping test. The last one proves that a real unique-key violation from the real Spring Data repository is translated to `DataIntegrityViolationException` and mapped by `register` to `DuplicateEmailException`, with the row and the hash unchanged. Status stays `draft`.
- 2026-12-02: slice 01 v3 approved by the user (review round 3 PASS, confidence 8/10).
- 2026-12-02: slice 01 done; draft PR #11 into main; CI green (5 rows) and Sonar gate OK.
