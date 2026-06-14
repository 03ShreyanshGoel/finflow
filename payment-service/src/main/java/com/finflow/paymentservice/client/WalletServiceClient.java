package com.finflow.paymentservice.client;

import com.finflow.common.dto.ErrorResponse;
import com.finflow.common.exception.InsufficientBalanceException;
import com.finflow.common.exception.WalletNotFoundException;
import com.finflow.paymentservice.client.dto.CreditDebitRequest;
import com.finflow.paymentservice.client.dto.CreditDebitResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.util.UUID;

@Component
public class WalletServiceClient {

    private static final Logger log = LoggerFactory.getLogger(WalletServiceClient.class);
    private static final String INTERNAL_KEY_HEADER = "X-Internal-Key";

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final String walletServiceUrl;
    private final String internalApiKey;

    public WalletServiceClient(RestTemplate restTemplate,
                                ObjectMapper objectMapper,
                                @Value("${wallet.service.url}") String walletServiceUrl,
                                @Value("${internal.api-key}") String internalApiKey) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.walletServiceUrl = walletServiceUrl;
        this.internalApiKey = internalApiKey;
    }

    public CreditDebitResponse credit(UUID userId, BigDecimal amount, String referenceId) {
        return call("/internal/wallets/credit", new CreditDebitRequest(userId, amount, referenceId));
    }

    public CreditDebitResponse debit(UUID userId, BigDecimal amount, String referenceId) {
        return call("/internal/wallets/debit", new CreditDebitRequest(userId, amount, referenceId));
    }

    private CreditDebitResponse call(String path, CreditDebitRequest request) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(INTERNAL_KEY_HEADER, internalApiKey);
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        HttpEntity<CreditDebitRequest> entity = new HttpEntity<>(request, headers);

        try {
            ResponseEntity<CreditDebitResponse> response = restTemplate.exchange(
                    walletServiceUrl + path,
                    HttpMethod.POST,
                    entity,
                    CreditDebitResponse.class
            );
            CreditDebitResponse body = response.getBody();
            if (body == null) {
                throw new WalletServiceUnavailableException("Empty response from wallet-service", null);
            }
            return body;
        } catch (HttpClientErrorException ex) {
            String errorCode = readErrorCode(ex);
            if ("WALLET_NOT_FOUND".equals(errorCode)) {
                throw new WalletNotFoundException("Wallet not found for user: " + request.userId());
            }
            if ("INSUFFICIENT_BALANCE".equals(errorCode)) {
                throw new InsufficientBalanceException("Wallet balance is insufficient");
            }
            log.error("wallet-service call failed for userId={}: {}", request.userId(), ex.getMessage());
            throw new WalletServiceUnavailableException("Failed to reach wallet-service", ex);
        } catch (RestClientException ex) {
            log.error("wallet-service call failed for userId={}: {}", request.userId(), ex.getMessage());
            throw new WalletServiceUnavailableException("Failed to reach wallet-service", ex);
        }
    }

    private String readErrorCode(HttpClientErrorException ex) {
        try {
            ErrorResponse body = objectMapper.readValue(ex.getResponseBodyAsString(), ErrorResponse.class);
            return body.getError();
        } catch (Exception parseEx) {
            return null;
        }
    }
}
