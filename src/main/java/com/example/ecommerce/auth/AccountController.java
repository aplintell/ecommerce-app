package com.example.ecommerce.auth;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class AccountController {

    /** Guests never get here (see SecurityConfig). The view reads the {@code currentUser} model attribute. */
    @GetMapping("/account")
    public String view() {
        return "account/view";
    }
}
