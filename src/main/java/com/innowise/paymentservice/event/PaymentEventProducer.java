package com.innowise.paymentservice.event;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentEventProducer {

    private final KafkaTemplate<Object, Object> kafkaTemplate;

    @Value("${spring.kafka.topic.payment-events}")
    private String paymentEventsTopic;

    public boolean send(PaymentCompletedEvent event) {
        try {
            kafkaTemplate.send(paymentEventsTopic, String.valueOf(event.getOrderId()), event)
                    .get(5, TimeUnit.SECONDS);
            log.info("Published PAYMENT_COMPLETED event for order {} with status {}",
                    event.getOrderId(), event.getStatus());
            return true;
        } catch (Exception e) {
            log.error("Failed to publish PAYMENT_COMPLETED event for order {}", event.getOrderId(), e);
            return false;
        }
    }
}