---
series: login
title: User sign-up, login and logout (database users, HTTP session)
base_branch: main
delivery: integration
integration_branch: feature/login
created: 2026-11-30
---

# Roadmap: User sign-up, login and logout (database users, HTTP session)

## Goal
Add optional customer accounts to the server-rendered ecommerce-app. A shopper can sign up with email and password (stored in the database as a bcrypt hash through a new Flyway migration `V3` and a JPA entity), log in and log out. Authentication lives in the normal container HTTP session (Spring Security `HttpSessionSecurityContextRepository`). Login is optional: every page, the session cart and guest checkout keep working exactly as today. Logging out ends the session but keeps the cart contents. After sign-up the shopper is signed in automatically. The work replaces the over-limit single PRP `PRPs/user-login-logout.md` (25 tasks, reviewed PASS 8/10), whose reviewed decisions, contracts and tests are reused slice by slice.

## Decisions shared by all slices
- **D1** (user decision) Users and password hashes are stored in the database: Flyway migration `V3__create_user_account.sql`, JPA entity `UserAccount`, and (from slice 02) a custom `UserDetailsService` over JPA. Authentication is kept in the container HTTP session via `HttpSessionSecurityContextRepository`. Spring Session JDBC is not used.
- **D2** (user decision) Self-service sign-up page (email + password, hashed with bcrypt through the delegating `PasswordEncoder`), plus login and logout.
- **D3** (user decision) Login is optional. No URL requires authentication (`anyRequest().permitAll()` stays in every slice). Guest browsing, cart and guest checkout behave exactly as today; existing guest tests keep passing unchanged in every slice.
- **D4** (user decision) The cart is kept after logout: only the cart contents (product id -> quantity) are copied into the post-logout session. The old session is still invalidated (new session id), the security context is cleared, and `PlacedOrders` (order-confirmation access) is not carried over.
- **D5** (user decision) No `thymeleaf-extras-springsecurity` (forbidden by `PRPs/ecommerce-web-app.md:146`). The current user reaches templates as the model attribute `currentUserEmail` (`GlobalModelAdvice`, and `GlobalExceptionHandler` for its error views).
- **D6** (consequence of D1-D3) The series supersedes `PRPs/ecommerce-web-app.md` A9 (line 114: no users, empty `InMemoryUserDetailsManager`, form login disabled) and its Out of scope line 90 ("User accounts, registration, login"). That file is not edited.
- **D7** (user decision) The work ships as the four slices below, in order, each its own branch, PR and review.
- **D8** (user decision) Integration delivery: every slice PRP uses `base_branch: feature/login`; slice branches start from and merge into `feature/login`. `/prp-execution` creates `feature/login` from `main` on slice 01 and pushes it; it is kept current by merging `main` into it (never rebase, never force-push). `main` receives the complete feature once, through the release PR (row R) after all four slices are merged into `feature/login`.
- **D9** (user decision) Generic duplicate-email handling on sign-up: when the email is already registered, the sign-up page re-renders (`200`, view `account/signup`) with the global (not field) error `Could not create an account with these details.`; no wording says the email exists; the password is cleared and nothing is saved. This reduces but does not fully remove account enumeration (the response still differs from a successful sign-up); a fully non-revealing flow needs email verification, which stays out of scope. The login error (slice 02) is generic as well (A7).
- **A1** (assumption) Password policy: 8 to 72 characters and at most 72 bytes in UTF-8 (bcrypt only uses the first 72 bytes); no composition rules; the password is never trimmed. - impact if wrong: change `UserAccount.MAX_PASSWORD_BYTES`, the `SignUpForm` annotations and messages; no schema change.
- **A2** (assumption) Email normalisation: `trim()` then `toLowerCase(Locale.ROOT)`, applied on sign-up and on login lookup; max 254 characters; format checked with `@Email`. Uniqueness is on the normalised value. - impact if wrong: users relying on case-sensitive local parts would collide; a different unique key would be needed.
- **A3** withdrawn; superseded by D9.
- **A4** (assumption, slice 04) Auto-login after successful sign-up: session id rotated with `HttpServletRequest.changeSessionId()` (keeps cart and `PlacedOrders`), CSRF token rotated, `SecurityContext` saved explicitly through the `SecurityContextRepository` bean. Until slice 04 merges, sign-up only creates the account and redirects to `/products` with the flash `Your account has been created.` - impact if wrong: slice 04 drops the auto-login and keeps the slice-01 behaviour.
- **A5** (assumption) The login form username field is named `email` (`usernameParameter("email")`); the principal name is the stored normalised email. - impact if wrong: rename in template and config.
- **A6** (assumption) Redirects: after login always `/products` (`defaultSuccessUrl("/products", true)`); login failure `/login?error`; logout `/login?logout`; sign-up `/products`; authenticated visits to `/login` or `/signup` go to `/products` (slice 04). - impact if wrong: change URLs in `SecurityConfig`/`AccountController` and tests.
- **A7** (assumption) Login error text `Invalid email or password.`; logout text `You have been logged out. Your cart has been kept.` - impact if wrong: text-only change.
- **A8** (assumption) Login keeps Spring Security's default session-fixation protection `changeSessionId`, so cart and `PlacedOrders` survive login (https://docs.spring.io/spring-security/reference/servlet/authentication/session-management.html). - impact if wrong: cart lost on login; the slice-02 tests catch it.
- **A9** (assumption) Every account gets the single authority `ROLE_USER`; no role column, no `enabled` column. - impact if wrong: add columns in a later migration.
- **A10** (assumption) The table is named `user_account` (`user` is reserved in H2 and MySQL). - impact if wrong: rename in V3 before first deployment only.
- **A11** (assumption) `GET /logout` is not supported: with CSRF on only `POST /logout` logs out; with a custom `loginPage` the default logout page is not registered, so `GET /logout` gives the 404 page. - impact if wrong: none for security.
- **A12** (assumption) A failed login does not store the exception in the session: a redirect-only failure handler replaces `failureUrl(...)`, because since Spring Security 6.5 the stored `AuthenticationException` can carry the submitted credentials. - impact if wrong: none functionally.
- **A13** (assumption) Shared, versioned names used across slices: package `com.example.ecommerce.account`; `UserAccount` with static `MAX_PASSWORD_BYTES`, `normalizeEmail`, `passwordTooLong`; `UserAccountRepository` (`findByEmail`, `existsByEmail`); `LengthLimitedPasswordEncoder`; `AccountService.register`; `AccountController`; templates under `templates/account/`; CSS class `.account-form` (slice 01) and `.account-nav` (slice 02). - impact if wrong: later slices rename on top of merged code.
- **A14** (assumption, interim states) Interim states exist only on `feature/login`, never on `main` and never for users (D8): after slice 01, accounts can be created at `/signup` but nothing links to it and nobody can log in (hidden entry point); after slice 02, users can log in but the header has no Log out button (Spring Security's default `POST /logout` exists but would discard the cart; it is not linked from any page); slice 03 adds the cart-preserving logout and the button; README and the `SecurityConfig` javadoc are updated in slice 04. After every slice merge `feature/login` builds and all tests pass. `main` receives the complete feature through the release PR. - impact if wrong: an environment deployed from `feature/login` between slices shows these interim states; do not deploy `feature/login` to user-facing environments.

## Slices
| # | PRP | Ships (what a user or test can check) | Scope | ~Tasks | Depends on | Status | PR |
|---|---|---|---|---|---|---|---|
| 01 | `PRPs/login-01-signup.md` | `GET/POST /signup` (reachable by URL only) creates a `user_account` row with normalised email and `{bcrypt}` hash, shows validation and duplicate messages, flash `Your account has been created.` on `/products`; no login yet; header unchanged | V3 `user_account`, `UserAccount`, `UserAccountRepository`, `LengthLimitedPasswordEncoder` + `PasswordEncoder` bean (chain and empty `InMemoryUserDetailsManager` unchanged), `AccountService`, `SignUpForm`, `AccountController` (sign-up only), `account/signup.html`, `.account-form` CSS, tests | 12 | - | done | https://github.com/aplintell/ecommerce-app/pull/7 |
| 02 | `PRPs/login-02-login.md` | `/login` page; `POST /login` with email + password signs in (session id rotated, cart kept); generic `/login?error`; header shows `Log in` / `Sign up` links when anonymous and `Signed in as <email>` when signed in (also on 404 pages); sign-up page links to login | `AccountUserDetailsService`, form login with redirect-only failure handler, `InMemoryUserDetailsManager` removed, `AccountSession.currentEmail`, `GlobalModelAdvice` + `GlobalExceptionHandler` `currentUserEmail`, `AccountController` `GET /login`, `account/login.html`, header nav + `.account-nav` CSS, `EcommerceApplicationTests` updated, tests (incl. no credentials in the session after login or failed login) | 12 | 01 | planned | |
| 03 | `PRPs/login-03-logout.md` | `Log out` button (CSRF POST form) in the header; logout ends the session, keeps cart contents, drops order-confirmation access, shows `You have been logged out. Your cart has been kept.` | `CartPreservingLogoutSuccessHandler`, logout config (`invalidateHttpSession(false)`), header logout form + `.account-nav .link-button` colour, tests | 6 | 02 | planned | |
| 04 | `PRPs/login-04-polish.md` | Sign-up signs the user in (flash `Your account has been created. You are now signed in.`, session id and CSRF token rotated); signed-in visits to `/login` and `/signup` redirect to `/products`; README and `SecurityConfig` javadoc describe accounts | `AccountSession.signIn` + `SecurityContextRepository` and `CsrfTokenRepository` beans wired into the chain, `AccountController` changes, README, `SecurityConfig` javadoc, tests (incl. no secrets in the session after sign-up auto-login) | 8 | 03 | planned | |
| R | release PR (integration mode) | whole feature (sign-up with auto-login, login, cart-preserving logout, docs) on `main` | `feature/login` -> `main` | - | 01, 02, 03, 04 | planned | |

Status: `planned` -> `draft` -> `approved` -> `in-progress` -> `done` -> `merged` (or `dropped`). In integration mode `merged` means merged into `feature/login`; row R reaches `merged` when the release PR merges into `main`.

Slice 02 is estimated at the 12-task limit. If its detailed plan exceeds 12 tasks, the `GlobalExceptionHandler` header attribute (404 pages showing the signed-in state) moves to slice 03, and this table is updated.

## Out of scope for the whole series
- Linking orders to user accounts, order history, pre-filling checkout from the account.
- Remember-me, account lockout or brute-force throttling, password reset, email verification, password change, account deletion.
- Spring Session JDBC or any persisted session store.
- `thymeleaf-extras-springsecurity` (forbidden by `PRPs/ecommerce-web-app.md:146`).
- Roles or authorization rules beyond a single implicit `ROLE_USER`; admin pages.
- A "confirm password" field on sign-up, password strength meters, CAPTCHA.
- Persisting the cart in the database or merging carts across devices.
- Editing `PRPs/ecommerce-web-app.md`.

## Log
- 2026-11-30: roadmap created from the reviewed but over-limit `PRPs/user-login-logout.md` (25 tasks); split into 4 slices as proposed to and accepted by the user. Slice 01 planned in detail (`draft`); slices 02-04 `planned`, to be planned against `main` after the previous slice merges (superseded by D8).
- 2026-11-30: user chose integration delivery (D8): `delivery: integration`, `integration_branch: feature/login`, release row R added; slices 02-04 are planned against `feature/login` after the previous slice merges into it. A14 rewritten (interim states exist only on `feature/login`). Slice split unchanged: integration delivery resolves the review concern about the 02 -> 03 gap (login without logout), so no re-cut. Slice 01 stays `draft` (PRP v2).
- 2026-11-30: user decision D9 (generic duplicate-email message `Could not create an account with these details.` as a global error) replaces assumption A3; applied in slice 01 v2.
- 2026-11-30: slice 01 approved by the user (reviewer PASS 8/10).
- 2026-11-30: slice 01 done: validated (9/9 ACs MET), draft PR #7 into feature/login; CI: NO_CI (repo has no workflows).
- 2026-11-30: slice 01 gained CI (.github/workflows/ci.yml, user decision D10: every slice must have CI); CI green on PR #7. Later slices inherit the pipeline from feature/login.
