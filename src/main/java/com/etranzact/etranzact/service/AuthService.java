package com.etranzact.etranzact.service;

import com.etranzact.etranzact.dto.request.LoginRequest;
import com.etranzact.etranzact.dto.request.RefreshTokenRequest;
import com.etranzact.etranzact.dto.request.RegisterRequest;
import com.etranzact.etranzact.dto.response.AuthResponse;

public interface AuthService {
    AuthResponse register(RegisterRequest request);
    AuthResponse login(LoginRequest request);
    AuthResponse refresh(RefreshTokenRequest request);
    void logout(RefreshTokenRequest request);
}
