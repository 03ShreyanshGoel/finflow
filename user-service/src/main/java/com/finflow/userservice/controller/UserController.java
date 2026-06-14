package com.finflow.userservice.controller;

import com.finflow.userservice.dto.KycUpdateRequest;
import com.finflow.userservice.dto.UserResponse;
import com.finflow.userservice.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @GetMapping("/{id}")
    public ResponseEntity<UserResponse> getUser(
            @PathVariable UUID id,
            @RequestHeader("X-User-Id") String requesterId,
            @RequestHeader(value = "X-User-Role", required = false) String requesterRole) {
        return ResponseEntity.ok(userService.getUser(id, requesterId, requesterRole));
    }

    @PatchMapping("/{id}/kyc")
    public ResponseEntity<UserResponse> updateKyc(
            @PathVariable UUID id,
            @Valid @RequestBody KycUpdateRequest request,
            @RequestHeader(value = "X-User-Role", required = false) String requesterRole) {
        return ResponseEntity.ok(userService.updateKyc(id, request, requesterRole));
    }
}
