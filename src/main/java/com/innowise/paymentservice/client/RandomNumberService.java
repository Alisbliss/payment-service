package com.innowise.paymentservice.client;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

@Service
@RequiredArgsConstructor
public class RandomNumberService {
    private static final Logger log = LoggerFactory.getLogger(RandomNumberService.class);
    private final RandomNumberClient client;

    @CircuitBreaker(name = "randomApi", fallbackMethod = "fallback")
    public int getNumber() {
        List<Integer> numbers = client.getRandomNumber();
        if (numbers == null || numbers.isEmpty()) {
            throw new IllegalStateException("random-api returned an empty list");
        }
        return numbers.get(0);
    }

    private int fallback(Throwable t) {
        log.warn("random-api unavailable: {}", t.getMessage());
        return ThreadLocalRandom.current().nextInt(100);
    }
}
