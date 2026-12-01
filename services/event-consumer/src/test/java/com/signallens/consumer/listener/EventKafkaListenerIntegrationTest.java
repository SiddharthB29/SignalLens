package com.signallens.consumer.listener;

import com.signallens.consumer.model.IngestedEvent;
import com.signallens.consumer.service.EventProcessingService;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Duration;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

@SpringBootTest(properties = {
        "signallens.kafka.topic=signallens.kafka.failure.test",
        "spring.kafka.consumer.group-id=signallens-kafka-failure-test",
        "spring.kafka.consumer.auto-offset-reset=earliest"
})
@EmbeddedKafka(
        partitions = 1,
        topics = {
                EventKafkaListenerIntegrationTest.TOPIC,
                EventKafkaListenerIntegrationTest.DLT_TOPIC
        },
        bootstrapServersProperty = "spring.kafka.bootstrap-servers"
)
class EventKafkaListenerIntegrationTest {

    static final String TOPIC = "signallens.kafka.failure.test";
    static final String DLT_TOPIC = "signallens.events.DLT";
    static final String GROUP_ID = "signallens-kafka-failure-test";

    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrapServers;

    @MockitoSpyBean
    private EventProcessingService eventProcessingService;

    @Test
    void shouldRetryFailedEventPublishToDltAndContinueProcessing()
            throws Exception {

        AtomicInteger failedEventAttempts = new AtomicInteger();

        CountDownLatch failedEventLatch = new CountDownLatch(4);
        CountDownLatch subsequentEventLatch = new CountDownLatch(1);

        doAnswer(invocation -> {
            IngestedEvent event = invocation.getArgument(0);

            if ("kafka-retry-failure-test".equals(event.eventId())) {
                failedEventAttempts.incrementAndGet();
                failedEventLatch.countDown();

                throw new IllegalStateException(
                        "Simulated event processing failure"
                );
            }

            if ("kafka-after-failure-test".equals(event.eventId())) {
                subsequentEventLatch.countDown();
            }

            return null;
        }).when(eventProcessingService).process(any(IngestedEvent.class));

        Properties producerProperties = new Properties();

        producerProperties.put(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG,
                bootstrapServers
        );

        producerProperties.put(
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG,
                StringSerializer.class
        );

        producerProperties.put(
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG,
                StringSerializer.class
        );

        Properties dltConsumerProperties = new Properties();

        dltConsumerProperties.put(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,
                bootstrapServers
        );

        dltConsumerProperties.put(
                ConsumerConfig.GROUP_ID_CONFIG,
                "signallens-dlt-test-" + UUID.randomUUID()
        );

        dltConsumerProperties.put(
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG,
                StringDeserializer.class
        );

        dltConsumerProperties.put(
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG,
                StringDeserializer.class
        );

        dltConsumerProperties.put(
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG,
                "earliest"
        );

        dltConsumerProperties.put(
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG,
                false
        );

        try (
                KafkaProducer<String, String> producer =
                        new KafkaProducer<>(producerProperties);

                KafkaConsumer<String, String> dltConsumer =
                        new KafkaConsumer<>(dltConsumerProperties)
        ) {

            dltConsumer.subscribe(java.util.List.of(DLT_TOPIC));

            producer.send(new ProducerRecord<>(
                    TOPIC,
                    "failed-event",
                    """
                    {
                      "eventId": "kafka-retry-failure-test",
                      "serviceName": "retry-test-service",
                      "environment": "PRODUCTION",
                      "occurredAt": "2026-11-21T10:00:00Z",
                      "severity": "ERROR",
                      "message": "Simulated processing failure",
                      "exceptionType": "java.lang.IllegalStateException",
                      "stackTrace": "Test stack trace",
                      "traceId": "retry-test-trace",
                      "metadata": {}
                    }
                    """
            )).get(10, TimeUnit.SECONDS);

            producer.send(new ProducerRecord<>(
                    TOPIC,
                    "subsequent-event",
                    """
                    {
                      "eventId": "kafka-after-failure-test",
                      "serviceName": "retry-test-service",
                      "environment": "PRODUCTION",
                      "occurredAt": "2026-11-21T10:01:00Z",
                      "severity": "WARN",
                      "message": "Subsequent event",
                      "exceptionType": "java.lang.RuntimeException",
                      "stackTrace": "Test stack trace",
                      "traceId": "subsequent-test-trace",
                      "metadata": {}
                    }
                    """
            )).get(10, TimeUnit.SECONDS);

            assertTrue(
                    failedEventLatch.await(30, TimeUnit.SECONDS),
                    "The failed event did not receive all four attempts"
            );

            assertTrue(
                    subsequentEventLatch.await(30, TimeUnit.SECONDS),
                    "The consumer did not process the subsequent event"
            );

            assertEquals(
                    4,
                    failedEventAttempts.get(),
                    "Expected one initial attempt and three retries"
            );

            String dltPayload = null;

            long dltDeadline = System.nanoTime()
                    + TimeUnit.SECONDS.toNanos(20);

            while (System.nanoTime() < dltDeadline && dltPayload == null) {

                for (ConsumerRecord<String, String> record :
                        dltConsumer.poll(Duration.ofMillis(500))) {

                    if (record.value() != null) {
                        dltPayload = record.value();
                        break;
                    }
                }
            }

            assertNotNull(
                    dltPayload,
                    "The failed event was not published to the DLT"
            );

            assertTrue(
                    dltPayload.contains("kafka-retry-failure-test"),
                    "The DLT message does not contain the original event ID"
            );

            assertTrue(
                    dltPayload.contains("Simulated processing failure"),
                    "The DLT message does not contain the original event payload"
            );
        }

        long committedOffset = awaitCommittedOffset();

        assertEquals(
                2L,
                committedOffset,
                "Expected the consumer group to commit offset 2 after recovery"
        );
    }

    private long awaitCommittedOffset() throws Exception {

        Properties adminProperties = new Properties();

        adminProperties.put(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG,
                bootstrapServers
        );

        TopicPartition partition = new TopicPartition(TOPIC, 0);

        long deadline = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(20);

        try (AdminClient adminClient =
                     AdminClient.create(adminProperties)) {

            while (System.nanoTime() < deadline) {

                Map<TopicPartition, OffsetAndMetadata> committedOffsets =
                        adminClient.listConsumerGroupOffsets(GROUP_ID)
                                .partitionsToOffsetAndMetadata()
                                .get(5, TimeUnit.SECONDS);

                OffsetAndMetadata offset = committedOffsets.get(partition);

                if (offset != null && offset.offset() >= 2L) {
                    return offset.offset();
                }

                Thread.sleep(200);
            }
        }

        return -1L;
    }
}