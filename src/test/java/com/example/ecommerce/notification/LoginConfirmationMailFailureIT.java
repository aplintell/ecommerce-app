package com.example.ecommerce.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import com.example.ecommerce.auth.LoginConfirmationPublisher;
import com.example.ecommerce.auth.LoginConfirmationRequested;
import com.example.ecommerce.support.AuthContainers;

import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Real Kafka, but the mail server cannot be reached. Uses its own topic and consumer group, so it
 * never competes with the consumer of the other auth tests.
 */
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=true",
        "spring.kafka.admin.auto-create=true",
        "spring.kafka.consumer.group-id=mail-failure-test",
        "app.kafka.topics.login-confirmation=auth.login-confirmation.mail-failure",
        "spring.mail.host=localhost",
        // Nothing listens on port 1.
        "spring.mail.port=1"
})
@ExtendWith(OutputCaptureExtension.class)
class LoginConfirmationMailFailureIT {

    private static final String TOPIC = "auth.login-confirmation.mail-failure";
    private static final String GIVING_UP = "Giving up on record: topic=" + TOPIC;

    @DynamicPropertySource
    static void kafka(DynamicPropertyRegistry registry) {
        AuthContainers.KAFKA.start();
        registry.add("spring.kafka.bootstrap-servers", AuthContainers.KAFKA::getBootstrapServers);
    }

    @Autowired
    private LoginConfirmationPublisher publisher;

    @Test
    void failedEmailIsLoggedWithoutRecordContents(CapturedOutput output) {
        publisher.publish(event("unreachable-recipient@example.com", "TOKEN-UNREACHABLE"));

        awaitGivingUp(output, 1);
        assertThat(output.getAll())
                .doesNotContain("unreachable-recipient", "TOKEN-UNREACHABLE", "/login/confirm", "Secret Name");
    }

    @Test
    void invalidRecipientAddressIsNotQuotedInLogs(CapturedOutput output) {
        // The mail library quotes a malformed address in its exception message.
        publisher.publish(event("broken recipient@@example", "TOKEN-BADADDRESS"));

        awaitGivingUp(output, 1);
        assertThat(output.getAll())
                .doesNotContain("broken recipient", "TOKEN-BADADDRESS", "/login/confirm", "Secret Name");
    }

    @Test
    void unreadableRecordIsLoggedWithoutItsValue(CapturedOutput output) throws Exception {
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(
                Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, AuthContainers.KAFKA.getBootstrapServers()),
                new StringSerializer(), new StringSerializer())) {
            producer.send(new ProducerRecord<>(TOPIC, "1",
                    "{\"email\":\"garbled-recipient@example.com\", TOKEN-GARBLED")).get();
        }

        awaitGivingUp(output, 1);
        assertThat(output.getAll()).doesNotContain("garbled-recipient", "TOKEN-GARBLED");
    }

    private static LoginConfirmationRequested event(String email, String token) {
        return new LoginConfirmationRequested(1L, email, "Secret Name",
                "http://localhost:8080/login/confirm?token=" + token, Instant.now().plusSeconds(900));
    }

    private static void awaitGivingUp(CapturedOutput output, int times) {
        Awaitility.await().atMost(Duration.ofSeconds(30))
                .untilAsserted(() -> assertThat(output.getAll().split(GIVING_UP, -1).length - 1).isEqualTo(times));
    }
}
