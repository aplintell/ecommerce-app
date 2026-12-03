package com.example.ecommerce.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import com.example.ecommerce.auth.AppUser;
import com.example.ecommerce.auth.AppUserRepository;
import com.example.ecommerce.auth.LoginConfirmationPublisher;
import com.example.ecommerce.auth.LoginConfirmationRequested;
import com.example.ecommerce.auth.LoginTokenService;
import com.example.ecommerce.support.AuthContainers;
import com.example.ecommerce.support.AuthIntegrationTest;
import com.example.ecommerce.support.KafkaRecords;
import com.example.ecommerce.support.Mailpit;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@AuthIntegrationTest
class LoginConfirmationMailIT {

    @Autowired
    private LoginConfirmationPublisher publisher;

    @Autowired
    private LoginTokenService tokens;

    @Autowired
    private AppUserRepository users;

    @Value("${app.kafka.topics.login-confirmation}")
    private String topic;

    private Mailpit mailpit;

    @BeforeEach
    void setUp() {
        mailpit = new Mailpit(AuthContainers.mailpitUrl());
        mailpit.deleteAll();
    }

    @Test
    void publishedEventIsDeliveredAsEmail() {
        AppUser demo = users.findByEmail("demo@example.com").orElseThrow();
        LoginTokenService.IssuedToken token = tokens.issue(demo);

        publisher.publish(publisher.eventFor(demo, token));

        assertThat(mailpit.awaitMessagesTo("demo@example.com", 1)).singleElement().satisfies(mail -> {
            assertThat(mail.to()).containsExactly("demo@example.com");
            assertThat(mail.from()).isEqualTo("no-reply@shop.example");
            assertThat(mail.subject()).isEqualTo("Confirm your login");
            assertThat(mail.text()).contains("Demo Shopper");
            assertThat(mail.text().lines())
                    .contains("http://localhost:8080/login/confirm?token=" + token.raw());
        });
    }

    @Test
    void eventIsPublishedAsJsonKeyedByUserId() {
        AppUser demo = users.findByEmail("demo@example.com").orElseThrow();
        LoginTokenService.IssuedToken token = tokens.issue(demo);
        try (KafkaRecords records = new KafkaRecords(AuthContainers.KAFKA.getBootstrapServers(), topic)) {

            publisher.publish(publisher.eventFor(demo, token));

            assertThat(records.drain()).singleElement().satisfies(record -> {
                assertThat(record.key()).isEqualTo(String.valueOf(demo.getId()));
                assertThat(record.headers()).isEmpty();
                assertJson(record, demo, token);
            });
        }
        // Let the app's consumer finish, so this email does not show up in the next test.
        mailpit.awaitMessagesTo("demo@example.com", 1);
    }

    @Test
    void eventToStringHidesUrlAndEmail() {
        LoginConfirmationRequested event = new LoginConfirmationRequested(7L, "someone@example.com", "Some One",
                "http://localhost:8080/login/confirm?token=SECRET-TOKEN", Instant.parse("2026-01-01T00:15:00Z"));

        assertThat(event.toString())
                .contains("userId=7")
                .doesNotContain("someone@example.com", "Some One", "SECRET-TOKEN", "/login/confirm", "http");
    }

    private static void assertJson(ConsumerRecord<String, String> record, AppUser demo,
                                   LoginTokenService.IssuedToken token) {
        JsonNode value = JsonMapper.builder().build().readTree(record.value());
        assertThat(value.propertyNames())
                .containsExactlyInAnyOrder("userId", "email", "displayName", "confirmationUrl", "expiresAt");
        assertThat(value.path("userId").asLong()).isEqualTo(demo.getId());
        assertThat(value.path("email").asString()).isEqualTo("demo@example.com");
        assertThat(value.path("displayName").asString()).isEqualTo("Demo Shopper");
        assertThat(value.path("confirmationUrl").asString())
                .isEqualTo("http://localhost:8080/login/confirm?token=" + token.raw());
        assertThat(Instant.parse(value.path("expiresAt").asString())).isEqualTo(token.expiresAt());
    }
}
