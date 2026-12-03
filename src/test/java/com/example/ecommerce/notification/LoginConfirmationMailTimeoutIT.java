package com.example.ecommerce.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.time.Instant;

import com.example.ecommerce.auth.LoginConfirmationPublisher;
import com.example.ecommerce.auth.LoginConfirmationRequested;
import com.example.ecommerce.support.AuthContainers;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Real Kafka and a mail server that accepts connections but never answers. The consumer must give up
 * thanks to the SMTP timeouts of the application configuration; this test does not override them.
 */
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=true",
        "spring.kafka.admin.auto-create=true",
        "spring.kafka.consumer.group-id=mail-timeout-test",
        "app.kafka.topics.login-confirmation=auth.login-confirmation.mail-timeout"
})
@ExtendWith(OutputCaptureExtension.class)
class LoginConfirmationMailTimeoutIT {

    private static final String GIVING_UP = "Giving up on record: topic=auth.login-confirmation.mail-timeout";

    /** Never accepts: the operating system completes the TCP handshake, then nothing is ever sent. */
    private static final ServerSocket SILENT_SERVER = openSilentServer();

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        AuthContainers.KAFKA.start();
        registry.add("spring.kafka.bootstrap-servers", AuthContainers.KAFKA::getBootstrapServers);
        registry.add("spring.mail.host", () -> SILENT_SERVER.getInetAddress().getHostAddress());
        registry.add("spring.mail.port", SILENT_SERVER::getLocalPort);
    }

    @AfterAll
    static void closeServer() throws IOException {
        SILENT_SERVER.close();
    }

    @Autowired
    private LoginConfirmationPublisher publisher;

    @Test
    void silentMailServerDoesNotBlockTheConsumer(CapturedOutput output) {
        publisher.publish(new LoginConfirmationRequested(1L, "silent-recipient@example.com", "Secret Name",
                "http://localhost:8080/login/confirm?token=TOKEN-SILENT", Instant.now().plusSeconds(900)));

        // Three attempts of about 5 seconds each, plus two backoffs of 1 second.
        Awaitility.await().atMost(Duration.ofSeconds(40))
                .untilAsserted(() -> assertThat(output.getAll()).contains(GIVING_UP));
        assertThat(output.getAll())
                .doesNotContain("silent-recipient", "TOKEN-SILENT", "/login/confirm", "Secret Name");
    }

    private static ServerSocket openSilentServer() {
        try {
            return new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
