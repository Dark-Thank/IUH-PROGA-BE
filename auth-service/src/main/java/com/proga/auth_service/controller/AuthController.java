package com.proga.auth_service.controller;

import com.proga.auth_service.dto.*;
import com.proga.auth_service.security.CustomUserDetails;
import com.proga.auth_service.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/register")
    public ResponseEntity<ApiResponse<AuthResponse>> register(@Valid @RequestBody RegisterRequest request) {
        AuthResponse response = authService.register(request);
        String msg = "Mã OTP 6 chữ số đã được gửi tới email " + response.getOtpEmail()
                + ". Vui lòng xác thực để hoàn tất đăng ký.";
        return ResponseEntity.ok(ApiResponse.success(msg, response));
    }

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<AuthResponse>> login(@Valid @RequestBody LoginRequest request) {
        AuthResponse response = authService.login(request);
        String msg = "Mật khẩu chính xác. Mã OTP 6 chữ số đã được gửi tới email " + response.getOtpEmail()
                + " để hoàn tất đăng nhập.";
        return ResponseEntity.ok(ApiResponse.success(msg, response));
    }

    @PostMapping("/verify-otp")
    public ResponseEntity<ApiResponse<AuthResponse>> verifyOtp(@Valid @RequestBody VerifyOtpRequest request) {
        AuthResponse response = authService.verifyOtp(request);
        String msg = "REGISTER".equalsIgnoreCase(response.getOtpPurpose())
                ? "Xác thực OTP và đăng ký tài khoản thành công"
                : "Xác thực OTP và đăng nhập thành công";
        return ResponseEntity.ok(ApiResponse.success(msg, response));
    }

    @PostMapping("/resend-otp")
    public ResponseEntity<ApiResponse<AuthResponse>> resendOtp(@Valid @RequestBody ResendOtpRequest request) {
        AuthResponse response = authService.resendOtp(request);
        String msg = "Đã gửi lại mã OTP 6 chữ số tới email " + response.getOtpEmail() + ".";
        return ResponseEntity.ok(ApiResponse.success(msg, response));
    }

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<UserResponse>> getCurrentUser(@AuthenticationPrincipal CustomUserDetails userDetails) {
        if (userDetails == null) {
            return ResponseEntity.status(401).body(ApiResponse.error(401, "Phiên đăng nhập không hợp lệ"));
        }
        UserResponse response = authService.getCurrentUser(userDetails.getId());
        return ResponseEntity.ok(ApiResponse.success("Lấy thông tin tài khoản thành công", response));
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<ApiResponse<Void>> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        authService.sendForgotPasswordOtp(request);
        return ResponseEntity.ok(ApiResponse.success("Mã OTP 6 chữ số đã được gửi tới email của bạn (hiệu lực 5 phút).", null));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<ApiResponse<Void>> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        authService.resetPasswordWithOtp(request);
        return ResponseEntity.ok(ApiResponse.success("Đặt lại mật khẩu thành công. Vui lòng đăng nhập lại bằng mật khẩu mới.", null));
    }

    @PostMapping("/change-password")
    public ResponseEntity<ApiResponse<Void>> changePassword(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody ChangePasswordRequest request) {
        if (userDetails == null) {
            return ResponseEntity.status(401).body(ApiResponse.error(401, "Vui lòng đăng nhập để đổi mật khẩu"));
        }
        authService.changePassword(userDetails.getId(), request);
        return ResponseEntity.ok(ApiResponse.success("Đổi mật khẩu thành công. Vui lòng đăng nhập lại.", null));
    }
}
