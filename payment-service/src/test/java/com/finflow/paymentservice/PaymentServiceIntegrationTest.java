package com.finflow.paymentservice;

import com.finflow.common.exception.KycNotVerifiedException;
import com.finflow.common.exception.PaymentFailedBusinessException;
import com.finflow.paymentservice.client.UserServiceClient;
import com.finflow.paymentservice.client.WalletServiceClient;
import com.finflow.paymentservice.client.dto.CreditDebitResponse;
import com.finflow.paymentservice.client.dto.InternalUserResponse;
import com.finflow.paymentservice.dto.PaymentResponse;
import com.finflow.paymentservice.dto.TopUpRequest;
import com.finflow.paymentservice.dto.WithdrawalRequest;
import com.finflow.paymentservice.entity.PaymentStatus;
import com.finflow.paymentservice.entity.PaymentType;
import com.finflow.paymentservice.repository.PaymentTransactionRepository;
import com.finflow.paymentservice.service.MockBankApiClient;
import com.finflow.paymentservice.service.PaymentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@Testcontainers
class PaymentServiceIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"))
            .withDatabaseName("finflow_payment")
            .withUsername("finflow")
            .withPassword("finflow123");

    @Container
    static KafkaContainer kafka = new KafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.5.0"));

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    @MockBean
    private UserServiceClient userServiceClient;

    @MockBean
    private WalletServiceClient walletServiceClient;

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private PaymentTransactionRepository paymentTransactionRepository;

    private UUID userId;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        when(userServiceClient.getUser(any(UUID.class))).thenAnswer(invocation -> {
            UUID id = invocation.getArgument(0);
            return new InternalUserResponse(id, "User-" + id, id + "@test.com", "VERIFIED", "USER");
        });
        when(walletServiceClient.credit(any(UUID.class), any(BigDecimal.class), anyString()))
                .thenReturn(new CreditDebitResponse(UUID.randomUUID(), new BigDecimal("100.00")));
        when(walletServiceClient.debit(any(UUID.class), any(BigDecimal.class), anyString()))
                .thenReturn(new CreditDebitResponse(UUID.randomUUID(), new BigDecimal("0.00")));
    }

    @Test
    void topUp_success_recordsCompletedTransactionAndCreditsWallet() {
        String idempotencyKey = UUID.randomUUID().toString();
        PaymentResponse response = paymentService.topUp(userId, new TopUpRequest(new BigDecimal("100.00")), idempotencyKey);

        assertEquals("TOPUP", response.type());
        assertEquals("COMPLETED", response.status());
        verify(walletServiceClient, times(1)).credit(eq(userId), eq(new BigDecimal("100.00")), eq(idempotencyKey));

        List<com.finflow.paymentservice.entity.PaymentTransaction> transactions =
                paymentTransactionRepository.findByUserIdOrderByCreatedAtDesc(userId, org.springframework.data.domain.PageRequest.of(0, 10)).getContent();
        assertEquals(1, transactions.size());
        assertEquals(PaymentStatus.COMPLETED, transactions.get(0).getStatus());
        assertEquals(PaymentType.TOPUP, transactions.get(0).getType());
    }

    @Test
    void topUp_bankDecline_throwsAndRecordsFailedTransactionWithoutCreditingWallet() {
        String idempotencyKey = UUID.randomUUID().toString();
        TopUpRequest request = new TopUpRequest(MockBankApiClient.FAILURE_TRIGGER_AMOUNT);

        assertThrows(PaymentFailedBusinessException.class,
                () -> paymentService.topUp(userId, request, idempotencyKey));

        verify(walletServiceClient, times(0)).credit(any(UUID.class), any(BigDecimal.class), anyString());

        List<com.finflow.paymentservice.entity.PaymentTransaction> transactions =
                paymentTransactionRepository.findByUserIdOrderByCreatedAtDesc(userId, org.springframework.data.domain.PageRequest.of(0, 10)).getContent();
        assertEquals(1, transactions.size());
        assertEquals(PaymentStatus.FAILED, transactions.get(0).getStatus());
    }

    @Test
    void withdraw_success_recordsCompletedTransactionAndDebitsWallet() {
        String idempotencyKey = UUID.randomUUID().toString();
        PaymentResponse response = paymentService.withdraw(userId, new WithdrawalRequest(new BigDecimal("50.00")), idempotencyKey);

        assertEquals("WITHDRAWAL", response.type());
        assertEquals("COMPLETED", response.status());
        verify(walletServiceClient, times(1)).debit(eq(userId), eq(new BigDecimal("50.00")), eq(idempotencyKey));
        verify(walletServiceClient, times(0)).credit(any(UUID.class), any(BigDecimal.class), anyString());
    }

    @Test
    void withdraw_bankDecline_compensatesByCreditingWalletBack() {
        String idempotencyKey = UUID.randomUUID().toString();
        WithdrawalRequest request = new WithdrawalRequest(MockBankApiClient.FAILURE_TRIGGER_AMOUNT);

        assertThrows(PaymentFailedBusinessException.class,
                () -> paymentService.withdraw(userId, request, idempotencyKey));

        verify(walletServiceClient, times(1)).debit(eq(userId), eq(MockBankApiClient.FAILURE_TRIGGER_AMOUNT), eq(idempotencyKey));
        verify(walletServiceClient, times(1)).credit(eq(userId), eq(MockBankApiClient.FAILURE_TRIGGER_AMOUNT), eq(idempotencyKey + "-reversal"));

        List<com.finflow.paymentservice.entity.PaymentTransaction> transactions =
                paymentTransactionRepository.findByUserIdOrderByCreatedAtDesc(userId, org.springframework.data.domain.PageRequest.of(0, 10)).getContent();
        assertEquals(1, transactions.size());
        assertEquals(PaymentStatus.FAILED, transactions.get(0).getStatus());
    }

    @Test
    void topUp_idempotentRetry_returnsCachedResponseWithoutSecondWalletCredit() {
        String idempotencyKey = UUID.randomUUID().toString();
        TopUpRequest request = new TopUpRequest(new BigDecimal("75.00"));

        PaymentResponse first = paymentService.topUp(userId, request, idempotencyKey);
        PaymentResponse second = paymentService.topUp(userId, request, idempotencyKey);

        assertEquals(first.transactionId(), second.transactionId());
        verify(walletServiceClient, times(1)).credit(eq(userId), eq(new BigDecimal("75.00")), eq(idempotencyKey));
    }

    @Test
    void topUp_kycNotVerified_throwsAndDoesNotCallBankOrWallet() {
        UUID unverifiedUser = UUID.randomUUID();
        when(userServiceClient.getUser(unverifiedUser)).thenReturn(
                new InternalUserResponse(unverifiedUser, "User-" + unverifiedUser, unverifiedUser + "@test.com", "PENDING", "USER"));

        assertThrows(KycNotVerifiedException.class,
                () -> paymentService.topUp(unverifiedUser, new TopUpRequest(new BigDecimal("10.00")), UUID.randomUUID().toString()));

        verify(walletServiceClient, times(0)).credit(any(UUID.class), any(BigDecimal.class), anyString());
    }
}
