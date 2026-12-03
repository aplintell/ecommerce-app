# PRP: Login with Email Confirmation via Kafka, and Logout

**Target:** backend
**Status:** approved

## Goal
Let a shopper log in. The shopper enters email and password. If they are correct, the app does not log the shopper in yet. It publishes a "login confirmation requested" event to Kafka. A Kafka consumer in the same app turns the event into an email with a one-time confirmation link. When the shopper opens the link and confirms, the session becomes authenticated and holds the logged-in user. The shopper can log out, which ends the session.

Guest browsing, cart and checkout keep working exactly as before. Nothing that is public today becomes protected. The only new protected page is `/account`, which shows who is logged in.

There is no registration in this feature. Accounts come from a demo seed migration that runs in the default profile only (see A2).

## User stories
- As a shopper with an account, I want to log in with my email and password, so that the store knows who I am.
- As a shopper, I want a confirmation link sent to my email before I am logged in, so that a stolen password alone is not enough to get into my account.
- As a shopper, I want the link to work once and only for a short time, so that an old or leaked email cannot be used later.
- As a shopper, I want to see that I am logged in and log out again, so that I can leave a shared computer safely.
- As the store owner, I want wrong credentials to give one generic message, so that nobody can find out which emails have accounts.
- As the store owner, I want passwords hashed and tokens, passwords and links kept out of logs, so that a log leak does not leak accounts.

## Acceptance criteria

### Login request
1. Given a guest, when I GET `/login`, then I get 200 with a form that has `email` and `password` inputs and a `_csrf` hidden input, posting to `/login`. The header on every page shows a "Log in" link to `/login` for guests.
2. Given the seeded user `demo@example.com` with password `demo-password-1`, when I POST `/login` with those credentials (with CSRF), then:
   - I am redirected (302) to `/login/check-email`, which shows "Check your email";
   - exactly one new row exists in `login_token` for that user, `used_at` is null, `expires_at` is 15 minutes after creation, and the stored `token_hash` is the SHA-256 hex of the raw token (the raw token is not stored in any column);
   - exactly one record is published on Kafka topic `auth.login-confirmation`, with key = the user id, and a JSON value containing `userId`, `email`, `displayName`, `confirmationUrl` and `expiresAt`;
   - my session is not authenticated yet: GET `/account` redirects to `/login`.
   Email matching is case-insensitive and ignores surrounding spaces (` Demo@Example.com ` works).
3. Given a published login confirmation event, when the consumer processes it, then one email is sent over SMTP to the user's address with subject "Confirm your login", containing the link `{app.auth.base-url}/login/confirm?token=<raw token>`. This is checked by reading the message from Mailpit.
4. Given a wrong password, an unknown email, or the disabled seeded user `disabled@example.com` (correct password), when I POST `/login`, then I get 200 with the login form and the single message "Invalid email or password.". The email input keeps its value, the password input has no value, no `login_token` row is created and nothing is published to Kafka. The response is the same for all three cases.
5. Given a blank email, an email that is not a valid address, or a blank password, when I POST `/login`, then I get 200 with field errors, no token row and no Kafka record.
6. Given that publishing to Kafka fails, when I POST `/login` with valid credentials, then I get 200 with the login form and "We could not send the confirmation email. Please try again.", and the session is not authenticated.
7. Given a user who already has an unused, unexpired link, when they request a new link, then the older link stops working (it is rejected as in AC 10) and only the newest link logs in.

