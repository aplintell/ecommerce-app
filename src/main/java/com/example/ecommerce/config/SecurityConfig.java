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
