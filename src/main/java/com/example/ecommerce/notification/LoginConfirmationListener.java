package com.example.ecommerce.notification;

import com.example.ecommerce.auth.LoginConfirmationRequested;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class LoginConfirmationListener {

    private static final Logger log = LoggerFactory.getLogger(LoginConfirmationListener.class);

    private final LoginConfirmationMailer mailer;

    public LoginConfirmationListener(LoginConfirmationMailer mailer) {
        this.mailer = mailer;
    }

    @KafkaListener(topics = "${app.kafka.topics.login-confirmation}")
    public void onLoginConfirmationRequested(LoginConfirmationRequested event) {
        log.info("Sending login confirmation email for user {}", event.userId());
        mailer.send(event);
    }
}
