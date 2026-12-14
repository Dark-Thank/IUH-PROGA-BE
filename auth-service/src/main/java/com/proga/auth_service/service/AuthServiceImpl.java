package com.proga.auth_service.service;

import com.proga.auth_service.dto.*;
import com.proga.auth_service.exception.DuplicateResourceException;
import com.proga.auth_service.model.User;
import com.proga.auth_service.repository.UserRepository;
import com.proga.auth_service.security.JwtTokenProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider tokenProvider;

    @Value("${notification.service.url:http://notification-service:8084}")
    private String notificationServiceUrl;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final SecureRandom secureRandom = new SecureRandom();
    private final Map<String, OtpRecord> otpStore = new ConcurrentHashMap<>();

    private static final long OTP_TTL_SECONDS = 300; // 5 phút
    private static final long OTP_RESEND_COOLDOWN_SECONDS = 45;
    private static final int MAX_OTP_ATTEMPTS = 5;

    private static class OtpRecord {
        final String code;
        final Instant expiresAt;
        final Instant sentAt;
        int attempts;

        OtpRecord(String code, Instant expiresAt, Instant sentAt) {
            this.code = code;
            this.expiresAt = expiresAt;
            this.sentAt = sentAt;
            this.attempts = 0;
        }
    }

    @Override
    public UserResponse register(RegisterRequest request) {
        String normalizedUsername = request.getUsername().trim();
        String normalizedEmail = request.getEmail().trim().toLowerCase();

        if (Boolean.TRUE.equals(userRepository.existsByUsernameIgnoreCase(normalizedUsername))) {
            throw new DuplicateResourceException("Tên đăng nhập này đã được sử dụng.");
        }

        if (Boolean.TRUE.equals(userRepository.existsByEmailIgnoreCase(normalizedEmail))) {
            throw new DuplicateResourceException("Email này đã được sử dụng bởi tài khoản khác.");
        }

        String fullName = request.getFullName() != null && !request.getFullName().trim().isEmpty()
                ? request.getFullName().trim()
                : null;
        String phone = request.getPhoneNumber() != null && !request.getPhoneNumber().trim().isEmpty()
                ? request.getPhoneNumber().trim()
                : null;

        User user = User.builder()
                .username(normalizedUsername)
                .email(normalizedEmail)
                .password(passwordEncoder.encode(request.getPassword()))
                .fullName(fullName)
                .displayName(fullName != null ? fullName : normalizedUsername)
                .phoneNumber(phone)
                .isAdmin(false)
                .build();

        User savedUser = userRepository.save(user);
        return mapToResponse(savedUser);
    }

    @Override
    public AuthResponse login(LoginRequest request) {
        String identifier = request.getUsernameOrEmail().trim();

        // Giải quyết linh hoạt đăng nhập không phân biệt hoa/thường cho email, vẫn tương thích 100% tài khoản cũ
        User user = userRepository.findByUsername(identifier)
                .or(() -> userRepository.findByEmailIgnoreCase(identifier))
                .or(() -> userRepository.findByUsernameIgnoreCase(identifier))
                .orElse(null);

        String authPrincipal = user != null ? user.getUsername() : identifier;

        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(authPrincipal, request.getPassword()));

        SecurityContextHolder.getContext().setAuthentication(authentication);

        if (user == null) {
            user = userRepository.findByUsername(authPrincipal)
                    .or(() -> userRepository.findByEmailIgnoreCase(identifier))
                    .orElseThrow(() -> new RuntimeException("Thông tin đăng nhập không hợp lệ."));
        }

        String token = tokenProvider.generateToken(authentication);

        return AuthResponse.builder()
                .accessToken(token)
                .tokenType("Bearer")
                .user(mapToResponse(user))
                .build();
    }

    @Override
    public UserResponse getCurrentUser(long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy người dùng với ID: " + userId));
        return mapToResponse(user);
    }

    @Override
    public void sendForgotPasswordOtp(ForgotPasswordRequest request) {
        String normalizedEmail = request.getEmail().trim().toLowerCase();
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy tài khoản nào được đăng ký với email này."));

        OtpRecord existing = otpStore.get(normalizedEmail);
        Instant now = Instant.now();
        if (existing != null && Duration.between(existing.sentAt, now).getSeconds() < OTP_RESEND_COOLDOWN_SECONDS) {
            long waitSec = OTP_RESEND_COOLDOWN_SECONDS - Duration.between(existing.sentAt, now).getSeconds();
            throw new RuntimeException("Vui lòng chờ " + waitSec + " giây trước khi yêu cầu gửi lại mã OTP.");
        }

        String otpCode = String.format("%06d", secureRandom.nextInt(1_000_000));
        otpStore.put(normalizedEmail, new OtpRecord(otpCode, now.plusSeconds(OTP_TTL_SECONDS), now));

        String displayName = user.getFullName() != null && !user.getFullName().isBlank()
                ? user.getFullName()
                : user.getUsername();

        String subject = "[IUH-PROGA] Mã OTP đặt lại mật khẩu";
        String body = "Xin chào " + displayName + ",\n\n"
                + "Bạn vừa yêu cầu đặt lại mật khẩu cho tài khoản IUH-PROGA.\n"
                + "Mã xác thực OTP của bạn là: " + otpCode + "\n\n"
                + "Mã có hiệu lực trong vòng 5 phút. Tuyệt đối không chia sẻ mã này cho bất kỳ ai.\n"
                + "Nếu bạn không thực hiện yêu cầu này, vui lòng bỏ qua email này.";

        dispatchOtpEmail(user.getEmail(), subject, body);
        log.info("Generated password reset OTP for email {}", normalizedEmail);
    }

    @Override
    public void resetPasswordWithOtp(ResetPasswordRequest request) {
        String normalizedEmail = request.getEmail().trim().toLowerCase();
        OtpRecord record = otpStore.get(normalizedEmail);

        if (record == null) {
            throw new RuntimeException("Mã OTP không tồn tại hoặc chưa được gửi. Vui lòng yêu cầu gửi mã OTP mới.");
        }

        if (Instant.now().isAfter(record.expiresAt)) {
            otpStore.remove(normalizedEmail);
            throw new RuntimeException("Mã OTP đã hết hạn (quá 5 phút). Vui lòng gửi lại mã mới.");
        }

        record.attempts++;
        if (record.attempts > MAX_OTP_ATTEMPTS) {
            otpStore.remove(normalizedEmail);
            throw new RuntimeException("Bạn đã nhập sai mã OTP quá 5 lần. Vui lòng yêu cầu mã OTP mới.");
        }

        if (!record.code.equals(request.getOtp().trim())) {
            throw new RuntimeException("Mã OTP không chính xác. Vui lòng kiểm tra lại hộp thư.");
        }

        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy tài khoản gắn với email này."));

        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        userRepository.save(user);
        otpStore.remove(normalizedEmail);
        log.info("Password successfully reset via OTP for user {}", user.getUsername());
    }

    @Override
    public void changePassword(long userId, ChangePasswordRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy tài khoản người dùng."));

        if (!passwordEncoder.matches(request.getCurrentPassword(), user.getPassword())) {
            throw new RuntimeException("Mật khẩu hiện tại không chính xác.");
        }

        if (request.getCurrentPassword().equals(request.getNewPassword())) {
            throw new RuntimeException("Mật khẩu mới phải khác mật khẩu hiện tại.");
        }

        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        userRepository.save(user);
        log.info("Password changed successfully for user {}", user.getUsername());
    }

    private void dispatchOtpEmail(String recipientEmail, String subject, String body) {
        CompletableFuture.runAsync(() -> {
            String escapedJson = String.format(
                    "{\"recipientEmail\":\"%s\",\"subject\":\"%s\",\"body\":\"%s\"}",
                    escapeJson(recipientEmail),
                    escapeJson(subject),
                    escapeJson(body)
            );

            String primaryBase = notificationServiceUrl != null && !notificationServiceUrl.isBlank()
                    ? notificationServiceUrl.replaceAll("/+$", "")
                    : "http://notification-service:8084";

            String[] urlsToTry = new String[] {
                    primaryBase + "/api/v1/notifications/email",
                    "http://localhost:8084/api/v1/notifications/email"
            };

            for (String url : urlsToTry) {
                try {
                    HttpRequest req = HttpRequest.newBuilder()
                            .uri(URI.create(url))
                            .timeout(Duration.ofSeconds(15))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(escapedJson, StandardCharsets.UTF_8))
                            .build();
                    HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                    if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                        log.info("Dispatched OTP email to {} via {}", recipientEmail, url);
                        return;
                    }
                    log.warn("Notification service returned HTTP {} for OTP email via {}", resp.statusCode(), url);
                } catch (Exception e) {
                    log.warn("Could not reach {} for OTP email: {}", url, e.getMessage());
                }
            }
        });
    }

    private String escapeJson(String input) {
        if (input == null) return "";
        return input
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "")
                .replace("\n", "\\n");
    }

    private UserResponse mapToResponse(User user) {
        return UserResponse.builder()
                .id(user.getId())
                .username(user.getUsername())
                .email(user.getEmail())
                .avatarUrl(user.getAvatarUrl())
                .phoneNumber(user.getPhoneNumber())
                .fullName(user.getFullName())
                .displayName(user.getDisplayName())
                .jobTitle(user.getJobTitle())
                .bio(user.getBio())
                .isAdmin(user.getIsAdmin())
                .createdAt(user.getCreatedAt())
                .build();
    }
}