### Confirmation
8. Given a valid link, when I GET `/login/confirm?token=<raw>`, then I get 200 with a "Confirm login" page holding a POST form (CSRF plus the token as a hidden field). The GET does not use up the token, so email link scanners cannot burn it.
9. Given a valid token, when I POST `/login/confirm` with it (with CSRF), then:
   - the session is authenticated as that user (`SecurityContext` stored in the HTTP session);
   - the session id changes (the `JSESSIONID` before and after differ);
   - the token row gets `used_at` set;
   - items already in my cart are still there;
   - I am redirected (302) to `/account`, which shows "You are logged in as Demo Shopper" and the email;
   - the header on every page rendered by a controller shows "Demo Shopper" and a "Log out" button (a POST form to `/logout`) instead of "Log in". Error pages (from `GlobalExceptionHandler` or Boot's default error handling, for example 403 or an unknown URL) are excluded; they already lack the header attributes today (for example the cart count).
10. Given an expired token, an already used token, a token replaced by a newer one (AC 7), an unknown or malformed token, or no token at all, when I GET or POST `/login/confirm`, then I get 400 with the page "This login link is invalid or has expired." and a link to `/login`. The session is not authenticated and no token row changes.

### Session and logout
11. Given a guest, when I GET `/account`, then I am redirected (302) to `/login`. All other existing URLs stay public, and guest checkout still works (the existing test suite still passes).
12. Given a logged-in session, when I POST `/logout` with CSRF, then the session is invalidated, I am redirected (302) to `/login?logout`, the page shows "You have been logged out.", the header shows "Log in" again, and GET `/account` with the old session cookie redirects to `/login`.
13. Given a POST to `/login`, `/login/confirm` or `/logout` without a valid CSRF token, then the response is 403 and nothing changes: no token row, no Kafka record, no login, no logout.

### Secrets and logs
14. Given the whole flow (login request, email, confirm, logout, plus a wrong-password attempt), the captured log output contains none of: the password, the raw token, the confirmation URL, the user's email address. The `toString()` of the Kafka event masks the URL and email.

### Platform
15. `./mvnw clean verify` passes with the new tests and all existing tests. Integration tests run Kafka and Mailpit in Testcontainers.
16. The system test passes: `docker compose` runs the app, Kafka and Mailpit, and the flow in AC 2, 3, 9 and 12 is driven over real HTTP, reading the email from the Mailpit API.

## Out of scope
- Registration, password reset, changing email or password, account settings.
- Order history or linking orders to a user. Checkout stays guest-only and does not read the logged-in user.
- "Remember me", OAuth, social login, 2FA apps.
- Rate limiting and lockout after failed attempts (listed as a follow-up).
- Binding the link to the browser session that requested it (see A6).
- Running MySQL in compose or Testcontainers. The app in compose uses H2.
- HTML email templates. A plain-text email is enough.
- Dead letter topics and retries beyond Spring Kafka's default error handler.

## Assumptions
- **A1 Two steps:** password check first, then the email link. The session is authenticated only by step two.
- **A2 Demo users:** migration `V3__create_auth_tables.sql` in `db/migration` creates the tables. A separate location `db/demo` holds `V3_1__seed_demo_users.sql`, which inserts:
  - `demo@example.com`, display name "Demo Shopper", password `demo-password-1`, enabled;
  - `disabled@example.com`, display name "Disabled Shopper", password `demo-password-1`, disabled.

  The default profile sets `spring.flyway.locations=classpath:db/migration,classpath:db/demo`. The `prod` profile sets `spring.flyway.locations=classpath:db/migration`, so known demo passwords never reach production. Tests and compose run the default profile.
- **A3 Passwords:** BCrypt via `PasswordEncoderFactories.createDelegatingPasswordEncoder()` (stored as `{bcrypt}$2a$...`). The seed hashes are generated once with that encoder and pasted into the migration.
- **A4 Tokens:** 32 bytes from `SecureRandom`, URL-safe base64 without padding (43 chars). Only the SHA-256 hex (64 chars) is stored. Lifetime is 15 minutes (`app.auth.token-ttl=PT15M`), measured with the app `Clock`. Single use: consuming is an `UPDATE ... SET used_at = :now WHERE id = :id AND used_at IS NULL AND expires_at > :now`, and only an update count of 1 counts as success, so two parallel confirms cannot both win.
- **A5 One live link per user:** issuing a new token marks the user's earlier unused tokens as used (sets `used_at`) in the same transaction.
- **A6 Not bound to the browser:** the link logs in whichever browser confirms it, so a user can request on a laptop and confirm on a phone. The password step still protects the account.
- **A7 Kafka payload carries the link:** the email needs the raw link, so the event contains it. The event is never logged, its `toString()` masks the URL and email, and the Kafka error handler logs only topic, partition and offset for failed records, never the value.
- **A8 Publish after commit:** the token is committed first, then the event is sent and the send is awaited (max 5 seconds). If the send fails, the user sees AC 6. The orphan token is harmless because nobody has the raw value.
- **A9 Same app consumes:** the consumer lives in the same Spring Boot app (`notification` package), group id `ecommerce-app-mail`. A real deployment could move it to its own service without changing the event.
- **A10 Principal in the session:** after confirmation the `SecurityContext` holds a `UsernamePasswordAuthenticationToken` whose principal is a `Serializable` record `AuthenticatedUser(Long id, String email, String displayName)` with authority `ROLE_USER`. It is saved with `HttpSessionSecurityContextRepository`. The session id changes through `request.changeSessionId()`, which keeps the cart and placed orders. The CSRF token is also rotated on confirm (`CsrfAuthenticationStrategy`), as Spring Security's own form login does.
- **A11 User store:** the empty `InMemoryUserDetailsManager` from the first PRP is replaced by a JPA-backed `UserDetailsService`. Login uses an `AuthenticationManager` with a `DaoAuthenticationProvider`, which also does a dummy hash check for unknown emails, so response time does not reveal which emails exist. Boot still must not log a generated password. `EcommerceApplicationTests#shouldNotGenerateDefaultSecurityPassword` is updated for the new bean; that is the only change to an existing test.
- **A12 Base URL:** links are built from `app.auth.base-url` (default `http://localhost:8080`), never from the request `Host` header, so a forged header cannot redirect links.
- **A13 Logout:** Spring Security's logout handler on `POST /logout`, CSRF required, `invalidateHttpSession(true)`, deletes `JSESSIONID`, success URL `/login?logout`.
- **A14 Dev without Docker:** `./mvnw spring-boot:run` expects Kafka on `localhost:9092` and SMTP on `localhost:1025`. `docker compose up -d kafka mailpit` provides both. Browsing and checkout still work if they are down; only login reports AC 6.

## Technical context

### Dependencies (`pom.xml`, versions from the Boot parent)
| Artifact | Scope | Purpose |
|---|---|---|
| `org.springframework.boot:spring-boot-starter-kafka` | compile | Kafka producer and listener |
| `org.springframework.boot:spring-boot-starter-mail` | compile | `JavaMailSender` |
| `org.springframework.boot:spring-boot-testcontainers` | test | `@ServiceConnection` |
| `org.testcontainers:testcontainers-kafka` | test | `KafkaContainer` |
| `org.testcontainers:testcontainers-junit-jupiter` | test | `@Testcontainers`, `@Container` |

Integration test classes end in `IT`, which Surefire skips by default. Add `maven-failsafe-plugin` (version from the Boot parent) to `<build><plugins>` with the `integration-test` and `verify` goals, so `./mvnw clean verify` runs them and fails the build when they fail.

Authority rule from the first PRP applies: if an artifact id or class name here does not resolve or compile against Boot 4.1, use what the Boot parent manages and note it in the report. Example: Spring Kafka 4 has `JacksonJsonSerializer` / `JacksonJsonDeserializer` for Jackson 3, and the older `JsonSerializer` is deprecated. Use the one that compiles without deprecation warnings, or send the JSON as a `String`.

### Package layout (new)
```
src/main/java/com/example/ecommerce/
  auth/
    AppUser.java                      // @Entity table app_user
    AppUserRepository.java            // Optional<AppUser> findByEmail(String normalizedEmail)
    LoginToken.java                   // @Entity table login_token
    LoginTokenRepository.java         // findByTokenHash, invalidateUnusedForUser, consume (see A4)
    LoginTokenService.java            // issue(user) -> IssuedToken(raw, expiresAt); validate(raw); consume(raw) -> Optional<AppUser>
    AuthenticatedUser.java            // Serializable record, the session principal
    AppUserDetailsService.java        // UserDetailsService backed by AppUserRepository
    LoginService.java                 // authenticate credentials, issue token, publish event
    LoginForm.java                    // mutable: email @NotBlank @Email @Size(max=254), password @NotBlank @Size(max=100); toString hides password
    LoginController.java              // GET/POST /login, GET /login/check-email, GET/POST /login/confirm
    AccountController.java            // GET /account
    LoginConfirmationRequested.java   // event record; toString masks url and email
    LoginConfirmationPublisher.java   // KafkaTemplate send + await
    ConfirmationEmailException.java   // publish failed -> AC 6
  notification/
    LoginConfirmationListener.java    // @KafkaListener(topics = "${app.kafka.topics.login-confirmation}")
    LoginConfirmationMailer.java      // builds and sends the plain-text email via JavaMailSender
  config/
    SecurityConfig.java               // changed, see below
    KafkaConfig.java                  // NewTopic bean, error handler that does not log record values
    GlobalModelAdvice.java            // changed: adds currentUser
src/main/resources/
  db/migration/V3__create_auth_tables.sql
  db/demo/V3_1__seed_demo_users.sql
  templates/auth/login.html
  templates/auth/check-email.html
  templates/auth/confirm.html
  templates/auth/link-invalid.html
  templates/account/view.html
Dockerfile
compose.yaml
```

### Data model (`V3__create_auth_tables.sql`, H2 MySQL mode and MySQL 8)
```sql
CREATE TABLE app_user (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  email VARCHAR(254) NOT NULL,
  password_hash VARCHAR(100) NOT NULL,
  display_name VARCHAR(100) NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT uk_app_user_email UNIQUE (email)
);

CREATE TABLE login_token (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  token_hash VARCHAR(64) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  used_at DATETIME(6),
  CONSTRAINT uk_login_token_hash UNIQUE (token_hash),
  CONSTRAINT fk_login_token_user FOREIGN KEY (user_id) REFERENCES app_user(id)
);
CREATE INDEX ix_login_token_user ON login_token(user_id);
```
- Emails are stored lower-cased and trimmed.
- Entity mapping follows the rules of the first PRP: `@Column` `length` and `nullable` match the DDL, `Instant` for `DATETIME(6)`.

### Configuration
Add to `application.properties`:
```
spring.flyway.locations=classpath:db/migration,classpath:db/demo
spring.kafka.bootstrap-servers=localhost:9092
spring.kafka.consumer.group-id=ecommerce-app-mail
spring.kafka.consumer.auto-offset-reset=earliest
spring.mail.host=localhost
spring.mail.port=1025
app.auth.base-url=http://localhost:8080
app.auth.token-ttl=PT15M
app.auth.mail-from=no-reply@shop.example
app.kafka.topics.login-confirmation=auth.login-confirmation
```
Add to `application-prod.properties`:
```
spring.flyway.locations=classpath:db/migration
spring.kafka.bootstrap-servers=${KAFKA_BOOTSTRAP_SERVERS}
spring.mail.host=${MAIL_HOST}
spring.mail.port=${MAIL_PORT}
app.auth.base-url=${APP_BASE_URL}
```
Serializer and deserializer settings are up to the coder (see the authority rule). Do not enable Kafka or mail debug logging.

### HTTP contract (all POSTs need CSRF; successful POSTs redirect)
| Method | Path | Success | Errors |
|---|---|---|---|
| GET | `/login` | 200 `auth/login`; `?logout` adds "You have been logged out." | none |
| POST | `/login` | 302 `/login/check-email` | 200 `auth/login` with "Invalid email or password." (AC 4), field errors (AC 5), or the send error (AC 6) |
| GET | `/login/check-email` | 200 `auth/check-email` | none |
| GET | `/login/confirm?token=` | 200 `auth/confirm` | 400 `auth/link-invalid` |
| POST | `/login/confirm` (`token`) | 302 `/account`, session authenticated, id changed | 400 `auth/link-invalid` |
| GET | `/account` | 200 `account/view` | guest: 302 `/login` |
| POST | `/logout` | 302 `/login?logout`, session invalidated | none |
| any POST | missing or bad `_csrf` | none | 403 |

### Security config (`SecurityConfig`)
- `/account/**` requires authentication. Everything else stays `permitAll`.
- `formLogin` and `httpBasic` stay disabled; our `LoginController` handles `/login`.
- Unauthenticated access to a protected URL: `LoginUrlAuthenticationEntryPoint("/login")`.
- Logout as in A13.
- CSRF stays on with the default repository.
- Beans: `PasswordEncoder` (delegating), `AuthenticationManager` built from a `DaoAuthenticationProvider` with `AppUserDetailsService` and the encoder, `SecurityContextRepository` = `HttpSessionSecurityContextRepository`.

### Flow in code
1. `LoginController.submit(@Valid LoginForm form, BindingResult, ...)`: on binding errors, clear `password` and re-render. Otherwise call `LoginService.requestLogin(email, password)`.
2. `LoginService.requestLogin`: `authenticationManager.authenticate(unauthenticated(email, password))`. Any `AuthenticationException` becomes `BadCredentials` to the controller, which shows the generic message. On success, `LoginTokenService.issue(user)` (its own `@Transactional`, commits), then `publisher.publish(event)`, which waits on the send future for up to 5 seconds and throws `ConfirmationEmailException` on failure or timeout.
3. `LoginConfirmationListener` receives the event and calls `LoginConfirmationMailer.send(event)`. Log only `userId` at INFO.
4. `LoginController.confirm(POST)`: `LoginTokenService.consume(token)`. Empty means 400 `auth/link-invalid`. Otherwise `request.changeSessionId()`, build the `AuthenticatedUser` authentication, set a new `SecurityContext`, save it with the `SecurityContextRepository`, flash and redirect to `/account`.
5. `GlobalModelAdvice.currentUser()` returns the `AuthenticatedUser` from the `SecurityContextHolder`, or `null` for anonymous. The layout header uses it. No `thymeleaf-extras-springsecurity`.

### Infrastructure (`Dockerfile`, `compose.yaml`)
- `Dockerfile`: `eclipse-temurin:21-jre`, copies the jar built on the host (`target/ecommerce-app-0.0.1-SNAPSHOT.jar`), exposes 8080. Building the jar is part of the system test command.
- `compose.yaml` services:
  - `kafka`: `apache/kafka` single-node KRaft, internal listener `kafka:9092`, auto topic creation on, healthcheck.
  - `mailpit`: `axllent/mailpit`, SMTP 1025, UI and API on host port 8025.
  - `app`: built from the `Dockerfile`, host port 8080, `depends_on` kafka (healthy) and mailpit. Environment: `SPRING_KAFKA_BOOTSTRAP_SERVERS=kafka:9092`, `SPRING_MAIL_HOST=mailpit`, `SPRING_MAIL_PORT=1025`, `APP_AUTH_BASE_URL=http://localhost:8080`. Default profile (H2 plus demo users).
- `compose.yaml` is the dev and system-test stack, not a production deployment.

## Edge cases & error handling
- **Account enumeration:** unknown email, wrong password and disabled user give the same page and message (AC 4), and `DaoAuthenticationProvider` does a dummy hash for unknown users.
- **Parallel confirms of the same token:** the conditional `UPDATE` lets only one succeed (A4).
- **Email link scanners:** GET only shows the confirm page; only POST consumes (AC 8).
- **Session fixation:** id changes on confirm (AC 9).
- **Cart while logging in:** the cart is session-scoped and `changeSessionId` keeps it (AC 9).
- **Logged-in user logs in again:** allowed. Confirming replaces the security context.
- **Kafka down at login:** AC 6. **Mail server down when consuming:** the default error handler retries, then logs topic, partition and offset only (A7). The user can request a new link.
- **Clock:** expiry uses the `Clock` bean, so tests can move time by editing `expires_at` in the DB rather than by sleeping.
- **Host header injection:** links come from `app.auth.base-url` (A12).
- **Logs:** no password, raw token, link or email address (AC 14). Log the user id instead.

## Validation

### Commands
- Build and all integration tests (needs a running Docker daemon for Testcontainers):
  ```bash
  export JAVA_HOME=$(/usr/libexec/java_home -v 21)
  sh ./mvnw clean verify
  ```
  `mvnw` is not executable in the repo (git mode 100644), so call it through `sh`.
- System test:
  ```bash
  export JAVA_HOME=$(/usr/libexec/java_home -v 21)
  sh scripts/system-test.sh
  ```
  The script builds the jar with `-DskipTests`, runs `docker compose up -d --build`, waits until `http://localhost:8080/products` returns 200, runs `sh ./mvnw test -Dtest=LoginFlowSystemTest -Dsurefire.failIfNoSpecifiedTests=false -DsystemTest=true`, and always runs `docker compose down -v` at the end. Its exit code is the test result.

### Test infrastructure
- `LoginFlowSystemTest` is annotated `@EnabledIfSystemProperty(named = "systemTest", matches = "true")`, so `./mvnw clean verify` skips it and no `pom.xml` profile is needed.
- A shared test support class (for example `support/AuthContainers`) starts one Kafka container (`@ServiceConnection`) and one Mailpit container (`GenericContainer` on ports 1025 and 8025, mail host and port set through `@DynamicPropertySource`). Auth integration tests reuse it.
- Existing test contexts must not slow down or spam logs because no broker is running. The tester chooses how, for example `spring.kafka.listener.auto-startup=false` and no topic auto-creation in `src/test/resources/config/application.properties`, switched back on in the auth tests. Changing that test properties file is allowed.
- Reading Kafka in tests: a plain `KafkaConsumer` on the test container, from the latest offset captured before the request, so records from other tests don't count.
- Reading mail in tests: the Mailpit API (`GET /api/v1/messages`, `GET /api/v1/message/{ID}`, `DELETE /api/v1/messages` between tests), with Awaitility or a polling loop, max 10 seconds.
- Expired tokens: issue a real token, then `UPDATE login_token SET expires_at = ...` in the past through `JdbcTemplate`.
- Use a fresh `MockHttpSession` per test. Check the session id change with `MockHttpServletRequest`/`MvcResult#getRequest().getSession().getId()` before and after, or with cookies in the system test.
- Mocking Kafka is not allowed, except for AC 6, where the publisher's `KafkaTemplate` may be replaced to simulate a failed send.

### Required tests
| Test class | Type | Covers |
|---|---|---|
| `auth/LoginTokenServiceIT` | `@SpringBootTest`, real DB | issue stores only the hash, 43-char URL-safe raw token, 15 min expiry; consume once succeeds, second fails; expired fails; newer token invalidates older (AC 2, 7, 10) |
| `notification/LoginConfirmationMailIT` | `@SpringBootTest` + Kafka and Mailpit containers | publishing an event produces an email in Mailpit with the right recipient, subject and link (AC 3) |
| `auth/LoginFlowIT` | `@SpringBootTest` + MockMvc + Kafka and Mailpit containers + `OutputCaptureExtension` | AC 1, 2, 4, 5, 7, 8, 9, 10, 11, 12, 13, 14, following each request through DB, Kafka record and Mailpit email |
| `auth/LoginPublishFailureIT` | `@SpringBootTest` + MockMvc, failing send | AC 6 |
| `EcommerceApplicationTests` | changed | no generated password, the user details service is the JPA one, Flyway applied V3 and V3_1 (AC 15) |
| `system/LoginFlowSystemTest` | real HTTP against compose (`java.net.http.HttpClient` with a `CookieManager`) | log in, read email from Mailpit, open the link, confirm, check `/account` and the header, log out, check `/account` redirects (AC 16) |

## Task breakdown

Tasks run in order. Each goes coder, then tester, then reviewer, then the leader checks it. Only one person edits a file at a time.

### T1: Schema, users and tokens
- **Who:** coder, then tester.
- **Coder files:** `pom.xml` (all dependencies in the table above, including test-scoped ones), `application.properties`, `application-prod.properties`, `db/migration/V3__create_auth_tables.sql`, `db/demo/V3_1__seed_demo_users.sql`, `auth/AppUser`, `auth/AppUserRepository`, `auth/LoginToken`, `auth/LoginTokenRepository`, `auth/LoginTokenService`, `auth/AuthenticatedUser`.
- **Tester files:** `src/test/resources/config/application.properties` (Kafka off for old tests), `auth/LoginTokenServiceIT`, `EcommerceApplicationTests` (Flyway V3 and V3_1 check only; the user-store assertion changes in T3).
- **Depends on:** nothing.
- **Done check:** `sh ./mvnw clean verify` passes; the context starts with `ddl-auto=validate` against V3; `LoginTokenServiceIT` has passing tests `issueStoresOnlySha256Hash`, `rawTokenIsUrlSafeAnd43Chars`, `tokenExpiresAfter15Minutes`, `tokenCanBeConsumedOnlyOnce`, `expiredTokenIsRejected`, `newTokenInvalidatesOlderOne`, `unknownTokenIsRejected`; no existing test is slower by more than a few seconds or prints Kafka connection errors.

### T2: Kafka event and confirmation email
- **Who:** coder, then tester.
- **Coder files:** `auth/LoginConfirmationRequested`, `auth/LoginConfirmationPublisher`, `auth/ConfirmationEmailException`, `config/KafkaConfig`, `notification/LoginConfirmationListener`, `notification/LoginConfirmationMailer`, Kafka and mail properties.
- **Tester files:** `support/AuthContainers` (Kafka and Mailpit Testcontainers), `notification/LoginConfirmationMailIT`.
- **Depends on:** T1.
- **Done check:** `LoginConfirmationMailIT#publishedEventIsDeliveredAsEmail` passes against real Kafka and Mailpit containers (recipient, subject "Confirm your login", link with the token); `LoginConfirmationMailIT#eventToStringHidesUrlAndEmail` passes; the error handler is configured so a failed record is logged without its value (reviewer checks the code); `sh ./mvnw clean verify` passes.

### T3: Login, confirm, account and logout over HTTP
- **Who:** coder, then tester.
- **Coder files:** `config/SecurityConfig`, `config/GlobalModelAdvice`, `auth/AppUserDetailsService`, `auth/LoginService`, `auth/LoginForm`, `auth/LoginController`, `auth/AccountController`, templates `auth/*.html`, `account/view.html`, `fragments/layout.html` (header only), `static/css/app.css` (only if needed), `messages.properties` (only if needed).
- **Tester files:** `auth/LoginFlowIT`, `auth/LoginPublishFailureIT`, `EcommerceApplicationTests#shouldNotGenerateDefaultSecurityPassword`.
- **Depends on:** T2.
- **Done check:** every AC 1, 2, 4 to 14 has at least one passing test in `LoginFlowIT` or `LoginPublishFailureIT`, named after the behavior, for example `validCredentialsPublishEventAndSendEmail`, `wrongPasswordUnknownEmailAndDisabledUserLookTheSame`, `confirmLinkLogsUserInAndChangesSessionId`, `getConfirmDoesNotConsumeToken`, `expiredTokenIsRejected`, `reusedTokenIsRejected`, `olderTokenIsRejectedAfterNewRequest`, `logoutInvalidatesSession`, `postsWithoutCsrfAreRejected`, `logsContainNoSecrets`, `kafkaSendFailureShowsError`; `sh ./mvnw clean verify` passes with all 220 old tests.

### T4: Docker stack and system test
- **Who:** coder, then tester.
- **Coder files:** `Dockerfile`, `compose.yaml`, `.dockerignore` (if needed), `README.md` (a "Login" section: demo accounts, running Kafka and Mailpit, Mailpit UI at http://localhost:8025, system test command).
- **Tester files:** `scripts/system-test.sh`, `system/LoginFlowSystemTest`.
- **Depends on:** T3.
- **Done check:** `sh scripts/system-test.sh` exits 0, with `LoginFlowSystemTest#loginConfirmAndLogoutOverHttp` passing against the compose stack; `docker compose ps` during the run shows app, kafka and mailpit up; the script leaves no containers behind; `sh ./mvnw clean verify` still passes and skips the system test.

## Revision log
- v1 (approved by the leader, 2026-11-28): initial version.
- v1.1: added `maven-failsafe-plugin` so `*IT` classes run in `verify` (found by the tester in T1).
- v1.2: producer timeouts (`max.block.ms=5000`, `request.timeout.ms=4000`, `delivery.timeout.ms=5000`) are part of A8, so a dead broker fails the login request within about 5 seconds instead of 60, and a late send cannot deliver an email after the user saw the error. The producer logging listener must not include record contents (A7).
- v1.3: SMTP connect, read and write timeouts (`spring.mail.properties.mail.smtp.*timeout`) so a hung mail server cannot block the consumer (reviewer, T2 round 1).
- v1.4: CSRF token rotation on confirm (A10); AC 9 header rule limited to controller-rendered pages; all error pages are excluded (coder, T3).
- v1.5: T4 additions accepted: compose ports bind to `127.0.0.1` only (demo passwords are public and Mailpit holds login links); Kafka also exposes `localhost:9092` and Mailpit `1025` for A14; the app service has a healthcheck; README statements made false by this feature (no accounts, MySQL check without V3) are corrected.
