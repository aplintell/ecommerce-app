package com.example.ecommerce.auth;

import java.util.List;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class LoginController {

    static final String BAD_CREDENTIALS_MESSAGE = "Invalid email or password.";
    static final String SEND_FAILED_MESSAGE = "We could not send the confirmation email. Please try again.";

    private final LoginService loginService;
    private final LoginTokenService tokenService;
    private final SecurityContextRepository securityContextRepository;
    private final CsrfAuthenticationStrategy csrfAuthenticationStrategy;

    public LoginController(LoginService loginService, LoginTokenService tokenService,
                           SecurityContextRepository securityContextRepository,
                           CsrfTokenRepository csrfTokenRepository) {
        this.loginService = loginService;
        this.tokenService = tokenService;
        this.securityContextRepository = securityContextRepository;
        this.csrfAuthenticationStrategy = new CsrfAuthenticationStrategy(csrfTokenRepository);
    }

    @InitBinder("loginForm")
    void initBinder(WebDataBinder binder) {
        binder.setAllowedFields("email", "password");
    }

    @GetMapping("/login")
    public String form(Model model) {
        model.addAttribute("loginForm", new LoginForm());
        return "auth/login";
    }

    @PostMapping("/login")
    public String submit(@Valid @ModelAttribute("loginForm") LoginForm form, BindingResult result) {
        if (result.hasErrors()) {
            return rerender(form);
        }
        try {
            loginService.requestLogin(form.getEmail(), form.getPassword());
            return "redirect:/login/check-email";
        } catch (BadCredentialsException e) {
            result.reject("login.badCredentials", BAD_CREDENTIALS_MESSAGE);
            return rerender(form);
        } catch (ConfirmationEmailException e) {
            result.reject("login.sendFailed", SEND_FAILED_MESSAGE);
            return rerender(form);
        }
    }

    @GetMapping("/login/check-email")
    public String checkEmail() {
        return "auth/check-email";
    }

    /** Only shows the button. The token is not used up, so email link scanners cannot burn it. */
    @GetMapping("/login/confirm")
    public String confirmPage(@RequestParam(name = "token", required = false) String token, Model model,
                              HttpServletResponse response) {
        if (!tokenService.validate(token)) {
            return linkInvalid(response);
        }
        model.addAttribute("token", token);
        return "auth/confirm";
    }

    /** Step two of the login: uses up the token and authenticates the session. */
    @PostMapping("/login/confirm")
    public String confirm(@RequestParam(name = "token", required = false) String token, HttpServletRequest request,
                          HttpServletResponse response, RedirectAttributes redirectAttributes) {
        Optional<AppUser> user = tokenService.consume(token);
        if (user.isEmpty()) {
            return linkInvalid(response);
        }
        logIn(user.get(), request, response);
        redirectAttributes.addFlashAttribute("success", "Login confirmed.");
        return "redirect:/account";
    }

    private void logIn(AppUser user, HttpServletRequest request, HttpServletResponse response) {
        // A new id against session fixation. The attributes, such as the cart, are kept.
        request.getSession();
        request.changeSessionId();

        AuthenticatedUser principal = new AuthenticatedUser(user.getId(), user.getEmail(), user.getDisplayName());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);
        // A CSRF token from before the login must not work in the logged-in session.
        csrfAuthenticationStrategy.onAuthentication(authentication, request, response);
    }

    private String rerender(LoginForm form) {
        form.setPassword(null);
        return "auth/login";
    }

    private String linkInvalid(HttpServletResponse response) {
        response.setStatus(HttpStatus.BAD_REQUEST.value());
        return "auth/link-invalid";
    }
}
