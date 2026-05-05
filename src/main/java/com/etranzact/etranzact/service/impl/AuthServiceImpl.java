package com.etranzact.etranzact.service.impl;

import com.etranzact.etranzact.domain.entity.Customer;
import com.etranzact.etranzact.domain.entity.RefreshToken;
import com.etranzact.etranzact.dto.request.LoginRequest;
import com.etranzact.etranzact.dto.request.RefreshTokenRequest;
import com.etranzact.etranzact.dto.request.RegisterRequest;
import com.etranzact.etranzact.dto.response.AuthResponse;
import com.etranzact.etranzact.exception.CustomerNotFoundException;
import com.etranzact.etranzact.exception.DuplicateEmailException;
import com.etranzact.etranzact.repository.CustomerRepository;
import com.etranzact.etranzact.security.JwtTokenProvider;
import com.etranzact.etranzact.service.AuthService;
import com.etranzact.etranzact.service.RefreshTokenService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class AuthServiceImpl implements AuthService {

    private final CustomerRepository customerRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider jwtTokenProvider;
    private final RefreshTokenService refreshTokenService;

    @Override
    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String email = request.getEmail().toLowerCase();
        if (customerRepository.existsByEmail(email)) {
            throw new DuplicateEmailException(email);
        }
        Customer customer = Customer.builder()
                .firstName(request.getFirstName())
                .lastName(request.getLastName())
                .email(email)
                .password(passwordEncoder.encode(request.getPassword()))
                .phone(request.getPhone())
                .build();
        customer = customerRepository.save(customer);
        log.info("Registered new customer: {}", customer.getEmail());

        String accessToken = jwtTokenProvider.generateToken(customer.getEmail());
        RefreshToken refreshToken = refreshTokenService.create(customer);
        return buildAuthResponse(customer, accessToken, refreshToken.getToken());
    }

    @Override
    @Transactional
    public AuthResponse login(LoginRequest request) {
        String email = request.getEmail().toLowerCase();
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(email, request.getPassword()));

        String accessToken = jwtTokenProvider.generateToken(authentication);
        Customer customer = customerRepository.findByEmail(email)
                .orElseThrow(() -> new CustomerNotFoundException(email));

        refreshTokenService.revokeAll(customer.getId());
        RefreshToken refreshToken = refreshTokenService.create(customer);
        log.info("Customer logged in: {}", request.getEmail());
        return buildAuthResponse(customer, accessToken, refreshToken.getToken());
    }

    @Override
    @Transactional
    public AuthResponse refresh(RefreshTokenRequest request) {
        RefreshToken refreshToken = refreshTokenService.validate(request.getRefreshToken());
        Customer customer = refreshToken.getCustomer();
        String newAccessToken = jwtTokenProvider.generateToken(customer.getEmail());
        refreshTokenService.revoke(request.getRefreshToken());
        RefreshToken newRefreshToken = refreshTokenService.create(customer);
        return buildAuthResponse(customer, newAccessToken, newRefreshToken.getToken());
    }

    @Override
    @Transactional
    public void logout(RefreshTokenRequest request) {
        refreshTokenService.revoke(request.getRefreshToken());
    }

    private AuthResponse buildAuthResponse(Customer customer, String accessToken, String refreshToken) {
        return AuthResponse.builder()
                .token(accessToken)
                .tokenType("Bearer")
                .refreshToken(refreshToken)
                .customerId(customer.getId())
                .email(customer.getEmail())
                .firstName(customer.getFirstName())
                .lastName(customer.getLastName())
                .build();
    }
}
