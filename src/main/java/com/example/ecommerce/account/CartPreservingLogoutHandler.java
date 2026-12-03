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
