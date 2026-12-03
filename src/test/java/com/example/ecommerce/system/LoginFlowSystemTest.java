package com.example.ecommerce.system;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.example.ecommerce.support.Mailpit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Drives the running docker compose stack the way a browser would: real cookies, real CSRF tokens,
 * and forms posted to the action the page rendered. Run it with {@code sh scripts/system-test.sh}.
 */
@EnabledIfSystemProperty(named = "systemTest", matches = "true")
class LoginFlowSystemTest {

    private static final URI APP = URI.create("http://localhost:8080");
    private static final String EMAIL = "demo@example.com";
    private static final String PASSWORD = "demo-password-1";
    private static final Pattern LINK =
            Pattern.compile("http://localhost:8080/login/confirm\\?token=[A-Za-z0-9_-]{43}");

    private final Mailpit mailpit = new Mailpit("http://localhost:8025");

    @BeforeEach
    void emptyMailbox() {
        mailpit.deleteAll();
    }

    @Test
    void loginConfirmAndLogoutOverHttp() throws Exception {
        Browser browser = new Browser();

        // Guest: put something in the cart, then open the login page.
        String products = browser.page("/products");
        assertGuestHeader(products);
        Matcher productLink = Pattern.compile("href=\"(/products/\\d+)\"").matcher(products);
        assertThat(productLink.find()).isTrue();
        Form addToCart = Form.in(browser.page(productLink.group(1)), "/cart/items");
        assertThat(browser.submit(addToCart, Map.of("quantity", "1")).statusCode()).isEqualTo(302);

        Form loginForm = Form.in(browser.page("/login"), "/login");

        // A POST without the CSRF token is refused.
        assertThat(browser.post("/login", Map.of("email", EMAIL, "password", PASSWORD)).statusCode())
                .isEqualTo(403);

        // Step one: the password. Nobody is logged in yet.
        HttpResponse<String> submitted = browser.submit(loginForm, Map.of("email", EMAIL, "password", PASSWORD));
        assertRedirect(submitted, "/login/check-email");
        assertThat(browser.page("/login/check-email")).contains("Check your email");
        assertRedirect(browser.get("/account"), "/login");

        // Step two: the link from the email.
        Mailpit.Message mail = mailpit.awaitMessagesTo(EMAIL, 1).getFirst();
        assertThat(mail.subject()).isEqualTo("Confirm your login");
        URI link = linkIn(mail);
        String confirmPage = browser.page(link.getRawPath() + "?" + link.getRawQuery());
        assertThat(confirmPage).contains("Confirm login");

        String sessionBefore = browser.sessionId();
        assertRedirect(browser.submit(Form.in(confirmPage, "/login/confirm"), Map.of()), "/account");
        String sessionAfter = browser.sessionId();
        assertThat(sessionAfter).isNotEqualTo(sessionBefore);

        String account = browser.page("/account");
        assertThat(account).contains("You are logged in as Demo Shopper", EMAIL);
        assertLoggedInHeader(account);
        assertLoggedInHeader(browser.page("/products"));
        String cart = browser.page("/cart");
        assertLoggedInHeader(cart);
        assertThat(cart).contains("Cart (1)");

        // The session id from before the login is worthless, and the link works only once.
        assertRedirect(getWithSessionCookie("/account", sessionBefore), "/login");
        assertThat(new Browser().get(link.getRawPath() + "?" + link.getRawQuery()).statusCode()).isEqualTo(400);

        // Keep the logged-in cookie to replay it by hand; first show that the replay works.
        assertThat(getWithSessionCookie("/account", sessionAfter).statusCode()).isEqualTo(200);

        Form logout = Form.in(browser.page("/account"), "/logout");
        assertRedirect(browser.submit(logout, Map.of()), "/login?logout");
        String loggedOut = browser.page("/login?logout");
        assertThat(loggedOut).contains("You have been logged out.");
        assertGuestHeader(loggedOut);
        assertRedirect(browser.get("/account"), "/login");
        assertRedirect(getWithSessionCookie("/account", sessionAfter), "/login");
    }

    /** A6: request the link in one browser, confirm it in another that has no cookies yet. */
    @Test
    void confirmLinkWorksInAnotherBrowser() throws Exception {
        Browser laptop = new Browser();
        Form loginForm = Form.in(laptop.page("/login"), "/login");
        assertRedirect(laptop.submit(loginForm, Map.of("email", EMAIL, "password", PASSWORD)),
                "/login/check-email");
        URI link = linkIn(mailpit.awaitMessagesTo(EMAIL, 1).getFirst());

        Browser phone = new Browser();
        String confirmPage = phone.page(link.getRawPath() + "?" + link.getRawQuery());
        assertRedirect(phone.submit(Form.in(confirmPage, "/login/confirm"), Map.of()), "/account");

        assertThat(phone.page("/account")).contains("You are logged in as Demo Shopper");
        assertRedirect(laptop.get("/account"), "/login");
    }

