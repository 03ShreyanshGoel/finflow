package com.finflow.userservice.service;

import com.finflow.common.exception.UnauthorizedException;
import com.finflow.common.exception.UserBlockedException;
import com.finflow.common.exception.ValidationException;
import com.finflow.userservice.client.WalletServiceClient;
import com.finflow.userservice.constants.KycStatus;
import com.finflow.userservice.constants.UserRole;
import com.finflow.userservice.dto.LoginRequest;
import com.finflow.userservice.dto.LoginResponse;
import com.finflow.userservice.dto.RegisterRequest;
import com.finflow.userservice.dto.RegisterResponse;
import com.finflow.userservice.entity.User;
import com.finflow.userservice.repository.UserRepository;
import com.finflow.userservice.security.JwtService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final WalletServiceClient walletServiceClient;
    private final JwtService jwtService;

    @Transactional
    public RegisterResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(request.email())) {
            throw new ValidationException("A user with this email already exists");
        }
        if (userRepository.existsByPhone(request.phone())) {
            throw new ValidationException("A user with this phone number already exists");
        }

        User user = User.builder()
                .name(request.name())
                .email(request.email())
                .phone(request.phone())
                .password(passwordEncoder.encode(request.password()))
                .kycStatus(KycStatus.PENDING)
                .role(UserRole.USER)
                .build();

        user = userRepository.save(user);
        userRepository.flush();

        // Throwing here rolls back the user insert above (single @Transactional method).
        walletServiceClient.createWallet(user.getId());

        log.info("Registered new user userId={} email={}", user.getId(), user.getEmail());

        return new RegisterResponse(user.getId(), user.getEmail(),
                "Registration successful. Awaiting KYC verification.");
    }

    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        User user = userRepository.findByEmail(request.email())
                .orElseThrow(() -> new UnauthorizedException("Invalid email or password"));

        if (!passwordEncoder.matches(request.password(), user.getPassword())) {
            throw new UnauthorizedException("Invalid email or password");
        }

        if (KycStatus.BLOCKED.equals(user.getKycStatus())) {
            throw new UserBlockedException("This account has been blocked");
        }

        String token = jwtService.issueToken(user);
        return new LoginResponse(token, jwtService.getExpiry(token), user.getId(), user.getRole());
    }
}
