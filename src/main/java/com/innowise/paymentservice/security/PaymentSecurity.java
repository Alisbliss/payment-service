package com.innowise.paymentservice.security;

import com.innowise.paymentservice.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

@Component("paymentSecurity")
@RequiredArgsConstructor
public class PaymentSecurity {

    private final PaymentService paymentService;

    public boolean isOrderOwner(Authentication authentication, Long orderId) {
        Long userId = currentUserId(authentication);
        return userId != null && paymentService.isOrderOwner(orderId, userId);
    }

    public boolean isPaymentOwner(Authentication authentication, String paymentId) {
        Long userId = currentUserId(authentication);
        return userId != null && paymentService.isPaymentOwner(paymentId, userId);
    }

    public boolean isUser(Authentication authentication, Long userId) {
        Long currentUserId = currentUserId(authentication);
        return userId != null && userId.equals(currentUserId);
    }

    private Long currentUserId(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            return null;
        }
        String claim = jwt.getClaimAsString("userId");
        if (claim == null || claim.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(claim);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
