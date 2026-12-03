---
name: auth-03-login-logout
title: Log in and log out on the HTTP session - generic failures, fixation protection, cart kept on logout, header control
type: feature
status: done
target: fullstack
base_branch: main
base_commit: 2ae90978b5112ef9a1b8e083110bac0b57f3bca8   # research base; slice 02 is planned on top (roadmap A19). Every anchor re-verified on the post-02 head 071548112428a0b92ea4532fec33dc6900bafcde (v4), see Context "Anchor check"
branch: feature/auth-01-account-signup
created: 2026-12-03
confidence: 7            # configurer methods checked with javap on spring-security-config/web 7.1.2; residual risk: MockMvc session handling around logout and the Boot error page header
series: auth
slice: 03/09
depends_on: auth-02-confirm-account
---

# PRP: Log in and log out on the HTTP session - generic failures, fixation protection, cart kept on logout, header control

## Goal
Third slice of the `auth` series (`PRPs/auth-roadmap.md` v9). It ships in PR #13 on the same branch as slices 01-02 (roadmap A19). A confirmed account (slice 02) can log in with its email and password, and log out again (roadmap D5, D6).

1. **User lookup.** `AccountUserDetailsService` loads users from `user_account`. It replaces the empty `InMemoryUserDetailsManager` (`src/main/java/com/example/ecommerce/config/SecurityConfig.java:29-35`).
2. **Login.** Form login at `GET /login` and `POST /login` (fields `email`, `password`, CSRF):
   - the security context is kept in the HTTP session (`HttpSessionSecurityContextRepository`, no Spring Session);
   - the session id changes on login (`changeSessionId`, which keeps the cart and `PlacedOrders`, roadmap D6);
   - success always goes to `/products` (nothing in the request picks the target, and no request is saved);
   - every failure (unknown email, pending sign-up, wrong password) redirects to `/login?error`, which shows `Invalid email or password.`. Each failure costs one bcrypt comparison, and nothing is stored in the session.
3. **Logout.** `POST /logout` with CSRF only:
   - the old session is invalidated;
   - a new session gets the same cart, and `PlacedOrders` is dropped (D6);
   - it redirects to `/login?logout`, which shows `You have been logged out.`.
4. **Header.** Guests see a `Log in` link. Signed-in shoppers see `Signed in as <email>` and a `Log out` button (a POST form). There is still no `Sign up` link; it arrives at the end of PR #13, in slice 08 after the purge (roadmap OD8, closed in v10).

Login and logout send no email and publish nothing, so they do not affect the rule that the flood limit (slice 04) lands before the first dispatch (slice 05) (roadmap A9).

## User stories
- As a shopper with a confirmed account, I want to log in with my email and password, so that the shop knows it is me.
- As a shopper, I want a failed login to say only "Invalid email or password.", so that nobody can learn from the login page whether an address has an account.
- As a shopper, I want my cart to survive logging in and logging out.
- As a shopper on a shared computer, I want a visible `Log out` button, so that the next person is not signed in as me.

## Acceptance criteria
- **AC1 User lookup.** For `AccountUserDetailsService.loadUserByUsername`:
  - given an account `ud-<uuid>@example.com` with hash `H`, `loadUserByUsername("  UD-<uuid>@Example.com ")` returns username `ud-<uuid>@example.com`, password `H` and the single authority `ROLE_USER`;
  - for an unknown email it throws `UsernameNotFoundException` with the message `Unknown account`;
  - for `null`, `""` and `a b@example.com` it throws the same exception without calling the repository.
- **AC2 Single user store.** The context has exactly one `UserDetailsService`, an `AccountUserDetailsService`. The output does not contain `Using generated security password`.
- **AC3 Login page.** `GET /login` returns `200` and view `account/login`, with exactly one `<title>` `Log in | Shop` and `<h1>Log in</h1>`. It contains:
  - a form posting to `/login` with a `_csrf` input;
  - `<label for="email">Email</label>` with `<input type="email" id="email" name="email" autocomplete="email" required>`;
  - `<label for="password">Password</label>` with `<input type="password" id="password" name="password" autocomplete="current-password" required>`;
  - `<button type="submit" class="button primary">Log in</button>`;
  - `<p class="muted">New accounts can log in after the email address is confirmed. Use the link in the confirmation email.</p>`.

  It contains no `href="/signup` and no `resend`.
- **AC4 Successful login.** Given a confirmed account and a session holding a cart with one item, when `POST /login` runs with the right email (any case, surrounding spaces) and password plus CSRF, then:
  - the response is `302` to `/products`;
  - the user is authenticated as the normalised email;
  - the session id differs from the one before;
  - the session still holds the cart with one item.
- **AC5 Generic failure.** When `POST /login` runs with CSRF for:
  - (a) an unknown email;
  - (b) an email with only a pending sign-up;
  - (c) a confirmed account with the wrong password;

  then each gives `302` to `/login?error` and stays unauthenticated. The session has no `SPRING_SECURITY_LAST_EXCEPTION` attribute, and the captured output contains neither the email nor the password. `GET /login?error` contains `<p class="flash flash-error" role="alert">Invalid email or password.</p>` and does not contain `@example.com`.
- **AC6 Equal work per failure.** For each of (a), (b) and (c), `PasswordEncoder.matches(<typed password>, <some hash>)` is called exactly once during the `POST /login`. For (a) and (b) that is Spring Security's dummy-hash comparison; for (c) it is the account's hash.
- **AC7 No redirect target from the request.** A successful `POST /login?continue=https://evil.example/` with the extra parameters `redirect=https://evil.example/` and `targetUrl=https://evil.example/`, and a `Referer: https://evil.example/` header, still redirects to exactly `/products`.
- **AC8 Login CSRF.** `POST /login` with valid credentials and without CSRF gives `403`, and the session is not authenticated.
- **AC9 Logout.** Given a logged-in session with a cart holding one item and a `PlacedOrders` holding `ORD-TEST-1`, when `POST /logout` runs with CSRF, then:
  - the response is `302` to `/login?logout`;
  - the old session is invalidated;
  - a new session exists, with a different id;
  - it holds `scopedTarget.cart` with one item and no `scopedTarget.placedOrders`;
  - `GET /products` with the new session is `unauthenticated()`.

  (The `Log in` link after logout is checked by AC11 in Phase 3, because the header control arrives in T3.2.)

  `GET /login?logout` contains `<p class="flash flash-success" role="status">You have been logged out.</p>`.
- **AC10 Logout is POST with CSRF only.**
  - `POST /logout` without CSRF gives `403`.
  - `GET /logout` gives `404`.
  - In both cases the same session is still authenticated afterwards.
- **AC11 Header for guests.** `GET /products` without login contains `<a class="account-link" href="/login">Log in</a>`, and does not contain `action="/logout"`. The same holds right after logout: a session that logged in and then ran `POST /logout` with CSRF gets that `Log in` link on `GET /products` with the new session, and no `Signed in as`.
- **AC12 Header when signed in.** `GET /products` as `hdr-<uuid>@example.com` contains:
  - `Signed in as <strong>hdr-<uuid>@example.com</strong>`;
  - a form with `action="/logout"` and `method="post"`, with a `_csrf` input;
  - `<button type="submit" class="account-logout">Log out</button>`.

  It does not contain `href="/login"`. A 404 page (`GET /products/999999999`) shows the same signed-in header. So does the 503 page of `POST /signup/confirm` when the confirmation fails on a lock after the retry (`ConfirmController.lockFailure`): it contains `Signed in as <strong>lock-hdr-<uuid>@example.com</strong>`.
- **AC13 No sign-up link yet.** Neither the signed-in `/products` page nor `/login` contains `href="/signup` (roadmap A9; the link arrives in slice 08, which changes this test in an explicit task).
- **AC14 Confirmed page links to login.** `GET /signup/confirmed` contains `<a class="button primary" href="/login">Log in</a>`.
- **AC15 No email, no events.** No class added or changed by this slice references mail, Kafka or `email_request` (grep step in Commands).
- **AC16 Gates.** `.\mvnw.cmd -B -ntp clean verify` passes:
  - the build after slice 02 (**N02 = 343**, measured on `0715481`) + 28 new tests = **N02 + 28 = 371**;
  - 0 failures and 0 errors;
  - `You have 0 Checkstyle violations.` and `BugInstance size is 0`;
  - `jacoco.xml` present;
  - no suppression or exclusion added.
