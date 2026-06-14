package com.finflow.userservice.service;

import com.finflow.common.exception.UnauthorizedException;
import com.finflow.common.exception.UserNotFoundException;
import com.finflow.common.exception.ValidationException;
import com.finflow.userservice.constants.KycStatus;
import com.finflow.userservice.constants.UserRole;
import com.finflow.userservice.dto.InternalUserResponse;
import com.finflow.userservice.dto.KycUpdateRequest;
import com.finflow.userservice.dto.UserResponse;
import com.finflow.userservice.entity.User;
import com.finflow.userservice.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public UserResponse getUser(UUID id, String requesterId, String requesterRole) {
        boolean isSelf = id.toString().equals(requesterId);
        boolean isAdmin = UserRole.ADMIN.equals(requesterRole);
        if (!isSelf && !isAdmin) {
            throw new UnauthorizedException("You are not allowed to view this user");
        }

        User user = userRepository.findById(id)
                .orElseThrow(() -> new UserNotFoundException("User not found: " + id));

        return toUserResponse(user);
    }

    @Transactional
    public UserResponse updateKyc(UUID id, KycUpdateRequest request, String requesterRole) {
        if (!UserRole.ADMIN.equals(requesterRole)) {
            throw new UnauthorizedException("Only admins can update KYC status");
        }

        String newStatus = request.kycStatus();
        if (!KycStatus.VERIFIED.equals(newStatus) && !KycStatus.BLOCKED.equals(newStatus)) {
            throw new ValidationException("kycStatus must be VERIFIED or BLOCKED");
        }

        User user = userRepository.findById(id)
                .orElseThrow(() -> new UserNotFoundException("User not found: " + id));

        user.setKycStatus(newStatus);
        user = userRepository.save(user);

        return toUserResponse(user);
    }

    @Transactional(readOnly = true)
    public InternalUserResponse getInternalUser(UUID id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new UserNotFoundException("User not found: " + id));

        return new InternalUserResponse(user.getId(), user.getName(), user.getEmail(),
                user.getKycStatus(), user.getRole());
    }

    private UserResponse toUserResponse(User user) {
        return new UserResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getPhone(),
                user.getKycStatus(),
                user.getRole(),
                user.getCreatedAt(),
                user.getUpdatedAt()
        );
    }
}
