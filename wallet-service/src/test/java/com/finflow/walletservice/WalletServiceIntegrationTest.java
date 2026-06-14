package com.finflow.walletservice;

import com.finflow.common.exception.InsufficientBalanceException;
import com.finflow.common.exception.ValidationException;
import com.finflow.walletservice.client.UserServiceClient;
import com.finflow.walletservice.client.dto.InternalUserResponse;
import com.finflow.walletservice.dto.CreditDebitRequest;
import com.finflow.walletservice.dto.TransferRequest;
import com.finflow.walletservice.dto.TransferResponse;
import com.finflow.walletservice.repository.LedgerEntryRepository;
import com.finflow.walletservice.repository.WalletRepository;
import com.finflow.walletservice.service.TransferService;
import com.finflow.walletservice.service.WalletService;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest
@Testcontainers
class WalletServiceIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"))
            .withDatabaseName("finflow_wallet")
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

    @Autowired
    private TransferService transferService;

    @Autowired
    private WalletService walletService;

    @Autowired
    private WalletRepository walletRepository;

    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @BeforeEach
    void setUp() {
        when(userServiceClient.getUser(any(UUID.class))).thenAnswer(invocation -> {
            UUID userId = invocation.getArgument(0);
            return new InternalUserResponse(userId, "User-" + userId, userId + "@test.com", "VERIFIED", "USER");
        });
    }

    private UUID createFundedWallet(BigDecimal openingBalance) {
        UUID userId = UUID.randomUUID();
        walletService.createWallet(userId);
        if (openingBalance.compareTo(BigDecimal.ZERO) > 0) {
            walletService.credit(new CreditDebitRequest(userId, openingBalance, "seed-" + UUID.randomUUID()));
        }
        return userId;
    }

    @Test
    void concurrentTransfers_exactlyHalfSucceed() throws Exception {
        UUID sender = createFundedWallet(new BigDecimal("1000.00"));
        UUID receiver = createFundedWallet(BigDecimal.ZERO);

        int threadCount = 20;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);

        List<Callable<String>> tasks = new ArrayList<>();
        for (int i = 0; i < threadCount; i++) {
            tasks.add(() -> {
                ready.countDown();
                start.await();
                try {
                    transferService.transfer(sender,
                            new TransferRequest(receiver, new BigDecimal("100.00"), "concurrent"),
                            UUID.randomUUID().toString());
                    return "SUCCESS";
                } catch (InsufficientBalanceException ex) {
                    return "INSUFFICIENT";
                }
            });
        }

        List<Future<String>> futures = new ArrayList<>();
        for (Callable<String> task : tasks) {
            futures.add(executor.submit(task));
        }
        ready.await();
        start.countDown();

        int success = 0;
        int insufficient = 0;
        for (Future<String> f : futures) {
            String result = f.get(30, TimeUnit.SECONDS);
            if ("SUCCESS".equals(result)) {
                success++;
            } else if ("INSUFFICIENT".equals(result)) {
                insufficient++;
            }
        }
        executor.shutdown();

        assertEquals(10, success, "Exactly 10 of 20 transfers of 100 from a 1000 balance should succeed");
        assertEquals(10, insufficient, "Exactly 10 of 20 transfers should fail with insufficient balance");

        BigDecimal senderBalance = walletRepository.findByUserId(sender)
                .map(w -> ledgerEntryRepository.computeBalance(w.getId()))
                .orElseThrow();
        BigDecimal receiverBalance = walletRepository.findByUserId(receiver)
                .map(w -> ledgerEntryRepository.computeBalance(w.getId()))
                .orElseThrow();

        assertEquals(0, senderBalance.compareTo(BigDecimal.ZERO), "Sender balance should be fully drained to 0");
        assertEquals(0, receiverBalance.compareTo(new BigDecimal("1000.00")), "Receiver should have received 1000 total");
    }

    @Test
    void idempotentTransfer_replayReturnsCachedResponseWithoutDuplicateLedgerEntries() {
        UUID sender = createFundedWallet(new BigDecimal("500.00"));
        UUID receiver = createFundedWallet(BigDecimal.ZERO);
        String idempotencyKey = UUID.randomUUID().toString();
        TransferRequest request = new TransferRequest(receiver, new BigDecimal("50.00"), "idempotent test");

        TransferResponse first = transferService.transfer(sender, request, idempotencyKey);
        TransferResponse second = transferService.transfer(sender, request, idempotencyKey);

        assertEquals(first.transactionId(), second.transactionId());
        assertEquals(2L, ledgerEntryRepository.countByTransactionId(first.transactionId()));
    }

    @Test
    void selfTransfer_throwsValidationException() {
        UUID user = createFundedWallet(new BigDecimal("100.00"));
        TransferRequest request = new TransferRequest(user, new BigDecimal("10.00"), "self transfer");

        assertThrows(ValidationException.class,
                () -> transferService.transfer(user, request, UUID.randomUUID().toString()));
    }

    @Test
    void insufficientBalance_throwsInsufficientBalanceException() {
        UUID sender = createFundedWallet(BigDecimal.ZERO);
        UUID receiver = createFundedWallet(BigDecimal.ZERO);
        TransferRequest request = new TransferRequest(receiver, new BigDecimal("10.00"), "insufficient funds");

        assertThrows(InsufficientBalanceException.class,
                () -> transferService.transfer(sender, request, UUID.randomUUID().toString()));
    }
}
