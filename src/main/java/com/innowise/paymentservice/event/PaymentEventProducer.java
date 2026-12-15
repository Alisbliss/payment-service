package com.innowise.paymentservice.event;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentEventProducer {

    private final KafkaTemplate<Object, Object> kafkaTemplate;

    @Value("${spring.kafka.topic.payment-events}")
    private String paymentEventsTopic;

    public void send(PaymentCompletedEvent event) {
        kafkaTemplate.send(paymentEventsTopic, String.valueOf(event.getOrderId()), event)
                .whenComplete((result, ex) -> {
                    if (ex != null) {
                        log.error("Failed to publish PAYMENT_COMPLETED event for order {}",
                                event.getOrderId(), ex);
                    } else {
                        log.info("Published PAYMENT_COMPLETED event for order {} with status {}",
                                event.getOrderId(), event.getStatus());
                    }
                });
    }
}