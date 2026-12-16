package com.innowise.paymentservice.security;

import com.innowise.paymentservice.service.PaymentService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentSecurityTest {

    @Mock private PaymentService paymentService;

    @InjectMocks
    private PaymentSecurity paymentSecurity;

    private Authentication authenticationWithUserId(Long userId) {
        Jwt jwt = Jwt.withTokenValue("t")
                .header("alg", "RS256")
                .claim("userId", userId)
                .claim("role", "USER")
                .build();
        return new TestingAuthenticationToken(jwt, null);
    }

    private Authentication authenticationWithoutUserId() {
        Jwt jwt = Jwt.withTokenValue("t")
                .header("alg", "RS256")
                .claim("role", "USER")
                .build();
        return new TestingAuthenticationToken(jwt, null);
    }

    @Test
    void isOrderOwner_shouldDelegateWithUserIdFromToken() {
        when(paymentService.isOrderOwner(1L, 5L)).thenReturn(true);

        assertThat(paymentSecurity.isOrderOwner(authenticationWithUserId(5L), 1L)).isTrue();
    }

    @Test
    void isOrderOwner_shouldReturnFalseWhenTokenHasNoUserId() {
        assertThat(paymentSecurity.isOrderOwner(authenticationWithoutUserId(), 1L)).isFalse();
        verify(paymentService, never()).isOrderOwner(anyLong(), anyLong());
    }

    @Test
    void isPaymentOwner_shouldDelegateWithUserIdFromToken() {
        when(paymentService.isPaymentOwner("p1", 5L)).thenReturn(true);

        assertThat(paymentSecurity.isPaymentOwner(authenticationWithUserId(5L), "p1")).isTrue();
    }

    @Test
    void isUser_shouldCompareUserIdFromToken() {
        assertThat(paymentSecurity.isUser(authenticationWithUserId(5L), 5L)).isTrue();
        assertThat(paymentSecurity.isUser(authenticationWithUserId(5L), 9L)).isFalse();
    }
}
