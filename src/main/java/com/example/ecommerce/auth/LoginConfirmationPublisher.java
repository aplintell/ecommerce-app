package com.example.ecommerce.auth;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Builds and publishes {@link LoginConfirmationRequested} events.
 */
@Component
public class LoginConfirmationPublisher {

    private static final long SEND_TIMEOUT_SECONDS = 5;

    private final KafkaTemplate<Object, Object> kafkaTemplate;
    private final String topic;
    private final String baseUrl;

    public LoginConfirmationPublisher(KafkaTemplate<Object, Object> kafkaTemplate,
                                      @Value("${app.kafka.topics.login-confirmation}") String topic,
                                      @Value("${app.auth.base-url}") String baseUrl) {
        this.kafkaTemplate = kafkaTemplate;
        this.topic = topic;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    /**
     * Creates the event for a freshly issued token. The link is built from the configured base URL,
     * never from the request.
     */
    public LoginConfirmationRequested eventFor(AppUser user, LoginTokenService.IssuedToken token) {
        // The token is URL-safe base64, so it needs no encoding.
        String confirmationUrl = baseUrl + "/login/confirm?token=" + token.raw();
        return new LoginConfirmationRequested(user.getId(), user.getEmail(), user.getDisplayName(),
                confirmationUrl, token.expiresAt());
    }

    /**
     * Sends the event, keyed by user id, and waits until the broker has acknowledged it.
     *
     * @throws ConfirmationEmailException if the send fails, times out or is interrupted
     */
    public void publish(LoginConfirmationRequested event) {
        try {
            kafkaTemplate.send(topic, String.valueOf(event.userId()), event)
                    .get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ConfirmationEmailException(e);
        } catch (ExecutionException | TimeoutException | RuntimeException e) {
            // send() itself throws if, for example, the event cannot be serialized.
            throw new ConfirmationEmailException(e);
        }
    }
}