- **AC17 CI and Sonar.** On PR #13 after this slice's push:
  - `gh pr checks 13` shows all five checks passing;
  - the Sonar quality gate for `pullRequest=13` is `"status":"OK"`;
  - the `TO_REVIEW` hotspot total is 0, or the keys are handed to the user.

## Out of scope
- Sending any email (05-06), purge (07), a `Sign up` link (08), resend (09) (roadmap v10).
- Protecting any page. Every URL stays public, and checkout stays open to guests (roadmap A8). There is no "my account" page.
- Remember-me, password reset (roadmap OD7: not in this series), account lockout and login rate limiting.
- Linking orders to accounts (A8).
- Any change to `origin/feature/login-01-account-store` or PR #11 (roadmap OD1).

## Decisions and assumptions
- **D1** (user decisions; roadmap D5, D6) Session login with `HttpSessionSecurityContextRepository` and `changeSessionId`. POST-only logout with CSRF. Logout keeps the cart and drops everything else; login keeps both (`changeSessionId` keeps all attributes).
- **D2** (user decision, 2026-12-03; roadmap A19) This slice is built on `feature/auth-01-account-signup` after slice 02 and ships in PR #13. Commits are tagged `[auth 03/09]`.
- **D3** (planner decision, asked for by the coordinator: "decide whether the header shows a Sign up link") **No `Sign up` link in this slice.**
  - The enumeration rules would allow it: sign-up already answers every address identically (roadmap A4, D12).
  - The reason is retention. Until slice 07 there is no purge (roadmap A13), so every sign-up leaves rows that never go away.
  - Before slice 06 a sign-up also sends no email, so a link would lead shoppers into a dead end.
  - **v2:** the user closed roadmap OD8 with option B (purge inside PR #13). The `Sign up` link comes at the end of PR #13, in slice 08, after email (06) and the purge (07). Slice 08 changes AC13's guard test in an explicit task.
- **D4** (planner decision; prompt: "what the login page says about unconfirmed users") The login page always shows the same muted note: `New accounts can log in after the email address is confirmed. Use the link in the confirmation email.`.
  - It is static, so it reveals nothing about any address.
  - It links to nothing: the sign-up link comes in slice 08 and resend in slice 09.
  - A pending address gets the same `Invalid email or password.` as an unknown one (AC5).
- **D5** (roadmap D8) The RED skeleton is created in T1.0 per Contracts "RED skeletons".
- **A1** (assumption) `NullRequestCache` instead of "saved requests GET only". Nothing is protected (A8), so no request is ever saved. Turning the cache off is stricter than "GET only", and it removes the only server-side source of a post-login target. Combined with `alwaysUseDefaultTargetUrl` and no target URL parameter, nothing in a request picks where login goes (AC7). Impact if wrong: a later slice that protects a page re-enables a GET-only cache.
- **A2** (assumption) The failure handler is a redirect-only lambda. `SimpleUrlAuthenticationFailureHandler` would store the exception in the session (`SPRING_SECURITY_LAST_EXCEPTION`), and the exception's message differs per cause. Impact if wrong: AC5's session assertion fails.
- **A3** (assumption, checked on `spring-security-core` 7.1.2, where `DaoAuthenticationProvider` lives) Timing: `DaoAuthenticationProvider` turns `UsernameNotFoundException` into `BadCredentialsException`, and for a missing user it compares the typed password against a dummy bcrypt hash. So unknown, pending and wrong-password failures each cost one bcrypt check (AC6). An address that fails `AccountRules.isAcceptableEmail` throws the same `UsernameNotFoundException`, so it is treated the same way. The residual is one indexed `SELECT`, which costs the same for every address (the roadmap A4 residual). Impact if wrong: a timing oracle; AC6 detects it.
- **A4** (assumption, checked with javap; roadmap D6) `LogoutConfigurer` runs handlers added with `addLogoutHandler` before its `SecurityContextLogoutHandler`. With `invalidateHttpSession(false)`, `CartPreservingLogoutHandler` does the invalidation itself, so it can copy the cart into the new session first. The `Authentication` parameter can be null, and it is unused. Impact if wrong: AC9 fails (the cart is lost or the old session survives).
- **A5** (assumption) The session attribute of the session-scoped `Cart` bean is `scopedTarget.cart`, and that of `PlacedOrders` is `scopedTarget.placedOrders` (bean names `cart` and `placedOrders`, `@SessionScope` proxies). Impact if wrong: AC9 fails, and the constant changes.
- **A6** (assumption) `currentUserEmail` reaches every page two ways:
  - `GlobalModelAdvice` covers all controllers, including Boot's `BasicErrorController`, whose `ModelAndView` is merged with the advice model;
  - `GlobalExceptionHandler.view` adds it itself, because `@ExceptionHandler` views bypass the advice. For the same reason, slice 02's controller-local `ConfirmController.lockFailure` adds it too (Contracts).

  The email is shown with `th:text` (escaped), only to its own session. Spring Security already sends `Cache-Control: no-store` on every response. Impact if wrong: a page shows `Log in` while signed in (cosmetic).
- **A7** (assumption) `GET /login` shows the form even to a signed-in user. That is harmless, because login only replaces the session's user. Impact if wrong: none.
- **A8** (A9 of slice 02) Every `mvnw.cmd` call starts with `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12";`.
- **A9** (assumption) No new dependency, and no Thymeleaf Spring Security extras: the header uses a model attribute. Impact if wrong: none.
- **A10** (assumption, v3; after slice 02's SpotBugs `PLAN_DEFECT`, slice 02 A11/A12) **No SpotBugs exclusion is needed in this slice.** `EI_EXPOSE_REP2` fires only when a constructor stores a type that SpotBugs 4.8.6 considers mutable: a type declaring a method that starts with `set`, `add`, `put`, `remove`, `delete`, `insert` or similar. `java.time` and interfaces whose own methods do not match are not flagged. Checked per class:
  - `AccountUserDetailsService.accounts` is `UserAccountRepository`, an interface that declares only `findByEmail`. `SignUpService.repository` already passes the gate the same way.
  - `CartPreservingLogoutHandler`, `CurrentUser` and `LoginController` store no injected field.
  - `SecurityConfig` receives `CartPreservingLogoutHandler` as a `@Bean` method parameter, not a field.
  - `GlobalModelAdvice`, `GlobalExceptionHandler` and `ConfirmController` gain no field.
  - `spotbugs-exclude.xml` is not changed.

  Impact if wrong: Phase 1-3 static checks report `EI_EXPOSE_REP2`. The builder then stops with `PLAN_DEFECT`; no exclusion is added without a D/A entry.

## Context
### Stack
- As slice 02: Spring Boot 4.1.2, Spring Security 7.1.2, Thymeleaf 3.1.5, Java 21.
- The methods used were checked with javap on `spring-security-config-7.1.2.jar` and `spring-security-web-7.1.2.jar`:
  - `LogoutConfigurer`: `logoutUrl`, `addLogoutHandler`, `invalidateHttpSession`, `logoutSuccessUrl`;
  - `FormLoginConfigurer`: `loginPage`, `usernameParameter`, `passwordParameter`;
  - `SessionFixationConfigurer.changeSessionId`;
  - `RequestCacheConfigurer.requestCache`;
  - the `SimpleUrlAuthenticationSuccessHandler(String)` constructor;
  - `LogoutHandler.logout(HttpServletRequest, HttpServletResponse, Authentication)`.
- Baseline: the slice 02 build (Commands).

### Patterns to follow
- Security config: `src/main/java/com/example/ecommerce/config/SecurityConfig.java:1-44`.
- Header: `src/main/resources/templates/fragments/layout.html:11-30` (cart link at :20).
- Model advice: `src/main/java/com/example/ecommerce/config/GlobalModelAdvice.java:26-34`.
- Exception views: `src/main/java/com/example/ecommerce/web/GlobalExceptionHandler.java:33-38` (the `view` method; slice 02 v2 leaves this file unchanged, so the lines hold).
- Form template: `src/main/resources/templates/account/signup.html:1-26`.
- CSS: `src/main/resources/static/css/app.css:20` (`.cart-link`), `:75-78` (`.account-form`), `:50-52` (`.flash`).
- Tests:
  - session and cart requests: `src/test/java/com/example/ecommerce/cart/CartControllerTest.java:37-57`;
  - output capture: `src/test/java/com/example/ecommerce/account/SignUpSecurityTest.java:36-72`;
  - the existing user-store test: `src/test/java/com/example/ecommerce/EcommerceApplicationTests.java:62-69`.

### Anchor check (roadmap A19, v10)
Every `path:line` above was checked on `base_commit` (`2ae90978b5112ef9a1b8e083110bac0b57f3bca8`). Slice 02 (v2) does not change any of those files. It does **create** two files that this slice changes, so those anchors are **content-anchored** (by text or method name, never by line number):
- `src/main/resources/templates/account/confirmed.html`: the line `    <a class="button" th:href="@{/products}">Continue shopping</a>` (slice 02 Contracts);
- `src/main/java/com/example/ecommerce/account/ConfirmController.java`: the method `lockFailure` (slice 02 Contracts).

**Re-verified in v4** on the branch head after slice 02, `071548112428a0b92ea4532fec33dc6900bafcde` (`git diff --stat 2ae9097 0715481` touches none of the line-anchored files):
- every `path:line` in "Patterns to follow" and Contracts holds unchanged (`SecurityConfig.java:1-44`, bean :29-35, import :9; `layout.html:11-30`, :20; `GlobalModelAdvice.java:26-34`, `Cart` import :5; `GlobalExceptionHandler.java:33-38`, `status` line :36; `signup.html:1-26`; `app.css:20`, `:50-52`, `:75-78`, `:80`; `CartControllerTest.java:37-57`; `SignUpSecurityTest.java:36-72`; `EcommerceApplicationTests.java:62-69`, import :17);
- `confirmed.html`: the `Continue shopping` line exists at line 12;
- `ConfirmController.lockFailure` exists at lines 77-85; its `mav.addObject("status", HttpStatus.SERVICE_UNAVAILABLE.value());` is line 83;
- `ConfirmLockFailureTest.java` (slice 02) has one test, lines 50-71, and a `@MockitoBean ConfirmAccountService` at :47-48 (used by the v4 signed-in variant);
- N02 = 343 (slice 02 Execution log, confirmed by a `clean verify` on `0715481`).

The two content anchors stay content-anchored for the build; the line numbers above are for orientation.

### Contracts

**`AccountUserDetailsService`** - CREATE `src/main/java/com/example/ecommerce/account/AccountUserDetailsService.java`:
```java
package com.example.ecommerce.account;

import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * Login users come only from confirmed accounts ({@code user_account}); a pending sign-up is not a user.
 * Every miss throws the same exception, which Spring Security turns into the generic failure (auth-03 A3).
 */
@Service
public class AccountUserDetailsService implements UserDetailsService {

    private static final String UNKNOWN = "Unknown account";

    private final UserAccountRepository accounts;

    public AccountUserDetailsService(UserAccountRepository accounts) {
        this.accounts = accounts;
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        String trimmed = username == null ? null : username.trim();
        if (!AccountRules.isAcceptableEmail(trimmed)) {
            throw new UsernameNotFoundException(UNKNOWN);
        }
        UserAccount account = accounts.findByEmail(AccountRules.normalizeEmail(trimmed))
                .orElseThrow(() -> new UsernameNotFoundException(UNKNOWN));
        return User.withUsername(account.getEmail())
                .password(account.getPasswordHash())
                .roles("USER")
                .build();
    }
}
```

**`CartPreservingLogoutHandler`** - CREATE `src/main/java/com/example/ecommerce/account/CartPreservingLogoutHandler.java`:
```java
package com.example.ecommerce.account;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.stereotype.Component;

/**
 * Logout keeps the cart and drops the rest (roadmap D6): the old session is invalidated and only the cart moves
 * into a new session. Runs before Spring Security's own logout handlers (auth-03 A4).
 */
@Component
public class CartPreservingLogoutHandler implements LogoutHandler {

    static final String CART_ATTRIBUTE = "scopedTarget.cart";

    /** {@code authentication} may be null and is not used. */
    @Override
    public void logout(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        HttpSession old = request.getSession(false);
        if (old == null) {
            return;
        }
        Object cart = old.getAttribute(CART_ATTRIBUTE);
        old.invalidate();
        if (cart != null) {
            request.getSession(true).setAttribute(CART_ATTRIBUTE, cart);
        }
    }
}
```

**`CurrentUser`** - CREATE `src/main/java/com/example/ecommerce/account/CurrentUser.java`:
```java
package com.example.ecommerce.account;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** The signed-in shopper of the current request, for the page header. */
public final class CurrentUser {

    private CurrentUser() {
    }

    /** The signed-in shopper's email, or {@code null} for a guest. */
    public static String email() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication instanceof AnonymousAuthenticationToken
                || !authentication.isAuthenticated()) {
            return null;
        }
        return authentication.getName();
    }
}
```

**`LoginController`** - CREATE `src/main/java/com/example/ecommerce/account/LoginController.java`:
```java
package com.example.ecommerce.account;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** The login form. {@code POST /login} and {@code POST /logout} are handled by Spring Security. */
@Controller
public class LoginController {

    static final String LOGIN_VIEW = "account/login";

    @GetMapping("/login")
    public String login() {
        return LOGIN_VIEW;
    }
}
```

**`SecurityConfig`** - REPLACE `src/main/java/com/example/ecommerce/config/SecurityConfig.java` entirely (exact):
```java
package com.example.ecommerce.config;

import com.example.ecommerce.account.CartPreservingLogoutHandler;
import com.example.ecommerce.account.LengthLimitedPasswordEncoder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.savedrequest.NullRequestCache;

/**
 * Spring Security: CSRF protection, security headers and form login on the HTTP session (auth slice 03).
 * Every URL stays public (roadmap A8). Users come from {@code AccountUserDetailsService}, the only
 * {@code UserDetailsService} bean, so Boot generates no default user.
 */
@Configuration
public class SecurityConfig {

    static final String LOGIN_SUCCESS_URL = "/products";
    static final String LOGIN_FAILED_URL = "/login?error";
    static final String LOGGED_OUT_URL = "/login?logout";

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, CartPreservingLogoutHandler cartPreservingLogoutHandler)
            throws Exception {
        http
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .httpBasic(AbstractHttpConfigurer::disable)
                .securityContext(context -> context.securityContextRepository(new HttpSessionSecurityContextRepository()))
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                .sessionManagement(session -> session.sessionFixation(fixation -> fixation.changeSessionId()))
                .formLogin(form -> form
                        .loginPage("/login")
                        .usernameParameter("email")
                        .passwordParameter("password")
                        .successHandler(loginSucceeded())
                        .failureHandler(loginFailed()))
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .addLogoutHandler(cartPreservingLogoutHandler)
                        .invalidateHttpSession(false)
                        .logoutSuccessUrl(LOGGED_OUT_URL));
        // CSRF protection stays enabled (default); with it, logout accepts only POST.
        return http.build();
    }

    /** Always the product list: no request parameter, header or saved request picks the target (auth-03 A1). */
    private static SimpleUrlAuthenticationSuccessHandler loginSucceeded() {
        SimpleUrlAuthenticationSuccessHandler handler = new SimpleUrlAuthenticationSuccessHandler(LOGIN_SUCCESS_URL);
        handler.setAlwaysUseDefaultTargetUrl(true);
        return handler;
    }

    /** Redirect only: unlike SimpleUrlAuthenticationFailureHandler it stores nothing in the session (auth-03 A2). */
    private static AuthenticationFailureHandler loginFailed() {
        return (request, response, exception) -> response.sendRedirect(request.getContextPath() + LOGIN_FAILED_URL);
    }

    /**
     * Account password hashing: bcrypt with the {bcrypt} prefix, never matching a password over 72 bytes.
     */
    @Bean
    PasswordEncoder passwordEncoder() {
        return new LengthLimitedPasswordEncoder();
    }
}
```
Compared with `2ae9097` (the file is identical on `0715481`), this removes the `InMemoryUserDetailsManager` bean and its import, and `.formLogin(AbstractHttpConfigurer::disable)`.

**`GlobalModelAdvice`** - MODIFY `src/main/java/com/example/ecommerce/config/GlobalModelAdvice.java`:
- add `import com.example.ecommerce.account.CurrentUser;` before `import com.example.ecommerce.cart.Cart;`;
- add after `categories()` (after line 34):
```java

    /** The signed-in shopper's email for the header, or {@code null} for a guest. */
    @ModelAttribute("currentUserEmail")
    public String currentUserEmail() {
        return CurrentUser.email();
    }
```

**`GlobalExceptionHandler`** - MODIFY `src/main/java/com/example/ecommerce/web/GlobalExceptionHandler.java`:
- add `import com.example.ecommerce.account.CurrentUser;` before `import com.example.ecommerce.catalog.ProductNotFoundException;`;
- in `view(...)`, after `mav.addObject("status", status.value());`, add:
```java
        mav.addObject("currentUserEmail", CurrentUser.email());
```

**`layout.html`** - MODIFY `src/main/resources/templates/fragments/layout.html`: insert after line 20 (the `cart-link` anchor), at the same indentation:
```html
        <div class="account-nav">
            <a class="account-link" th:if="${currentUserEmail == null}" th:href="@{/login}">Log in</a>
            <th:block th:if="${currentUserEmail != null}">
                <span class="account-email">Signed in as <strong th:text="${currentUserEmail}">email</strong></span>
                <form class="inline" th:action="@{/logout}" method="post">
                    <button type="submit" class="account-logout">Log out</button>
                </form>
            </th:block>
        </div>
```

**`app.css`** - MODIFY `src/main/resources/static/css/app.css`: insert after line 80 (`.visually-hidden ...`), before the `@media` block:
```css

.account-nav { display: flex; align-items: center; gap: .5rem; flex-wrap: wrap; }
.account-email { max-width: 18rem; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.account-logout { padding: .3rem .7rem; }
```

**`templates/account/login.html`** - CREATE (exact):
```html
<!DOCTYPE html>
<html lang="en" xmlns:th="http://www.thymeleaf.org">
<head th:replace="~{fragments/layout :: head('Log in')}"></head>
<body>
<header th:replace="~{fragments/layout :: header}"></header>
<main class="container">
    <div th:replace="~{fragments/layout :: flash}"></div>
    <p class="flash flash-error" role="alert" th:if="${param.error != null}">Invalid email or password.</p>
    <p class="flash flash-success" role="status" th:if="${param.logout != null}">You have been logged out.</p>

    <h1>Log in</h1>

    <form class="account-form" th:action="@{/login}" method="post">
        <label for="email">Email</label>
        <input type="email" id="email" name="email" autocomplete="email" required>

        <label for="password">Password</label>
        <input type="password" id="password" name="password" autocomplete="current-password" required>

        <button type="submit" class="button primary">Log in</button>
    </form>

    <p class="muted">New accounts can log in after the email address is confirmed. Use the link in the confirmation email.</p>
</main>
<footer th:replace="~{fragments/layout :: footer}"></footer>
</body>
</html>
```

**`templates/account/confirmed.html`** - MODIFY (created in slice 02; line 12 on `0715481`): replace the line `    <a class="button" th:href="@{/products}">Continue shopping</a>` with:
```html
    <a class="button primary" th:href="@{/login}">Log in</a>
    <a class="button" th:href="@{/products}">Continue shopping</a>
```

**`ConfirmController`** - MODIFY (created in slice 02; content-anchored, line 83 on `0715481`): in the method `lockFailure`, after the line `mav.addObject("status", HttpStatus.SERVICE_UNAVAILABLE.value());`, add:
```java
        mav.addObject("currentUserEmail", CurrentUser.email());
```
(`CurrentUser` is in the same package, so no import is needed.) Reason: A6, a local `@ExceptionHandler` view bypasses `GlobalModelAdvice`.

**`EcommerceApplicationTests`** - MODIFY `src/test/java/com/example/ecommerce/EcommerceApplicationTests.java` (T1.0, an explicit change to an existing test, testing-standards):
- replace the import `org.springframework.security.provisioning.InMemoryUserDetailsManager` with `com.example.ecommerce.account.AccountUserDetailsService`, placed in its own group before the `org.junit` imports;
- rename the method `shouldNotGenerateDefaultSecurityPassword` (lines 62-69) to `shouldUseOnlyTheAccountUserStoreAndNoDefaultPassword`;
- replace its body with:
```java
        assertThat(context.getBeansOfType(UserDetailsService.class)).hasSize(1);
        assertThat(context.getBean(UserDetailsService.class)).isInstanceOf(AccountUserDetailsService.class);
        assertThat(output.getAll()).doesNotContain("Using generated security password");
```
The test count is unchanged.

**RED skeleton (D5).** `AccountUserDetailsService`, in T1.0: the same class, constructor and signature as Contracts; `loadUserByUsername` returns `null`.
- `null` is D8's skeleton value; the unit tests then fail on assertions (`Expecting actual not to be null`, `Expecting code to raise a throwable`).
- The context still starts with this skeleton. `T2.0`'s RED needs no other skeleton, because `CartPreservingLogoutHandler`, `CurrentUser` and `LoginController` are only used through HTTP.

**Test classes** (AssertJ, Given/When/Then; secrets named `GOOD_SECRET`-style, never `*PASSWORD*`; unique `uuid` emails; time values bound as UTC `LocalDateTime`, slice 02 A3). Shared helper, defined privately in each class that needs it:
```java
// a confirmed account, inserted directly; returns its normalised email
private String confirmedAccount(String prefix, String secret) {
    String email = prefix + "-" + UUID.randomUUID() + "@example.com";
    jdbc.update("INSERT INTO user_account (email, password_hash, created_at) VALUES (?, ?, ?)",
            email, passwordEncoder.encode(secret), LocalDateTime.ofInstant(Instant.now(), ZoneOffset.UTC));
    return email;
}
```

1. **`AccountUserDetailsServiceTest`** (T1.0, package `account`, `@ExtendWith(MockitoExtension.class)`, `@Mock UserAccountRepository accounts`, 6 executions). Covers AC1.
   - `knownAccountShouldGiveItsEmailHashAndUserRole`;
   - `emailShouldBeTrimmedAndLowerCasedBeforeTheLookup` (verifies `findByEmail("ud-<uuid>@example.com")`);
   - `unknownEmailShouldThrowWithAGenericMessage` (the message is exactly `Unknown account`);
   - `@ParameterizedTest @NullAndEmptySource @ValueSource(strings = "a b@example.com") unacceptableEmailShouldThrowWithoutALookup` (3; `verifyNoInteractions(accounts)`).
2. **`LoginLogoutTest`** (T2.0, package `account`, `@SpringBootTest @AutoConfigureMockMvc @ExtendWith(OutputCaptureExtension.class)`, `JdbcTemplate`, `PasswordEncoder`, `SignUpService`, a fresh `MockHttpSession` per test, 12 executions). A cart item is added with `post("/cart/items").session(session).with(csrf()).param("productId", String.valueOf(SeedData.idOf(jdbc, "ELEC-001"))).param("quantity", "1")`. Covers AC3-AC5 and AC7-AC10.
   - `loginPageShouldShowTheFormAndTheConfirmationNote` (AC3);
   - `validLoginShouldChangeTheSessionIdKeepTheCartAndGoToProducts` (AC4; `authenticated().withUsername(email)`; the email is typed as `"  " + email.toUpperCase(Locale.ROOT) + " "`; the login POST sets the requested session id to the session's id, as the browser cookie does, per Gotcha "Requested session id");
   - `@ParameterizedTest @ValueSource(strings = {"unknown", "pending", "wrong"}) failedLoginShouldBeGenericAndStoreNothing(String kind, CapturedOutput output)` (AC5; 3; `unauthenticated()`; `session.getAttribute(WebAttributes.AUTHENTICATION_EXCEPTION)` is null; the output contains neither the email nor the typed secret);
   - `loginErrorPageShouldShowOnlyTheGenericMessage` (AC5);
   - `loginShouldIgnoreRedirectTargetsFromTheRequest` (AC7; `redirectedUrl("/products")`);
   - `loginWithoutCsrfShouldBeForbidden` (AC8);
   - `logoutShouldStartANewSessionKeepTheCartAndDropPlacedOrders` (AC9; put a `PlacedOrders` with `add("ORD-TEST-1")` in the session as `scopedTarget.placedOrders` before logging out; then `session.isInvalid()` is true; `result.getRequest().getSession(false)` is asserted non-null first, so the RED is an assertion failure, and is then used as the new session; finally `GET /products` with the new session is `unauthenticated()`. No header assertion here: the header arrives in Phase 3);
   - `logoutWithoutCsrfShouldBeForbiddenAndKeepTheUserLoggedIn` (AC10);
   - `getLogoutShouldBeNotFoundAndKeepTheUserLoggedIn` (AC10);
   - `loggedOutPageShouldShowTheMessage` (AC9).
3. **`LoginTimingTest`** (T2.0, package `account`, `@SpringBootTest @AutoConfigureMockMvc`, `@MockitoSpyBean PasswordEncoder passwordEncoder`, 3 executions). Covers AC6.
   - `@ParameterizedTest @ValueSource(strings = {"unknown", "pending", "wrong"}) everyFailureShouldCostOnePasswordCheck(String kind)`: set up, then `clearInvocations(passwordEncoder)`, then `POST /login`, then `verify(passwordEncoder, times(1)).matches(eq(typedSecret), anyString())`.
4. **`HeaderAccountControlTest`** (T3.0, package `account`, `@SpringBootTest @AutoConfigureMockMvc`, signed-in requests use `.with(user(email))` from `SecurityMockMvcRequestPostProcessors`, 6 tests). Covers AC11-AC14.
   - `guestHeaderShouldShowLogInAndNoLogOutForm` (AC11);
   - `headerAfterLogoutShouldShowLogIn` (AC11, moved here from AC9 in v2: log in through `POST /login` with a confirmed account (the shared `confirmedAccount` helper), `POST /logout` with CSRF, then `GET /products` with `result.getRequest().getSession(false)` contains `class="account-link" href="/login"` and no `Signed in as`);
   - `signedInHeaderShouldShowTheEmailAndALogOutButton` (AC12);
   - `notFoundPageShouldShowTheSignedInHeader` (AC12; `GET /products/999999999` → 404);
   - `headerAndLoginPageShouldNeverLinkToSignUp` (AC13);
   - `confirmedPageShouldLinkToLogIn` (AC14).
5. **`ConfirmLockFailureTest`** (T3.0, slice 02's existing class; an explicit addition, testing-standards: the existing test `secondLockFailureShouldShowTheGenericErrorPage` is not changed, 1 new test). Covers AC12 (A6, the controller-local handler).
   - add the import `import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;` directly after the existing `...SecurityMockMvcRequestPostProcessors.csrf;` import;
   - add this method after `secondLockFailureShouldShowTheGenericErrorPage` (exact). `confirmAccountService` is the class's `@MockitoBean`, so the token needs no `ConfirmationStore`:
```java

    @Test
    void lockFailurePageShouldShowTheSignedInHeader() throws Exception {
        String email = "lock-hdr-" + UUID.randomUUID() + "@example.com";
        when(confirmAccountService.confirm(any())).thenThrow(new CannotAcquireLockException("lock-detail"));

        String html = mockMvc.perform(post("/signup/confirm").with(user(email)).with(csrf()).param("token", "any-token"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(view().name("error/error"))
                .andReturn().getResponse().getContentAsString();

        assertThat(html).as("lockFailure bypasses GlobalModelAdvice (A6)")
                .contains("Signed in as <strong>" + email + "</strong>");
    }
```

Expected: 6 + 12 + 3 + 6 + 1 = **28 new**, and 0 removed.

### Gotchas
- **`@MockitoSpyBean PasswordEncoder`** gives `LoginTimingTest` its own context. `DaoAuthenticationProvider` gets the spy, because Boot hands it the `PasswordEncoder` bean. `passwordEncoder.encode(...)` in the setup is a different method, so `clearInvocations` before the POST is still needed for clarity.
- **Session ids in MockMvc.** `MockHttpServletRequest.changeSessionId()` changes the id of the same `MockHttpSession` object. Read the id before the login into a local variable, then compare with `session.getId()` after it.
- **Requested session id (v5, spring-test 7.0.10).** Spring Security's `AbstractSessionFixationProtectionStrategy` changes the id only when the request had a session and `request.isRequestedSessionIdValid()` is true. Since spring-test 7.0.10, `MockHttpServletRequest.isRequestedSessionIdValid()` is true only when the requested session id equals the session's id, and MockMvc's `.session(session)` sets no requested id. A browser sends its `JSESSIONID` cookie, so the AC4 login POST models that: `.with(r -> { r.setRequestedSessionId(session.getId()); return r; })`. Only that test needs it; no production change.
- **After logout** the `MockHttpSession` passed in is invalid. Use `result.getRequest().getSession(false)` for later requests.
- **`authenticated()` and `unauthenticated()`** come from `SecurityMockMvcResultMatchers`. `csrf()` and `user()` come from `SecurityMockMvcRequestPostProcessors`.
- **RED for T2.0.** Before T2.1 there is no `/login` handler and form login is disabled.
  - `GET /login` gives 404, and `POST /login` gives 404 or 405.
  - `POST /logout` with CSRF: Spring Security's default logout filter is active even before T2.1 (`logout()` is on by default). It redirects to `/login?logout` and invalidates the whole session, so the cart assertion fails.
  - `LoginTimingTest` fails on `Wanted but not invoked: passwordEncoder.matches(...)`.

  All of these are assertion failures. Record them.
- **The CSRF token changes after login** (`CsrfAuthenticationStrategy`). MockMvc's `csrf()` creates a valid token per request, so tests are not affected.
- **`TemplateHeadFragmentTest` and `TemplateFieldIdsTest`** scan every template. `login.html` uses the head fragment and literal ids without `th:field`, so both stay green.
- **`SignUpSecurityTest.signUpShouldNotBeLinkedFromTheShop`** stays green: the header has no `/signup` link (D3).
- **JDK (A8).** Every `mvnw.cmd` call needs the JDK 21 prefix.

## Commands
Every row runs in its own PowerShell call with `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12";` first (A8).

| Purpose | Command | Baseline |
|---|---|---|
| build + all gates | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp clean verify` | N02 = 343 tests, 0 failures, 0 errors on `0715481` (slice 02 done, measured with `clean` in v4) |
| static | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp compile checkstyle:check spotbugs:check` | passes after slice 02 |
| focused Phase 1 | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=AccountUserDetailsServiceTest,EcommerceApplicationTests"` | `EcommerceApplicationTests` 3/3 on `0715481` |
| focused Phase 2 | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=LoginLogoutTest,LoginTimingTest,EcommerceApplicationTests,SignUpSecurityTest,CartControllerTest"` | `SignUpSecurityTest` 6/6 and `CartControllerTest` 21/21 on `0715481` |
| focused Phase 3 | `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd -B -ntp test "-Dtest=HeaderAccountControlTest,ConfirmControllerTest,ConfirmLockFailureTest,Template*,Rendered*"` | `ConfirmControllerTest` 10/10, `ConfirmLockFailureTest` 1/1, `Template*` + `Rendered*` 14/14 (4 classes) on `0715481` |
| no mail or events | Git Bash, below the table | prints nothing (AC15) |
| security grep | the six checklist commands of `.claude/skills/security-privacy-standards/SKILL.md` | the same explained hits as slice 02 |
| coverage | after `clean verify`: `Select-String -Path target\site\jacoco\jacoco.csv -Pattern 'AccountUserDetailsService\|CartPreservingLogoutHandler\|CurrentUser\|LoginController'` | each at or above 80% of lines |
| PR checks | `gh pr checks 13 --watch` | green after slice 02 (`0715481`) |
| Sonar (read-only) | `curl.exe -s "https://sonarcloud.io/api/qualitygates/project_status?projectKey=aplintell_ecommerce-app&pullRequest=13"` and `curl.exe -s "https://sonarcloud.io/api/hotspots/search?projectKey=aplintell_ecommerce-app&pullRequest=13&status=TO_REVIEW"` | OK after slice 02 |

In the table, `\|` stands for a plain `|` in the shell command.

**No mail or events** (Git Bash; the base is the post-slice-02 head `0715481`, so only this slice's files are scanned; "mail" alone would match every "email"):
```bash
git diff --name-only 071548112428a0b92ea4532fec33dc6900bafcde -- src/main | xargs grep -l -E 'jakarta\.mail|org\.springframework\.mail|org\.springframework\.kafka|ApplicationEventPublisher|email_request'
```
Expected: no output (grep exits 1).

## Run the app
The full browser path (sign up, email, confirm, log in, log out) is **slice 06's runtime evidence**. Before that, no production code issues a token, so no real account can be created through the UI (roadmap A9). T4.1 checks what can be checked now, at desktop width and at 375 px, with `$env:JAVA_HOME="C:\Program Files\Java\jdk-21.0.12"; .\mvnw.cmd spring-boot:run`:
1. http://localhost:8080/products shows `Log in` in the header, and no `Sign up`. At 375 px the header wraps without horizontal scrolling.
2. `Log in` opens the form. The labels are clickable; Tab moves through email, password and the button; the note is visible.
3. Submitting `nobody@example.com` / `Wrong#12345` shows `Invalid email or password.`, and the app console shows neither value.
4. http://localhost:8080/logout (a GET in the address bar) gives the 404 page.
5. Stop with Ctrl+C.

## Phases

### Phase 1: User lookup
**Agent:** `qa-tester` (T1.0), `fullstack-dev` (T1.1)
**Depends on:** slice 02 done
**Red:** T1.0. The 6 `AccountUserDetailsServiceTest` executions fail on assertions against the skeleton (`Expecting actual not to be null`, `Expecting code to raise a throwable`). `EcommerceApplicationTests.shouldUseOnlyTheAccountUserStoreAndNoDefaultPassword` fails on `Expected size: 1 but was: 2` (the skeleton is a second `UserDetailsService` next to the empty in-memory one).

**Verify:**
1. Focused Phase 1 → `Tests run: 9, Failures: 0, Errors: 0` (6 + 3).
2. Static → 0 Checkstyle violations, `BugInstance size is 0`.
3. Commit `feat(account): load login users from confirmed accounts [auth 03/09]`.

- [x] **T1.0** TEST CREATE `src/test/java/com/example/ecommerce/account/AccountUserDetailsServiceTest.java` per "Test classes" 1, plus the skeleton `AccountUserDetailsService.java` (D5). MODIFY `EcommerceApplicationTests.java` per Contracts (an explicit change to an existing test). Run focused Phase 1 and record the RED. Pattern: `SignUpServiceTest.java`. Covers: AC1, AC2
- [x] **T1.1** MODIFY `AccountUserDetailsService.java` to Contracts exactly. MODIFY `SecurityConfig.java`: delete the `InMemoryUserDetailsManager` bean method with its javadoc (lines 29-35) and its import (line 9). Nothing else changes; T2.1 replaces the whole file. Covers: AC1, AC2

After T1.1 there is exactly one `UserDetailsService` (the account store), and form login is still disabled, so nothing changes for shoppers yet. Every commit in this slice leaves the full build green.

### Phase 2: Login and logout
**Agent:** `qa-tester` (T2.0), `fullstack-dev` (T2.1)
**Depends on:** Phase 1
**Red:** T2.0. `LoginLogoutTest` fails on status, redirect and session assertions (Gotchas). `LoginTimingTest` fails on `Wanted but not invoked`. One test passes already and is recorded as a guard, not RED: `loginWithoutCsrfShouldBeForbidden` (the CSRF filter answers 403 before form login exists, and the session stays unauthenticated).

**Verify:**
1. Focused Phase 2 → 0 failures and 0 errors: `LoginLogoutTest` 12/12, `LoginTimingTest` 3/3, `EcommerceApplicationTests` 3/3, `SignUpSecurityTest` 6/6, `CartControllerTest` 21/21.
2. Build → N02 + 21 = 364, 0 failures.
3. Static → 0 / 0.
4. Commit `feat(account): session login and POST logout that keeps the cart [auth 03/09]`.

- [x] **T2.0** TEST CREATE `LoginLogoutTest.java` and `LoginTimingTest.java` per "Test classes" 2-3. Run focused Phase 2 and record the RED. Pattern: `CartControllerTest.java:37-57`, `SignUpSecurityTest.java:36-72`. Covers: AC3, AC4, AC5, AC6, AC7, AC8, AC9, AC10
- [x] **T2.1** CREATE `CartPreservingLogoutHandler.java`, `LoginController.java` and `templates/account/login.html`, and REPLACE `SecurityConfig.java`, all per Contracts. Pattern: `SecurityConfig.java:1-44`, `signup.html:1-26`. Covers: AC3, AC4, AC5, AC6, AC7, AC8, AC9, AC10, AC15

### Phase 3: Header control
**Agent:** `qa-tester` (T3.0), `fullstack-dev` (T3.1, T3.2)
**Depends on:** Phase 2
**Red:** T3.0. `guestHeaderShouldShowLogInAndNoLogOutForm`, `signedInHeaderShouldShowTheEmailAndALogOutButton`, `notFoundPageShouldShowTheSignedInHeader`, `headerAfterLogoutShouldShowLogIn`, `confirmedPageShouldLinkToLogIn` and `ConfirmLockFailureTest.lockFailurePageShouldShowTheSignedInHeader` fail on `Expecting actual ... to contain`. `headerAndLoginPageShouldNeverLinkToSignUp` already passes; this is recorded as a guard, not as RED.

**Verify:**
1. Focused Phase 3 → 0 failures and 0 errors: `HeaderAccountControlTest` 6/6, `ConfirmLockFailureTest` 2/2, and `ConfirmControllerTest`, `Template*` and `Rendered*` all pass.
2. Static → 0 / 0.
3. Commit `feat(account): log in and log out control in the header [auth 03/09]`.

- [x] **T3.0** TEST CREATE `src/test/java/com/example/ecommerce/account/HeaderAccountControlTest.java` per "Test classes" 4. MODIFY `src/test/java/com/example/ecommerce/account/ConfirmLockFailureTest.java` per "Test classes" 5 (an explicit addition of one test; the existing test is unchanged). Run focused Phase 3 and record the RED. Pattern: `ConfirmLockFailureTest.java:50-71`. Covers: AC11, AC12, AC13, AC14
- [x] **T3.1** CREATE `CurrentUser.java`. MODIFY `GlobalModelAdvice.java`, `GlobalExceptionHandler.java` and `ConfirmController.java` (content-anchored, method `lockFailure`), all per Contracts. Pattern: `GlobalModelAdvice.java:26-34`. Covers: AC11, AC12
- [x] **T3.2** MODIFY `fragments/layout.html`, `static/css/app.css` and `account/confirmed.html` per Contracts. Pattern: `layout.html:20`, `app.css:20`. Covers: AC11, AC12, AC13, AC14

### Phase 4: Evidence
**Agent:** `qa-tester`
**Depends on:** Phase 3
**Red:** none (evidence only).

**Verify:**
1. Build → N02 + 28 = 371 tests (floor N02 + 21 = 364), 0 failures and 0 errors, 0 Checkstyle violations, `BugInstance size is 0`, `jacoco.xml` present.
2. The no-mail grep prints nothing.
3. Security grep → no unexplained hit.
4. Coverage → each new class at or above 80% of lines.

- [x] **T4.1** RUN and record in the Execution log:
  1. Phase 4 Verify 1-4.
  2. "Run the app" steps 1-5, at desktop width and at 375 px, as described text (no screenshots of the account email).
  3. Push to `feature/auth-01-account-signup`. Then `gh pr checks 13 --watch` → all five checks pass, and the two Sonar calls → `"status":"OK"` and 0 `TO_REVIEW` hotspots. Otherwise fix in code, or hand hotspots to the user.
  4. Set `status: done` after 1-3.

  Covers: AC16, AC17

## Test plan
| AC | Test type | Test file | What it proves | Evidence | Evidence steps and expected result |
|---|---|---|---|---|---|
| AC1 | unit (Mockito) | `AccountUserDetailsServiceTest` | Lookup by normalised email; generic misses | tests-only | Focused Phase 1 → 6/6 |
| AC2 | context | `EcommerceApplicationTests` | One user store; no generated password | cli-output | Focused Phase 1 and 2 |
| AC3 | MockMvc | `LoginLogoutTest` | Login form content | cli-output | Focused Phase 2; Run the app step 2 |
| AC4 | MockMvc | `LoginLogoutTest` | Login, a new session id, cart kept | cli-output | Focused Phase 2 |
| AC5 | MockMvc + output capture | `LoginLogoutTest` | One generic failure; nothing in the session or logs | cli-output | Focused Phase 2; Run the app step 3 |
| AC6 | MockMvc + spy | `LoginTimingTest` | One bcrypt check per failure kind | cli-output | Focused Phase 2 |
| AC7 | MockMvc | `LoginLogoutTest` | No open redirect | cli-output | Focused Phase 2 |
| AC8 | MockMvc | `LoginLogoutTest` | Login CSRF | cli-output | Focused Phase 2 |
| AC9 | MockMvc | `LoginLogoutTest` | Logout: new session, cart kept, orders dropped, unauthenticated afterwards | cli-output | Focused Phase 2 |
| AC10 | MockMvc | `LoginLogoutTest` | Logout is POST with CSRF only | cli-output | Focused Phase 2; Run the app step 4 |
| AC11 | MockMvc | `HeaderAccountControlTest` | Guest header, also right after logout | cli-output | Focused Phase 3; Run the app step 1 |
| AC12 | MockMvc | `HeaderAccountControlTest`, `ConfirmLockFailureTest` | Signed-in header, also on the 404 page and on the 503 lock-failure page | cli-output | Focused Phase 3 |
| AC13 | MockMvc | `HeaderAccountControlTest` | No sign-up link yet (A9; slice 08 adds it) | cli-output | Focused Phase 3; Run the app step 1 |
| AC14 | MockMvc | `HeaderAccountControlTest` | The confirmed page links to login | cli-output | Focused Phase 3 |
| AC15 | grep | - | Login and logout send no email | cli-output | The no-mail grep prints nothing |
| AC16 | full suite + static | all | No regression | cli-output | Build → N02 + 28 = 371, 0 failures; 0 Checkstyle; 0 SpotBugs |
| AC17 | CI + Sonar | PR #13 | Green CI, quality gate OK | cli-output / http | `gh pr checks 13`; Sonar calls |

## Edge cases and errors
- **Email typed with upper case or spaces** → normalised before the lookup (AC1, AC4).
- **Password over 72 bytes** → `LengthLimitedPasswordEncoder` never matches it, so it gets the generic failure.
- **A pending sign-up tries to log in** → the generic failure. The login page note explains that confirmation comes first (D4).
- **Logout with an expired session** → there is no old session; the handler does nothing, and the redirect still goes to `/login?logout`.
- **Logout with an empty cart** → a new session is still created by the redirect's next request; nothing is copied.
- **Back button after logout** → the cached page is not reused (`Cache-Control: no-store`), and the next request shows the guest header.
- **Login while already signed in as another account** → the session switches to the new user, and its id changes.
- **A double-submitted login** → the second POST uses a CSRF token that was replaced on login, so it gets `403`. That is harmless, because the user is already signed in.

## Rollback
- Before merge: revert this slice's commits on `feature/auth-01-account-signup` (`git revert <sha>...`, newest first) in a new commit. Slice 02 stays.
- After merge: revert the PR #13 merge in a PR. There is no schema change in this slice.

## Revision log
- v1 2026-12-03: first draft (slice 03 of PR #13, roadmap v9 and A19). It covers:
  - session login replacing the empty `InMemoryUserDetailsManager`, and `EcommerceApplicationTests` updated explicitly;
  - generic failures with equal bcrypt work;
  - `NullRequestCache` and a fixed success target (A1);
  - POST-only logout that keeps the cart (D6);
  - a minimal header control;
  - the static login note for unconfirmed users (D4);
  - no `Sign up` link yet (D3, OD8).
- v2 2026-12-03: review round 1 (NEEDS_CHANGES) applied, with roadmap v10. Status stays `draft`.
  - R3-1: AC9's Phase 2 test no longer asserts the header `Log in` link, which only arrives in T3.2. It asserts that the new session is `unauthenticated()`. The "Log in after logout" check moves to AC11 and the new Phase 3 test `HeaderAccountControlTest.headerAfterLogoutShouldShowLogIn`.
  - R3-5 plus R3-1: the slice adds 27 tests (6 + 12 + 3 + 6). On top of slice 02's 338 planned, that gives 365 planned, floor N02 + 21 (AC16, Commands, Phase 3 and 4 Verify, Test plan).
  - R3-2: `base_commit` is the real research base `2ae90978b5112ef9a1b8e083110bac0b57f3bca8`. The new Context "Anchor check" marks the two anchors slice 02 creates (`confirmed.html`, `ConfirmController.lockFailure`) as content-anchored, and requires re-verifying every `path:line` on the post-02 head before approval.
  - R3-3: `loginWithoutCsrfShouldBeForbidden` passes before T2.1 and is recorded as a guard in Phase 2's RED.
  - R3-4: A3 cites `spring-security-core` 7.1.2. Out of scope cites roadmap OD7 for password reset.
  - Follow-up of slice 02 R2-1: the lock-failure handler is now local to `ConfirmController`, so T3.1 also adds `currentUserEmail` to `ConfirmController.lockFailure` (A6).
  - OD8 closed by the user (option B): D3, D4, the Goal and AC13 say the `Sign up` link arrives at the end of PR #13, in slice 08 after the purge (07). The Out of scope numbers follow roadmap v10.
- v3 2026-12-03: check after slice 02's SpotBugs `PLAN_DEFECT`. New A10 records, class by class, why no `EI_EXPOSE_REP2` exclusion is needed here. No Contract, task or count changes. Status stays `draft`.
- v4 2026-12-03: pre-build revision on the post-slice-02 head `071548112428a0b92ea4532fec33dc6900bafcde`. Status stays `approved` (mechanical updates plus the review-round-2 nits already agreed).
  - Anchor check run: every `path:line` holds unchanged; `confirmed.html` `Continue shopping` is line 12; `ConfirmController.lockFailure` is lines 77-85 with the `status` line at 83. No anchor is missing. Context "Anchor check", the `confirmed.html` and `ConfirmController` Contracts and the frontmatter comment record this.
  - N02 = 343 (slice 02's fix round added 5 tests to the 338 planned; confirmed by `clean verify` on `0715481`: `Tests run: 343, Failures: 0, Errors: 0, Skipped: 0`). Commands baselines now cite `0715481`.
  - Nit N1: `ConfirmLockFailureTest.lockFailurePageShouldShowTheSignedInHeader` (Test classes 5, T3.0, Phase 3 RED and Verify `ConfirmLockFailureTest` 2/2, AC12 and its Test plan row). New tests 27 → 28 (6 + 12 + 3 + 6 + 1); totals: Phase 2 build N02 + 21 = 364, final N02 + 28 = 371 with floor N02 + 21 = 364 (AC16, Phase 2 and 4 Verify, Test plan AC16).
  - Nit N2: the no-mail grep diffs against `0715481` instead of a placeholder base, so only this slice's files are scanned.
  - Slice 02's later changes (`ConfirmationStore.Attempt` package-private, `TokenCodec.newDigest(String)`, `ConfirmationStore.now()` truncated to micros) are not referenced by this slice; the new test mocks `ConfirmAccountService` and needs no token.
- v5 2026-12-03: `PLAN_DEFECT` at T2.1 (Execution log): the AC4 session-fixation assertion cannot pass under spring-test 7.0.10 because MockMvc sends no requested session id. User decision: model the browser's session cookie in that one test. New Gotcha "Requested session id"; Test classes 2 (`validLoginShouldChangeTheSessionIdKeepTheCartAndGoToProducts`) sets the requested session id on its login POST, an explicit change to a T2.0 test. No Contract, AC, task or count changes (still 28 new, 371 total).

## Execution log
(Written during the build only.)
- 2026-12-03 build started on feature/auth-01-account-signup at 4efdaa7 (PR #13), after slice 02 done and the v4 anchor re-check on 0715481; baseline clean verify 343 tests, 0 Checkstyle violations, BugInstance size is 0 (measured by prp-writer on 0715481). status approved -> in-progress.
- 2026-12-03 Phase 1 RED (T1.0, qa-tester; re-run by the orchestrator): focused Phase 1 'Tests run: 9, Failures: 7, Errors: 0'. The 6 AccountUserDetailsServiceTest executions fail with 'Expecting actual not to be null' (:49, :62) or 'Expecting code to raise a throwable.' (:71, :80 x3), and EcommerceApplicationTests.shouldUseOnlyTheAccountUserStoreAndNoDefaultPassword fails with 'Expected size: 1 but was: 2' (:65). The other 2 context tests pass; all failures are assertion failures, as predicted. The skeleton omits the UNKNOWN constant and its unused imports.
- 2026-12-03 Phase 1 GREEN (T1.1, orchestrator): AccountUserDetailsService exactly per Contracts; the SecurityConfig InMemoryUserDetailsManager bean, its javadoc and its import are removed, nothing else changed. Full clean verify: 349 tests (343 + 6), 0 failures, 0 errors; 0 Checkstyle violations; BugInstance size is 0; BUILD SUCCESS.- 2026-12-03 Phase 1 commit 09706b5. Phase 2 RED (T2.0, qa-tester; re-run by the orchestrator): focused Phase 2 'Tests run: 45, Failures: 14, Errors: 0'. LoginLogoutTest 11/12 fail on status assertions ('Status expected:<200|302> but was:<404>'); the three logout tests fail at the shared logIn step (:252), which asserts the real POST /login, so they fail before the cart assertions the Gotchas predicted. LoginTimingTest 3/3 fail with 'Wanted but not invoked: passwordEncoder.matches(...)'. Guard loginWithoutCsrfShouldBeForbidden passes. EcommerceApplicationTests 3/3, SignUpSecurityTest 6/6 and CartControllerTest 21/21 pass.
- 2026-12-03 PLAN_DEFECT at T2.1 (fullstack-dev). The four T2.1 files are verbatim Contracts; Checkstyle 0, BugInstance size is 0 (A10 holds). Focused Phase 2: 'Tests run: 45, Failures: 1': validLoginShouldChangeTheSessionIdKeepTheCartAndGoToProducts:112 '[session fixation protection] Expecting actual: "10" not to be equal to: "10"'. Cause: the test classpath has spring-test 7.0.10, whose MockHttpServletRequest.isRequestedSessionIdValid() is true only when the requested session id matches the session; MockMvc .session(session) sets no requested id, and Spring Security's AbstractSessionFixationProtectionStrategy changes the id only when hadSessionAlready && isRequestedSessionIdValid(). The TRACE output (scratchpad trace.txt) shows ChangeSessionIdAuthenticationStrategy invoked and skipping. In a container the browser's JSESSIONID makes the id valid, so the production code is correct; the AC4 test and the 'Session ids in MockMvc' Gotcha model the request wrongly. Build stopped; status in-progress -> draft. T2.1 files uncommitted in the working tree.
- 2026-12-03 User chose "Send session cookie"; re-planned as v5 (Gotcha "Requested session id", Test classes 2). status draft -> in-progress. The login POST in validLoginShouldChangeTheSessionIdKeepTheCartAndGoToProducts now sets the requested session id. Phase 2 GREEN (T2.1 by fullstack-dev, verbatim Contracts): full clean verify 364 tests (N02 343 + 6 + 15), 0 failures, 0 errors; 0 Checkstyle violations; BugInstance size is 0; BUILD SUCCESS.
- 2026-12-03 Phase 2 commit 0f69dd7. Phase 3 RED (T3.0, qa-tester; re-run by the orchestrator): focused Phase 3 'Tests run: 32, Failures: 6, Errors: 0'. HeaderAccountControlTest 5/6 and ConfirmLockFailureTest.lockFailurePageShouldShowTheSignedInHeader fail on 'Expecting actual ... to contain'. Guard headerAndLoginPageShouldNeverLinkToSignUp passes; ConfirmControllerTest 10/10 and Template*/Rendered* 14/14 pass. Test-setup gap (minor, no Contract change): CartPreservingLogoutHandler creates a new session only when the old one held a cart, so headerAfterLogoutShouldShowLogIn first adds a cart item; a cartless logout leaves no session and the next request is a guest anyway.
- 2026-12-03 Phase 3 GREEN (T3.1, T3.2 by fullstack-dev, verbatim Contracts): focused Phase 3 32/32. Orchestrator clean verify: 371 tests (summed from surefire reports), 0 failures, 0 errors; 0 Checkstyle violations; BugInstance size is 0; BUILD SUCCESS. git diff --exit-code 0715481 -- src/main/resources/db/migration exits 0.
- 2026-12-03 Phase 3 commit 08dbdc9. Phase 4 QA (qa-tester): clean verify 371/0/0, 0 Checkstyle, BugInstance size is 0, jacoco.xml present, no "Using generated security password"; no-mail grep (base 0715481) prints nothing; security grep only the 3 known hits; coverage AccountUserDetailsService 12/12, CartPreservingLogoutHandler 8/9, CurrentUser 5/5, LoginController 2/2. App run: guest header 'Log in' link; /login markup per AC3; bad login gives 302 /login?error with the generic message and nothing in the log; GET /logout 404; POST /logout and POST /login without CSRF 403; /login?logout message; /signup/confirmed links to /login; no href="/signup. A real-account login at runtime was not possible (no token issuing until slice 05/06, A9); 375 px checked in CSS only (MANUAL). AC1-AC16 MET, AC17 MANUAL. QA PASS.
- 2026-12-03 Phase 4 code review (prp-reviewer, Mode 2): PASS. Both recorded deviations judged sound. R1 minor: no test for logout without a cart. R2 nit: CART_ATTRIBUTE "scopedTarget.cart" relies on Spring's scoped-proxy naming (the logout test catches a rename). Fixed R1: LoginLogoutTest.logoutWithoutACartShouldLeaveNoSessionAndAGuest (redirect /login?logout, old session invalidated, no new session, next request unauthenticated). Full clean verify 372 tests (planned 371 + 1), 0 failures, 0 errors; 0 Checkstyle violations; BugInstance size is 0.
- 2026-12-03 Commit 07e6b69 pushed. gh pr checks 13 (run 47066800887): Build and test (JDK 21), Checkstyle, SpotBugs, Tests and coverage, SonarQube Cloud analysis and SonarCloud Code Analysis all pass. Sonar PR 13: gate OK, 0 open issues, 0 TO_REVIEW hotspots. AC17 MET. T4.1 done; status in-progress -> done. The user asked to pause the series after this slice (slices 04-09 not started).
