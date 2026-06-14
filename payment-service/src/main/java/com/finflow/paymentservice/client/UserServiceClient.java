package com.finflow.paymentservice.client;

import com.finflow.common.exception.UserNotFoundException;
import com.finflow.paymentservice.client.dto.InternalUserResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.UUID;

@Component
public class UserServiceClient {

    private static final Logger log = LoggerFactory.getLogger(UserServiceClient.class);
    private static final String INTERNAL_KEY_HEADER = "X-Internal-Key";

    private final RestTemplate restTemplate;
    private final String userServiceUrl;
    private final String internalApiKey;

    public UserServiceClient(RestTemplate restTemplate,
                              @Value("${user.service.url}") String userServiceUrl,
                              @Value("${internal.api-key}") String internalApiKey) {
        this.restTemplate = restTemplate;
        this.userServiceUrl = userServiceUrl;
        this.internalApiKey = internalApiKey;
    }

    public InternalUserResponse getUser(UUID userId) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(INTERNAL_KEY_HEADER, internalApiKey);
        HttpEntity<Void> entity = new HttpEntity<>(headers);

        try {
            ResponseEntity<InternalUserResponse> response = restTemplate.exchange(
                    userServiceUrl + "/internal/users/" + userId,
                    HttpMethod.GET,
                    entity,
                    InternalUserResponse.class
            );
            InternalUserResponse body = response.getBody();
            if (body == null) {
                throw new UserNotFoundException("User not found: " + userId);
            }
            return body;
        } catch (HttpClientErrorException ex) {
            if (ex.getStatusCode() == HttpStatusCode.valueOf(404)) {
                throw new UserNotFoundException("User not found: " + userId);
            }
            log.error("user-service call failed for userId={}: {}", userId, ex.getMessage());
            throw new UserServiceUnavailableException("Failed to reach user-service", ex);
        } catch (RestClientException ex) {
            log.error("user-service call failed for userId={}: {}", userId, ex.getMessage());
            throw new UserServiceUnavailableException("Failed to reach user-service", ex);
        }
    }
}
