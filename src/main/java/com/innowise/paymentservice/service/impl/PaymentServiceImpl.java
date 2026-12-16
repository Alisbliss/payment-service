package com.innowise.paymentservice.service.impl;

import com.innowise.paymentservice.client.OrderServiceClient;
import com.innowise.paymentservice.client.RandomNumberService;
import com.innowise.paymentservice.dto.OrderInfoResponse;
import com.innowise.paymentservice.dto.PaymentCreateRequest;
import com.innowise.paymentservice.dto.PaymentResponse;
import com.innowise.paymentservice.entity.Payment;
import com.innowise.paymentservice.entity.Status;
import com.innowise.paymentservice.event.PaymentCompletedEvent;
import com.innowise.paymentservice.event.PaymentEventProducer;
import com.innowise.paymentservice.exception.PaymentAlreadyExistsException;
import com.innowise.paymentservice.exception.PaymentNotFoundException;
import com.innowise.paymentservice.mapper.PaymentMapper;
import com.innowise.paymentservice.repository.PaymentRepository;
import com.innowise.paymentservice.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service("paymentService")
@RequiredArgsConstructor
public class PaymentServiceImpl implements PaymentService {

    private static final List<Status> ACTIVE_PAYMENT_STATUSES = List.of(Status.PENDING, Status.SUCCESS);

    private final PaymentRepository paymentRepository;
    private final PaymentMapper paymentMapper;
    private final OrderServiceClient orderServiceClient;
    private final RandomNumberService randomNumberService;
    private final PaymentEventProducer paymentEventProducer;

    @Override
    public PaymentResponse create(PaymentCreateRequest request) {
        if (paymentRepository.existsByOrderIdAndStatusIn(request.getOrderId(), ACTIVE_PAYMENT_STATUSES)) {
            throw new PaymentAlreadyExistsException(
                    "Payment for order " + request.getOrderId() + " already exists");
        }

        OrderInfoResponse order = orderServiceClient.getByOrderId(request.getOrderId());

        Payment payment = paymentMapper.toEntity(request);
        payment.setOrderId(order.getId());
        payment.setUserId(order.getUserId());
        payment.setStatus(Status.PENDING);
        payment.setPaymentAmount(order.getTotalPrice());
        payment.setTimestamp(LocalDateTime.now());

        Payment saved = paymentRepository.save(payment);
        PaymentResponse response = toResponse(saved, order);

        resolveStatus(saved);
        return response;
    }

    private void resolveStatus(Payment payment) {
        try {
            int random = randomNumberService.getNumber();
            payment.setStatus((random % 2 == 0) ? Status.SUCCESS : Status.FAILED);
            publishEvent(payment);
            paymentRepository.save(payment);
        } catch (Exception e) {
            log.error("Failed to resolve status for payment {}", payment.getId(), e);
        }
    }

    private void publishEvent(Payment payment) {
        boolean published = paymentEventProducer.send(PaymentCompletedEvent.of(payment));
        payment.setEventPublished(published);
        if (!published) {
            log.error("PAYMENT_COMPLETED event was NOT published for order {} (payment {}); "
                    + "it will be re-published", payment.getOrderId(), payment.getId());
        }
    }

    @Override
    public PaymentResponse getById(String id) {
        Payment payment = paymentRepository.findById(id)
                .orElseThrow(() -> new PaymentNotFoundException("Payment not found: " + id));
        OrderInfoResponse order = orderServiceClient.getByOrderId(payment.getOrderId());
        return toResponse(payment, order);
    }

    @Override
    public Page<PaymentResponse> getAll(Long userId, Long orderId, Status status, Pageable pageable) {
        return paymentRepository.findPayments(userId, orderId, status, pageable)
                .map(payment -> toResponse(payment, orderServiceClient.getByOrderId(payment.getOrderId())));
    }

    @Override
    public BigDecimal getTotalForCurrentUser(Long userId, LocalDateTime from, LocalDateTime to) {
        return paymentRepository.sumForUser(userId, from, to);
    }

    @Override
    public BigDecimal getTotalForAllUsers(LocalDateTime from, LocalDateTime to) {
        return paymentRepository.sumAll(from, to);
    }

    @Override
    public boolean isOrderOwner(Long orderId, Long currentUserId) {
        if (orderId == null || currentUserId == null) {
            return false;
        }
        OrderInfoResponse order = orderServiceClient.getByOrderId(orderId);
        return currentUserId.equals(order.getUserId());
    }

    @Override
    public boolean isPaymentOwner(String paymentId, Long currentUserId) {
        if (paymentId == null || currentUserId == null) {
            return false;
        }
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new PaymentNotFoundException("Payment not found: " + paymentId));
        return currentUserId.equals(payment.getUserId());
    }

    private PaymentResponse toResponse(Payment payment, OrderInfoResponse order) {
        PaymentResponse response = paymentMapper.toResponse(payment);
        response.setOrder(order);
        return response;
    }
}
