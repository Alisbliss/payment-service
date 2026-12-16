package com.innowise.paymentservice.event;

import com.innowise.paymentservice.entity.Payment;
import com.innowise.paymentservice.entity.Status;
import com.innowise.paymentservice.repository.PaymentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentEventRepublisherTest {

    @Mock private PaymentRepository paymentRepository;
    @Mock private PaymentEventProducer paymentEventProducer;

    @InjectMocks
    private PaymentEventRepublisher republisher;

    private Payment unpublishedPayment() {
        return Payment.builder()
                .id("1").orderId(1L).userId(5L).status(Status.SUCCESS)
                .paymentAmount(new BigDecimal("100.00")).timestamp(LocalDateTime.now())
                .eventPublished(false)
                .build();
    }

    @Test
    void shouldRepublishAndMarkPublished() {
        Payment payment = unpublishedPayment();
        when(paymentRepository.findByEventPublishedFalse()).thenReturn(List.of(payment));
        when(paymentEventProducer.send(any())).thenReturn(true);
        republisher.republishUnpublished();

        assertThat(payment.isEventPublished()).isTrue();
        verify(paymentRepository).save(payment);
    }

    @Test
    void shouldKeepUnpublishedWhenSendFails() {
        Payment payment = unpublishedPayment();
        when(paymentRepository.findByEventPublishedFalse()).thenReturn(List.of(payment));
        when(paymentEventProducer.send(any())).thenReturn(false);
        republisher.republishUnpublished();

        assertThat(payment.isEventPublished()).isFalse();
        verify(paymentRepository, never()).save(any());
    }

    @Test
    void shouldDoNothingWhenNothingToRepublish() {
        when(paymentRepository.findByEventPublishedFalse()).thenReturn(List.of());
        republisher.republishUnpublished();

        verifyNoInteractions(paymentEventProducer);
    }
}
