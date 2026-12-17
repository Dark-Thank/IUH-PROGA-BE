package com.proga.auth_service.controller;

import com.proga.auth_service.dto.*;
import com.proga.auth_service.security.CustomUserDetails;
import com.proga.auth_service.security.JwtTokenProvider;
import com.proga.auth_service.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final JwtTokenProvider tokenProvider;

    @PostMapping("/register")
    public ResponseEntity<ApiResponse<AuthResponse>> register(
            @Valid @RequestBody RegisterRequest request,
            @RequestHeader(value = "X-Client-Platform", required = false) String headerPlatform) {
        if (!StringUtils.hasText(request.getPlatform()) && StringUtils.hasText(headerPlatform)) {
            request.setPlatform(headerPlatform);
        }
        AuthResponse response = authService.register(request);
        String msg = "Mã OTP 6 chữ số đã được gửi tới email " + response.getOtpEmail()
                + ". Vui lòng xác thực để hoàn tất đăng ký.";
        return ResponseEntity.ok(ApiResponse.success(msg, response));
    }

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<AuthResponse>> login(
            @Valid @RequestBody LoginRequest request,
            @RequestHeader(value = "X-Client-Platform", required = false) String headerPlatform) {
        if (!StringUtils.hasText(request.getPlatform()) && StringUtils.hasText(headerPlatform)) {
            request.setPlatform(headerPlatform);
        }
        AuthResponse response = authService.login(request);
        return ResponseEntity.ok(ApiResponse.success("Đăng nhập thành công", response));
    }

    @PostMapping("/verify-otp")
    public ResponseEntity<ApiResponse<AuthResponse>> verifyOtp(@Valid @RequestBody VerifyOtpRequest request) {
        AuthResponse response = authService.verifyOtp(request);
        return ResponseEntity.ok(ApiResponse.success("Xác thực OTP và đăng ký tài khoản thành công", response));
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

    @GetMapping("/session-status")
    public ResponseEntity<ApiResponse<Map<String, Object>>> sessionStatus(@AuthenticationPrincipal CustomUserDetails userDetails) {
        if (userDetails == null) {
            return ResponseEntity.status(401).body(ApiResponse.error(401, "Phiên đăng nhập đã hết hạn hoặc không hợp lệ."));
        }
        return ResponseEntity.ok(ApiResponse.success("Phiên làm việc hợp lệ", Map.of("active", true, "userId", userDetails.getId())));
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            HttpServletRequest httpRequest) {
        if (userDetails != null) {
            String bearer = httpRequest.getHeader("Authorization");
            if (StringUtils.hasText(bearer) && bearer.startsWith("Bearer ")) {
                String jwt = bearer.substring(7);
                if (tokenProvider.validateToken(jwt)) {
                    String sid = tokenProvider.getSessionIdFromJWT(jwt);
                    String platform = tokenProvider.getPlatformFromJWT(jwt);
                    authService.logout(userDetails.getId(), platform, sid);
                }
            }
        }
        return ResponseEntity.ok(ApiResponse.success("Đăng xuất thành công", null));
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

    @PostMapping("/change-password/send-otp")
    public ResponseEntity<ApiResponse<Map<String, Object>>> sendChangePasswordOtp(
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        if (userDetails == null) {
            return ResponseEntity.status(401).body(ApiResponse.error(401, "Vui lòng đăng nhập để yêu cầu mã OTP đổi mật khẩu"));
        }
        String recipientEmail = authService.sendChangePasswordOtp(userDetails.getId());
        String msg = "Mã OTP 6 chữ số đã được gửi tới email " + recipientEmail + " (hiệu lực 5 phút).";
        return ResponseEntity.ok(ApiResponse.success(msg, Map.of("otpEmail", recipientEmail, "cooldownSeconds", 45)));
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
