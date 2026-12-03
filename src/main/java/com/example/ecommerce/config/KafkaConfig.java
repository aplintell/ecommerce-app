package com.example.ecommerce.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.LoggingProducerListener;
import org.springframework.kafka.support.ProducerListener;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Kafka setup. Records carry login links and email addresses, so nothing here logs a record's key or value.
 */
@Configuration
public class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);

    private static final long RETRY_INTERVAL_MS = 1000;
    private static final long MAX_RETRIES = 2;

    @Bean
    NewTopic loginConfirmationTopic(@Value("${app.kafka.topics.login-confirmation}") String topic) {
        return TopicBuilder.name(topic).partitions(1).replicas(1).build();
    }

    /**
     * Used by Boot's listener container factory. After the retries, only the record's position is logged.
     * The exception is left out on purpose: mail errors can quote the recipient address.
     */
    @Bean
    DefaultErrorHandler kafkaErrorHandler() {
        return new DefaultErrorHandler(
                (record, exception) -> log.error("Giving up on record: topic={}, partition={}, offset={}",
                        record.topic(), record.partition(), record.offset()),
                new FixedBackOff(RETRY_INTERVAL_MS, MAX_RETRIES));
    }

    /** Replaces Boot's producer listener, which logs the key and value of a failed send. */
    @Bean
    ProducerListener<Object, Object> kafkaProducerListener() {
        LoggingProducerListener<Object, Object> listener = new LoggingProducerListener<>();
        listener.setIncludeContents(false);
        return listener;
    }
}
