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
