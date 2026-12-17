package com.innowise.paymentservice;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.innowise.paymentservice.dto.PaymentCreateRequest;
import com.innowise.paymentservice.entity.Payment;
import com.innowise.paymentservice.entity.Status;
import com.innowise.paymentservice.repository.PaymentRepository;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class PaymentFlowIntegrationTest {

    static WireMockServer wireMock;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Container
    static MongoDBContainer mongo = new MongoDBContainer("mongo:7");

    @Container
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:3.7.0");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.mongodb.uri", () -> "mongodb://" + mongo.getHost() + ":"
                + mongo.getMappedPort(27017) + "/paymentdb?directConnection=true");
        registry.add("order-service.url", () -> "http://localhost:" + wireMock.port());
        registry.add("random-api.url", () -> "http://localhost:" + wireMock.port());
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> "http://localhost:" + wireMock.port() + "/.well-known/jwks.json");
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    @BeforeAll
    static void startWireMock() {
        wireMock = new WireMockServer(0);
        wireMock.start();
        WireMock.configureFor("localhost", wireMock.port());
    }

    @AfterAll
    static void stopWireMock() { wireMock.stop(); }

    @AfterEach
    void resetWireMock() { wireMock.resetAll(); }

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private PaymentRepository paymentRepository;

    private String userToken;

    @BeforeEach
    void setUp() {
        paymentRepository.deleteAll();

        when(jwtDecoder.decode(anyString())).thenAnswer(invocation -> {
            String token = invocation.getArgument(0);
            String[] parts = token.split("-");
            if (parts.length < 3) {
                throw new IllegalArgumentException("Invalid test token: " + token);
            }
            Long userId = Long.parseLong(parts[1]);
            String role = parts[2];
            String type = parts.length > 3 ? parts[3] : "access";
            return Jwt.withTokenValue(token)
                    .header("alg", "RS256")
                    .claim("userId", userId)
                    .claim("role", role)
                    .claim("type", type)
                    .build();
        });
        this.userToken = "token-5-USER";

        //Order Service stub-order belongs to user 5
        WireMock.stubFor(WireMock.get(WireMock.urlPathMatching("/api/orders/.*"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                        {"id":1,"userId":5,"totalPrice":100.00}
                        """)));

        //Random API stub-even number-SUCCESS
        WireMock.stubFor(WireMock.get(WireMock.urlPathMatching("/random"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("[42]")));
    }

    private String generateToken(Long userId, String role) {
        return "token-" + userId + "-" + role;
    }

    private PaymentCreateRequest createRequest() {
        return PaymentCreateRequest.builder().orderId(1L).build();
    }

    //CREATE
    @Test
    void create_shouldReturn202WithPendingStatusWhenRandomIsEven() throws Exception {
        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest())))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.orderId").value(1))
                .andExpect(jsonPath("$.userId").value(5))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.paymentAmount").value(100.00))
                .andExpect(jsonPath("$.order.id").value(1));

        assertThat(paymentRepository.findAll()).hasSize(1);
        //the status is resolved after the response is built
        assertThat(paymentRepository.findAll().get(0).getStatus()).isEqualTo(Status.SUCCESS);
    }

    @Test
    void create_shouldReturn202WithPendingStatusWhenRandomIsOdd() throws Exception {
        WireMock.stubFor(WireMock.get(WireMock.urlPathMatching("/random"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("[7]")));

        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest())))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"));

        assertThat(paymentRepository.findAll().get(0).getStatus()).isEqualTo(Status.FAILED);
    }

    @Test
    void create_shouldPublishPaymentCompletedEventToKafka() throws Exception {
        WireMock.stubFor(WireMock.get(WireMock.urlPathMatching("/api/orders/.*"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                        {"id":42,"userId":5,"totalPrice":100.00}
                        """)));

        PaymentCreateRequest request = PaymentCreateRequest.builder().orderId(42L).build();
        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isAccepted());

        Properties consumerProps = new Properties();
        consumerProps.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        consumerProps.put(ConsumerConfig.GROUP_ID_CONFIG, "payment-it-" + UUID.randomUUID());
        consumerProps.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProps.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");

        ConsumerRecord<String, String> event = null;
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(consumerProps)) {
            consumer.subscribe(List.of("payment-events"));
            long deadline = System.currentTimeMillis() + 20_000;
            while (event == null && System.currentTimeMillis() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofSeconds(2))) {
                    if ("42".equals(record.key())) {
                        event = record;
                        break;
                    }
                }
            }
        }

        assertThat(event).as("PAYMENT_COMPLETED event for order 42").isNotNull();
        assertThat(event.key()).isEqualTo("42");
        assertThat(event.value()).contains("\"eventType\":\"PAYMENT_COMPLETED\"");
        assertThat(event.value()).contains("\"order_id\":42");
        assertThat(event.value()).contains("\"status\":\"SUCCESS\"");

        //the payment is flagged as published once the event is delivered
        List<Payment> savedPayments = paymentRepository.findAll();
        assertThat(savedPayments).hasSize(1);
        assertThat(savedPayments.get(0).isEventPublished()).isTrue();
    }

    @Test
    void create_shouldReturn409WhenActivePaymentAlreadyExists() throws Exception {
        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest())))
                .andExpect(status().isAccepted());

        //paying the same order again is rejected
        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest())))
                .andExpect(status().isConflict());

        assertThat(paymentRepository.findAll()).hasSize(1);
    }

    @Test
    void create_shouldReturn401WithoutToken() throws Exception {
        mockMvc.perform(post("/api/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void create_shouldReturn400WhenOrderIdIsNull() throws Exception {
        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":null}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void create_shouldReturn403WhenOrderBelongsToAnotherUser() throws Exception {
        WireMock.stubFor(WireMock.get(WireMock.urlPathMatching("/api/orders/.*"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                        {"id":1,"userId":99,"totalPrice":100.00}
                        """)));

        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest())))
                .andExpect(status().isForbidden());
    }

    @Test
    void create_shouldReturn503WhenOrderServiceUnavailable() throws Exception {
        WireMock.stubFor(WireMock.get(WireMock.urlPathMatching("/api/orders/.*"))
                .willReturn(WireMock.aResponse().withStatus(500)));

        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest())))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void create_shouldReturn404WhenOrderNotFound() throws Exception {
        WireMock.stubFor(WireMock.get(WireMock.urlPathMatching("/api/orders/.*"))
                .willReturn(WireMock.aResponse().withStatus(404)));

        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest())))
                .andExpect(status().isNotFound());
    }

    @Test
    void create_shouldReturn403WhenOrderServiceForbidden() throws Exception {
        WireMock.stubFor(WireMock.get(WireMock.urlPathMatching("/api/orders/.*"))
                .willReturn(WireMock.aResponse().withStatus(403)));

        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest())))
                .andExpect(status().isForbidden());
    }

    //GET by id
    @Test
    void getById_shouldReturn200ForOwner() throws Exception {
        Payment saved = paymentRepository.save(Payment.builder()
                .orderId(1L).userId(5L).status(Status.SUCCESS)
                .paymentAmount(new BigDecimal("100.00"))
                .timestamp(LocalDateTime.now())
                .build());

        mockMvc.perform(get("/api/payments/{id}", saved.getId())
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(saved.getId()))
                .andExpect(jsonPath("$.userId").value(5));
    }

    @Test
    void getById_shouldReturn403ForAnotherUser() throws Exception {
        Payment saved = paymentRepository.save(Payment.builder()
                .orderId(1L).userId(99L).status(Status.SUCCESS)
                .paymentAmount(new BigDecimal("100.00"))
                .timestamp(LocalDateTime.now())
                .build());

        mockMvc.perform(get("/api/payments/{id}", saved.getId())
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void getById_shouldReturn404WhenNotFound() throws Exception {
        mockMvc.perform(get("/api/payments/{id}", 999)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isNotFound());
    }

    //GET /api/payments (USER is forced to the JWT userId)
    @Test
    void getAll_shouldReturnOnlyCurrentUserPaymentsForUser() throws Exception {
        paymentRepository.save(Payment.builder()
                .orderId(1L).userId(5L).status(Status.SUCCESS)
                .paymentAmount(new BigDecimal("100.00")).timestamp(LocalDateTime.now()).build());
        paymentRepository.save(Payment.builder()
                .orderId(2L).userId(99L).status(Status.FAILED)
                .paymentAmount(new BigDecimal("50.00")).timestamp(LocalDateTime.now()).build());

        // even if the user passes not his userId, it is overridden from the JWT
        mockMvc.perform(get("/api/payments")
                        .param("userId", "99")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].userId").value(5));
    }

    //GET (admin)
    @Test
    void getAll_shouldReturn200ForAdmin() throws Exception {
        String adminToken = generateToken(1L, "ADMIN");

        mockMvc.perform(get("/api/payments")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray());
    }

    @Test
    void getAll_shouldFilterByUserIdAndStatus() throws Exception {
        String adminToken = generateToken(1L, "ADMIN");
        paymentRepository.save(Payment.builder()
                .orderId(1L).userId(5L).status(Status.SUCCESS)
                .paymentAmount(new BigDecimal("100.00")).timestamp(LocalDateTime.now()).build());
        paymentRepository.save(Payment.builder()
                .orderId(2L).userId(5L).status(Status.FAILED)
                .paymentAmount(new BigDecimal("50.00")).timestamp(LocalDateTime.now()).build());
        paymentRepository.save(Payment.builder()
                .orderId(3L).userId(99L).status(Status.SUCCESS)
                .paymentAmount(new BigDecimal("25.00")).timestamp(LocalDateTime.now()).build());

        mockMvc.perform(get("/api/payments")
                        .param("userId", "5")
                        .param("status", "SUCCESS")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].orderId").value(1));
    }

    //summary
    @Test
    void getUserSummary_shouldSumOnlyThatUser() throws Exception {
        LocalDateTime from = LocalDateTime.now().minusDays(1);
        LocalDateTime to = LocalDateTime.now().plusDays(1);

        paymentRepository.save(Payment.builder()
                .orderId(1L).userId(5L).status(Status.SUCCESS)
                .paymentAmount(new BigDecimal("100.00")).timestamp(LocalDateTime.now()).build());
        paymentRepository.save(Payment.builder()
                .orderId(2L).userId(5L).status(Status.FAILED)
                .paymentAmount(new BigDecimal("50.00")).timestamp(LocalDateTime.now()).build());
        paymentRepository.save(Payment.builder()
                .orderId(3L).userId(99L).status(Status.SUCCESS)
                .paymentAmount(new BigDecimal("25.00")).timestamp(LocalDateTime.now()).build());

        mockMvc.perform(get("/api/payments/users/5/summary")
                        .param("from", from.toString())
                        .param("to", to.toString())
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").value(150.00));
    }

    @Test
    void getUserSummary_shouldReturn403ForAnotherUser() throws Exception {
        LocalDateTime from = LocalDateTime.now().minusDays(1);
        LocalDateTime to = LocalDateTime.now().plusDays(1);

        mockMvc.perform(get("/api/payments/users/99/summary")
                        .param("from", from.toString())
                        .param("to", to.toString())
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void getSummary_shouldReturn403ForUser() throws Exception {
        LocalDateTime from = LocalDateTime.now().minusDays(1);
        LocalDateTime to = LocalDateTime.now().plusDays(1);

        mockMvc.perform(get("/api/payments/summary")
                        .param("from", from.toString())
                        .param("to", to.toString())
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void getSummary_shouldReturn200ForAdmin() throws Exception {
        String adminToken = generateToken(1L, "ADMIN");
        LocalDateTime from = LocalDateTime.now().minusDays(1);
        LocalDateTime to = LocalDateTime.now().plusDays(1);

        paymentRepository.save(Payment.builder()
                .orderId(1L).userId(5L).status(Status.SUCCESS)
                .paymentAmount(new BigDecimal("100.00")).timestamp(LocalDateTime.now()).build());
        paymentRepository.save(Payment.builder()
                .orderId(2L).userId(99L).status(Status.SUCCESS)
                .paymentAmount(new BigDecimal("25.00")).timestamp(LocalDateTime.now()).build());

        mockMvc.perform(get("/api/payments/summary")
                        .param("from", from.toString())
                        .param("to", to.toString())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").value(125.00));
    }
}