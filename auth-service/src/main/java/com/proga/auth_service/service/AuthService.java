package com.proga.auth_service.service;

import com.proga.auth_service.dto.*;

public interface AuthService {
    AuthResponse register(RegisterRequest request);

    AuthResponse login(LoginRequest request);

    AuthResponse verifyOtp(VerifyOtpRequest request);

    AuthResponse resendOtp(ResendOtpRequest request);

    UserResponse getCurrentUser(long userId);

    void sendForgotPasswordOtp(ForgotPasswordRequest request);

    void resetPasswordWithOtp(ResetPasswordRequest request);

    String sendChangePasswordOtp(long userId);

    void changePassword(long userId, ChangePasswordRequest request);

    void logout(long userId, String platform, String sessionId);
}
