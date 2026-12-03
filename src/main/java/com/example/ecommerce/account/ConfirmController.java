package com.example.ecommerce.account;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;

import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

@Controller
public class ConfirmController {

    static final String CONFIRM_VIEW = "account/confirm";
    static final String INVALID_VIEW = "account/confirm-invalid";
    static final String CONFIRMED_VIEW = "account/confirmed";

    private static final Logger log = LoggerFactory.getLogger(ConfirmController.class);
    private static final String REFERRER_POLICY = "Referrer-Policy";
    private static final String NO_REFERRER = "no-referrer";
    private static final DateTimeFormatter REQUESTED_AT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'", Locale.ROOT).withZone(ZoneOffset.UTC);

    private final ConfirmAccountService confirmAccountService;

    public ConfirmController(ConfirmAccountService confirmAccountService) {
        this.confirmAccountService = confirmAccountService;
    }

    /** Shows what would be confirmed; never changes state (a mail scanner may open this link). */
    @GetMapping("/signup/confirm")
    public String confirmPage(@RequestParam(name = "token", required = false) String token, Model model,
            HttpServletResponse response) {
        response.setHeader(REFERRER_POLICY, NO_REFERRER);
        Optional<PendingConfirmation> pending = confirmAccountService.preview(token);
        if (pending.isEmpty()) {
            return INVALID_VIEW;
        }
        model.addAttribute("email", pending.get().email());
        model.addAttribute("requestedAt", REQUESTED_AT.format(pending.get().requestedAt()));
        model.addAttribute("token", token);
        return CONFIRM_VIEW;
    }

    @PostMapping("/signup/confirm")
    public String confirm(@RequestParam(name = "token", required = false) String token, HttpServletResponse response) {
        response.setHeader(REFERRER_POLICY, NO_REFERRER);
        return confirmAccountService.confirm(token) ? "redirect:/signup/confirmed" : "redirect:/signup/confirm/invalid";
    }

    @GetMapping("/signup/confirm/invalid")
    public String invalid() {
        return INVALID_VIEW;
    }

    @GetMapping("/signup/confirmed")
    public String confirmed() {
        return CONFIRMED_VIEW;
    }

    /**
     * A lock failure that survived the one retry (roadmap A6, auth-02 A6). Local to this controller on purpose: a global
     * handler would also catch checkout's PESSIMISTIC_WRITE lock failures. Logs the exception class only, never its
     * message (it may contain SQL).
     */
    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ModelAndView lockFailure(PessimisticLockingFailureException ex, HttpServletResponse response) {
        response.setHeader(REFERRER_POLICY, NO_REFERRER);
        log.warn("Confirmation failed after retry: {}", ex.getClass().getSimpleName());
        ModelAndView mav = new ModelAndView("error/error");
        mav.setStatus(HttpStatus.SERVICE_UNAVAILABLE);
        mav.addObject("status", HttpStatus.SERVICE_UNAVAILABLE.value());
        mav.addObject("currentUserEmail", CurrentUser.email());
        return mav;
    }
}
