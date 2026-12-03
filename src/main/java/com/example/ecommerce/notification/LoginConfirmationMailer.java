package com.example.ecommerce.notification;

import com.example.ecommerce.auth.LoginConfirmationRequested;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/**
 * Sends the plain-text email with the login confirmation link. The content is never logged.
 */
@Component
public class LoginConfirmationMailer {

    private final JavaMailSender mailSender;
    private final String from;

    public LoginConfirmationMailer(JavaMailSender mailSender, @Value("${app.auth.mail-from}") String from) {
        this.mailSender = mailSender;
        this.from = from;
    }

    public void send(LoginConfirmationRequested event) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(event.email());
        message.setSubject("Confirm your login");
        message.setText("""
                Hello %s,

                Open this link to confirm your login:

                %s

                This link expires in 15 minutes. If you did not try to log in, ignore this email.
                """.formatted(event.displayName(), event.confirmationUrl()));
        mailSender.send(message);
    }
}