    private static URI linkIn(Mailpit.Message mail) {
        Matcher matcher = LINK.matcher(mail.text());
        assertThat(matcher.find()).as("confirmation link in the email").isTrue();
        return URI.create(matcher.group());
    }

    /** Sends exactly the given cookie, with no cookie handling that could drop it. */
    private static HttpResponse<String> getWithSessionCookie(String path, String sessionId)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(APP.resolve(path))
                .header("Cookie", "JSESSIONID=" + sessionId).GET().build();
        return HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
                .send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static void assertRedirect(HttpResponse<String> response, String target) {
        assertThat(response.statusCode()).isEqualTo(302);
        URI location = APP.resolve(response.headers().firstValue("Location").orElseThrow());
        assertThat(location).isEqualTo(APP.resolve(target));
    }

    private static void assertGuestHeader(String html) {
        assertThat(header(html)).contains("href=\"/login\"", "Log in").doesNotContain("Log out", "Demo Shopper");
    }

    private static void assertLoggedInHeader(String html) {
        assertThat(header(html)).contains("Demo Shopper", "Log out", "action=\"/logout\"")
                .doesNotContain("href=\"/login\"");
    }

    private static String header(String html) {
        return html.substring(html.indexOf("<header"), html.indexOf("</header>"));
    }

    /** A POST form as rendered: its action and its hidden fields, including the CSRF token. */
    private record Form(String action, Map<String, String> hidden) {

        static Form in(String html, String actionPath) {
            Matcher form = Pattern.compile("(?s)<form\\b([^>]*)>(.*?)</form>").matcher(html);
            while (form.find()) {
                String action = attribute(form.group(1), "action");
                if (action == null || !action.equals(actionPath) || !"post".equals(attribute(form.group(1), "method"))) {
                    continue;
                }
                Map<String, String> hidden = new LinkedHashMap<>();
                Matcher input = Pattern.compile("<input\\b[^>]*type=\"hidden\"[^>]*>").matcher(form.group(2));
                while (input.find()) {
                    hidden.put(attribute(input.group(), "name"), attribute(input.group(), "value"));
                }
                assertThat(hidden).containsKey("_csrf");
                return new Form(action, hidden);
            }
            throw new AssertionError("No POST form for " + actionPath);
        }

        private static String attribute(String tag, String name) {
            Matcher matcher = Pattern.compile("\\b" + name + "=\"([^\"]*)\"").matcher(tag);
            return matcher.find() ? matcher.group(1) : null;
        }
    }

    /** One browser: its own cookie jar, redirects not followed so that they can be checked. */
    private static final class Browser {

        private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        private final HttpClient http = HttpClient.newBuilder()
                .cookieHandler(cookies)
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5))
                .build();

        HttpResponse<String> get(String path) throws IOException, InterruptedException {
            return send(HttpRequest.newBuilder(APP.resolve(path)).GET());
        }

        String page(String path) throws IOException, InterruptedException {
            HttpResponse<String> response = get(path);
            assertThat(response.statusCode()).as(path.split("\\?")[0]).isEqualTo(200);
            return response.body();
        }

        HttpResponse<String> submit(Form form, Map<String, String> fields) throws IOException, InterruptedException {
            Map<String, String> all = new LinkedHashMap<>(form.hidden());
            all.putAll(fields);
            return post(form.action(), all);
        }

        HttpResponse<String> post(String path, Map<String, String> fields)
                throws IOException, InterruptedException {
            String body = fields.entrySet().stream()
                    .map(field -> encode(field.getKey()) + "=" + encode(field.getValue()))
                    .collect(Collectors.joining("&"));
            return send(HttpRequest.newBuilder(APP.resolve(path))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(body)));
        }

        String sessionId() {
            return cookies.getCookieStore().getCookies().stream()
                    .filter(cookie -> cookie.getName().equals("JSESSIONID"))
                    .map(HttpCookie::getValue)
                    .findFirst().orElseThrow();
        }

        private HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
            return http.send(request.timeout(Duration.ofSeconds(15)).build(), HttpResponse.BodyHandlers.ofString());
        }

        private static String encode(String value) {
            return URLEncoder.encode(value, StandardCharsets.UTF_8);
        }
    }
}
