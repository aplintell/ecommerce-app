package com.example.ecommerce.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;

/**
 * Step one of the login: checks the password and sends the confirmation link. Nobody is logged in here.
 */
@Service
public class LoginService {

    private static final Logger log = LoggerFactory.getLogger(LoginService.class);

    private final AuthenticationManager authenticationManager;
    private final AppUserRepository userRepository;
    private final LoginTokenService tokenService;
    private final LoginConfirmationPublisher publisher;

    public LoginService(AuthenticationManager authenticationManager, AppUserRepository userRepository,
                        LoginTokenService tokenService, LoginConfirmationPublisher publisher) {
        this.authenticationManager = authenticationManager;
        this.userRepository = userRepository;
        this.tokenService = tokenService;
        this.publisher = publisher;
    }

    /**
     * Not transactional on purpose: the token must be committed before the event is published.
     *
     * @throws BadCredentialsException    for an unknown email, a wrong password or a disabled user alike
     * @throws ConfirmationEmailException if the event could not be published
     */
    public void requestLogin(String email, String password) {
        AppUser user = authenticate(email, password);
        LoginTokenService.IssuedToken token = tokenService.issue(user);
        try {
            publisher.publish(publisher.eventFor(user, token));
        } catch (ConfirmationEmailException e) {
            log.warn("Could not publish the login confirmation for user {}", user.getId());
            throw e;
        }
    }

    private AppUser authenticate(String email, String password) {
        try {
            Authentication authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(email, password));
            return userRepository.findByEmail(authentication.getName()).orElseThrow();
        } catch (AuthenticationException e) {
            throw new BadCredentialsException("Bad credentials");
        }
    }
}
