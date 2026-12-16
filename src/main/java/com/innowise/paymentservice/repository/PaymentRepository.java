package com.innowise.paymentservice.repository;

import com.innowise.paymentservice.entity.Payment;
import com.innowise.paymentservice.entity.Status;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Collection;
import java.util.List;

public interface PaymentRepository extends MongoRepository<Payment, String>, PaymentRepositoryCustom {
    List<Payment> findByEventPublishedFalse();

    boolean existsByOrderIdAndStatusIn(Long orderId, Collection<Status> statuses);
}
