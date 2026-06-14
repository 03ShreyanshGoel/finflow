package com.finflow.userservice.client;

import com.finflow.userservice.client.dto.CreateWalletRequest;
import com.finflow.userservice.client.dto.CreateWalletResponse;
import com.finflow.userservice.exception.WalletServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.UUID;

@Component
public class WalletServiceClient {

    private static final Logger log = LoggerFactory.getLogger(WalletServiceClient.class);
    private static final String INTERNAL_KEY_HEADER = "X-Internal-Key";

    private final RestTemplate restTemplate;
    private final String walletServiceUrl;
    private final String internalApiKey;

    public WalletServiceClient(RestTemplate restTemplate,
                                @Value("${wallet.service.url}") String walletServiceUrl,
                                @Value("${internal.api-key}") String internalApiKey) {
        this.restTemplate = restTemplate;
        this.walletServiceUrl = walletServiceUrl;
        this.internalApiKey = internalApiKey;
    }

    public CreateWalletResponse createWallet(UUID userId) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(INTERNAL_KEY_HEADER, internalApiKey);
        HttpEntity<CreateWalletRequest> entity = new HttpEntity<>(new CreateWalletRequest(userId), headers);

        try {
            ResponseEntity<CreateWalletResponse> response = restTemplate.exchange(
                    walletServiceUrl + "/internal/wallets",
                    HttpMethod.POST,
                    entity,
                    CreateWalletResponse.class
            );
            if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                throw new WalletServiceException("Wallet service returned status " + response.getStatusCode());
            }
            return response.getBody();
        } catch (RestClientException ex) {
            log.error("Failed to create wallet for userId={}: {}", userId, ex.getMessage());
            throw new WalletServiceException("Failed to create wallet for user " + userId, ex);
        }
    }
}
