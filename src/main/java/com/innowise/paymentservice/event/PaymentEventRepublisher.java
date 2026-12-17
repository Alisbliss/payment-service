package com.innowise.paymentservice.event;

import com.innowise.paymentservice.entity.Payment;
import com.innowise.paymentservice.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentEventRepublisher {

    private final PaymentRepository paymentRepository;
    private final PaymentEventProducer paymentEventProducer;

    @Scheduled(fixedDelayString = "${payment.event.republish-delay-ms:60000}")
    public void republishUnpublished() {
        List<Payment> unpublished = paymentRepository.findByEventPublishedFalse();
        if (unpublished.isEmpty()) {
            return;
        }
        log.warn("Re-publishing {} PAYMENT_COMPLETED event(s) that were not delivered", unpublished.size());
        for (Payment payment : unpublished) {
            if (paymentEventProducer.send(PaymentCompletedEvent.of(payment))) {
                payment.setEventPublished(true);
                paymentRepository.save(payment);
            }
        }
    }
}
