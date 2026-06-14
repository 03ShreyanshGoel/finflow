package com.finflow.userservice.controller;

import com.finflow.common.exception.UnauthorizedException;
import com.finflow.userservice.dto.InternalUserResponse;
import com.finflow.userservice.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/internal/users")
@RequiredArgsConstructor
public class InternalUserController {

    private static final String INTERNAL_KEY_HEADER = "X-Internal-Key";

    private final UserService userService;

    @Value("${internal.api-key}")
    private String internalApiKey;

    @GetMapping("/{id}")
    public ResponseEntity<InternalUserResponse> getInternalUser(
            @PathVariable UUID id,
            @RequestHeader(value = INTERNAL_KEY_HEADER, required = false) String internalKey) {
        validateInternalKey(internalKey);
        return ResponseEntity.ok(userService.getInternalUser(id));
    }

    private void validateInternalKey(String providedKey) {
        if (providedKey == null || !internalApiKey.equals(providedKey)) {
            throw new UnauthorizedException("Invalid or missing internal API key");
        }
    }
}
