package com.example.ecommerce.account;

import jakarta.validation.Valid;

import org.springframework.beans.propertyeditors.StringTrimmerEditor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

@Controller
public class AccountController {

    private static final String SIGN_UP_FORM = "signUpForm";
    static final String SIGN_UP_VIEW = "account/signup";
    static final String CHECK_EMAIL_VIEW = "account/check-email";

    private final SignUpService signUpService;

    public AccountController(SignUpService signUpService) {
        this.signUpService = signUpService;
    }

    /** Allow-list; the email is trimmed and a blank email becomes null. The password is never trimmed. */
    @InitBinder("signUpForm")
    void initBinder(WebDataBinder binder) {
        binder.setAllowedFields("email", "password");
        binder.registerCustomEditor(String.class, "email", new StringTrimmerEditor(true));
    }

    @GetMapping("/signup")
    public String signUpForm(Model model) {
        model.addAttribute("signUpForm", new SignUpForm());
        return SIGN_UP_VIEW;
    }

    @PostMapping("/signup")
    public String signUp(@Valid @ModelAttribute("signUpForm") SignUpForm form, BindingResult result, Model model) {
        checkAccountRules(form, result);
        if (result.hasErrors()) {
            form.clearPassword();
            model.addAttribute(BindingResult.MODEL_KEY_PREFIX + SIGN_UP_FORM, withoutRejectedPassword(form, result));
            return SIGN_UP_VIEW;
        }
        // Every valid request gets the same response; nothing about the address is looked up (no enumeration).
        signUpService.signUp(form.getEmail(), form.getPassword());
        return "redirect:/signup/check-email";
    }

    @GetMapping("/signup/check-email")
    public String checkEmail() {
        return CHECK_EMAIL_VIEW;
    }

    /**
     * Copy of the errors in which the password FieldErrors no longer carry the rejected (raw) password. Same codes,
     * arguments and messages, so the page shows the same text.
     */
    private static BindingResult withoutRejectedPassword(SignUpForm form, BindingResult result) {
        BeanPropertyBindingResult copy = new BeanPropertyBindingResult(form, SIGN_UP_FORM);
        for (ObjectError error : result.getAllErrors()) {
            if (error instanceof FieldError fieldError && "password".equals(fieldError.getField())) {
                copy.addError(new FieldError(fieldError.getObjectName(), fieldError.getField(), null,
                        fieldError.isBindingFailure(), fieldError.getCodes(), fieldError.getArguments(),
                        fieldError.getDefaultMessage()));
            } else {
                copy.addError(error);
            }
        }
        return copy;
    }

    /** Rules Bean Validation cannot express: ASCII-only email (roadmap A2) and the 72-byte password limit. */
    private static void checkAccountRules(SignUpForm form, BindingResult result) {
        if (!result.hasFieldErrors("email") && !AccountRules.isAcceptableEmail(form.getEmail())) {
            result.rejectValue("email", "email.notAscii", "Email is invalid");
        }
        if (!result.hasFieldErrors("password") && AccountRules.passwordTooLong(form.getPassword())) {
            result.rejectValue("password", "password.tooLong", "Password is too long");
        }
    }
}
