package com.etranzact.etranzact.service;

import com.etranzact.etranzact.domain.entity.Customer;
import com.etranzact.etranzact.domain.entity.RefreshToken;
import com.etranzact.etranzact.dto.request.LoginRequest;
import com.etranzact.etranzact.dto.request.RegisterRequest;
import com.etranzact.etranzact.dto.response.AuthResponse;
import com.etranzact.etranzact.exception.DuplicateEmailException;
import com.etranzact.etranzact.repository.CustomerRepository;
import com.etranzact.etranzact.security.JwtTokenProvider;
import com.etranzact.etranzact.service.impl.AuthServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock private CustomerRepository customerRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private AuthenticationManager authenticationManager;
    @Mock private JwtTokenProvider jwtTokenProvider;
    @Mock private RefreshTokenService refreshTokenService;

    @InjectMocks private AuthServiceImpl authService;

    @Test
    void register_success() {
        RegisterRequest request = new RegisterRequest();
        request.setFirstName("John");
        request.setLastName("Doe");
        request.setEmail("john@example.com");
        request.setPassword("password123");

        when(customerRepository.existsByEmail(anyString())).thenReturn(false);
        when(passwordEncoder.encode(anyString())).thenReturn("encoded");

        Customer savedCustomer = Customer.builder()
                .id(UUID.randomUUID()).firstName("John").lastName("Doe")
                .email("john@example.com").password("encoded").build();
        when(customerRepository.save(any(Customer.class))).thenReturn(savedCustomer);
        when(jwtTokenProvider.generateToken(anyString())).thenReturn("jwt.token.here");

        RefreshToken fakeRefreshToken = mock(RefreshToken.class);
        when(fakeRefreshToken.getToken()).thenReturn("refresh.token.here");
        when(refreshTokenService.create(any(Customer.class))).thenReturn(fakeRefreshToken);

        AuthResponse response = authService.register(request);

        assertThat(response.getToken()).isEqualTo("jwt.token.here");
        assertThat(response.getEmail()).isEqualTo("john@example.com");
        assertThat(response.getTokenType()).isEqualTo("Bearer");
        assertThat(response.getRefreshToken()).isEqualTo("refresh.token.here");
    }

    @Test
    void register_duplicateEmail_throwsException() {
        RegisterRequest request = new RegisterRequest();
        request.setEmail("existing@example.com");
        request.setPassword("password123");

        when(customerRepository.existsByEmail("existing@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(DuplicateEmailException.class)
                .hasMessageContaining("existing@example.com");
    }

    @Test
    void login_success() {
        LoginRequest request = new LoginRequest();
        request.setEmail("john@example.com");
        request.setPassword("password123");

        Authentication auth = mock(Authentication.class);
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class))).thenReturn(auth);
        when(jwtTokenProvider.generateToken(auth)).thenReturn("jwt.token.here");

        Customer customer = Customer.builder()
                .id(UUID.randomUUID()).firstName("John").lastName("Doe")
                .email("john@example.com").password("encoded").build();
        when(customerRepository.findByEmail("john@example.com")).thenReturn(Optional.of(customer));

        RefreshToken fakeRefreshToken = mock(RefreshToken.class);
        when(fakeRefreshToken.getToken()).thenReturn("refresh.token.here");
        when(refreshTokenService.create(any(Customer.class))).thenReturn(fakeRefreshToken);

        AuthResponse response = authService.login(request);

        assertThat(response.getToken()).isEqualTo("jwt.token.here");
        assertThat(response.getEmail()).isEqualTo("john@example.com");
        assertThat(response.getRefreshToken()).isEqualTo("refresh.token.here");
    }
}
