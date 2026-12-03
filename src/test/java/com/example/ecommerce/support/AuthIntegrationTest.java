package com.example.ecommerce.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;

/**
 * Full application with MockMvc, real Kafka and real Mailpit, with the Kafka listener switched on.
 * Classes using this annotation unchanged share one application context, so there is one consumer.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=true",
        "spring.kafka.admin.auto-create=true"
})
@AutoConfigureMockMvc
@ImportTestcontainers(AuthContainers.class)
public @interface AuthIntegrationTest {
}
