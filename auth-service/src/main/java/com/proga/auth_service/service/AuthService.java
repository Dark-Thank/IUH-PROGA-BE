package com.proga.auth_service.service;

import com.proga.auth_service.dto.*;

public interface AuthService {
    UserResponse register(RegisterRequest request);

    AuthResponse login(LoginRequest request);

    UserResponse getCurrentUser(long userId);

    void sendForgotPasswordOtp(ForgotPasswordRequest request);

    void resetPasswordWithOtp(ResetPasswordRequest request);

    void changePassword(long userId, ChangePasswordRequest request);
}
