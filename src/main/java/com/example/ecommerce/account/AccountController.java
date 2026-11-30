package com.example.ecommerce.account;

import jakarta.validation.Valid;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class AccountController {

    static final String SIGNUP_FAILED_MESSAGE = "Could not create an account with these details.";
    static final String SIGNUP_SUCCESS_MESSAGE = "Your account has been created.";

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    /** Allow-list: extra parameters such as {@code passwordHash} or {@code id} are never bound. */
    @InitBinder("signUpForm")
    void initBinder(WebDataBinder binder) {
        binder.setAllowedFields("email", "password");
    }

    @GetMapping("/signup")
    public String signUpForm(Model model) {
        model.addAttribute("signUpForm", new SignUpForm());
        return "account/signup";
    }

    @PostMapping("/signup")
    public String signUp(@Valid @ModelAttribute("signUpForm") SignUpForm form, BindingResult result,
                         RedirectAttributes redirectAttributes) {
        if (!result.hasFieldErrors("password") && UserAccount.passwordTooLong(form.getPassword())) {
            result.rejectValue("password", "password.tooLong", "Password is too long");
        }
        if (result.hasErrors()) {
            form.setPassword(null);
            return "account/signup";
        }
        try {
            accountService.register(form.getEmail(), form.getPassword());
        } catch (AccountService.DuplicateEmailException e) {
            // Global error with generic wording: never reveal that the email exists.
            result.reject("signup.failed", SIGNUP_FAILED_MESSAGE);
            form.setPassword(null);
            return "account/signup";
        }
        redirectAttributes.addFlashAttribute("success", SIGNUP_SUCCESS_MESSAGE);
        return "redirect:/products";
    }
}
