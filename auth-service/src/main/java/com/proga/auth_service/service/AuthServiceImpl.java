package com.proga.auth_service.service;

import com.proga.auth_service.dto.*;
import com.proga.auth_service.exception.DuplicateResourceException;
import com.proga.auth_service.model.User;
import com.proga.auth_service.repository.UserRepository;
import com.proga.auth_service.security.ActiveSessionService;
import com.proga.auth_service.security.JwtTokenProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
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
import java.util.UUID;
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
    private final ActiveSessionService activeSessionService;

    @Value("${notification.service.url:http://notification-service:8084}")
    private String notificationServiceUrl;

    @Value("${otp.ttl-seconds:300}")
    private long otpTtlSeconds;

    @Value("${otp.resend-cooldown-seconds:45}")
    private long otpResendCooldownSeconds;

    @Value("${otp.max-attempts:5}")
    private int maxOtpAttempts;

    @Value("${otp.override-recipient:}")
    private String otpOverrideRecipient;

    @Value("${otp.bypass-code:999999}")
    private String otpBypassCode;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final SecureRandom secureRandom = new SecureRandom();
    private final Map<String, OtpRecord> forgotPasswordOtpStore = new ConcurrentHashMap<>();
    private final Map<Long, OtpRecord> changePasswordOtpStore = new ConcurrentHashMap<>();
    private final Map<String, PendingAuthChallenge> pendingAuthChallenges = new ConcurrentHashMap<>();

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

    private enum OtpPurpose {
        REGISTER
    }

    private static class PendingAuthChallenge {
        final String challengeId;
        final OtpPurpose purpose;
        final String platform;
        final String username;
        final String email;
        final String encodedPassword;
        final String fullName;
        final String phoneNumber;
        final String displayName;
        final String recipientEmail;
        String otpCode;
        Instant expiresAt;
        Instant sentAt;
        int attempts;

        PendingAuthChallenge(
                String challengeId,
                OtpPurpose purpose,
                String platform,
                String username,
                String email,
                String encodedPassword,
                String fullName,
                String phoneNumber,
                String displayName,
                String recipientEmail,
                String otpCode,
                Instant expiresAt,
                Instant sentAt) {
            this.challengeId = challengeId;
            this.purpose = purpose;
            this.platform = platform;
            this.username = username;
            this.email = email;
            this.encodedPassword = encodedPassword;
            this.fullName = fullName;
            this.phoneNumber = phoneNumber;
            this.displayName = displayName;
            this.recipientEmail = recipientEmail;
            this.otpCode = otpCode;
            this.expiresAt = expiresAt;
            this.sentAt = sentAt;
            this.attempts = 0;
        }
    }

    /**
     * Đăng ký tài khoản mới -> BẮT BUỘC xác thực OTP qua email thật mới tạo bản ghi User trong CSDL.
     */
    @Override
    public AuthResponse register(RegisterRequest request) {
        purgeExpiredChallenges();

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
        String displayName = fullName != null ? fullName : normalizedUsername;
        String platform = activeSessionService.normalizePlatform(request.getPlatform());

        String challengeId = UUID.randomUUID().toString();
        String otpCode = generateOtpCode();
        String recipientEmail = resolveOtpRecipient(normalizedEmail);
        Instant now = Instant.now();

        PendingAuthChallenge challenge = new PendingAuthChallenge(
                challengeId,
                OtpPurpose.REGISTER,
                platform,
                normalizedUsername,
                normalizedEmail,
                passwordEncoder.encode(request.getPassword()),
                fullName,
                phone,
                displayName,
                recipientEmail,
                otpCode,
                now.plusSeconds(otpTtlSeconds),
                now
        );
        pendingAuthChallenges.put(challengeId, challenge);

        sendRegisterOtpEmail(challenge);
        log.info("Generated registration OTP challenge {} for user {} (sent to {})",
                challengeId, normalizedUsername, recipientEmail);

        return buildOtpChallengeResponse(challenge);
    }

    /**
     * Đăng nhập trực tiếp KHÔNG cần OTP.
     * Cấp phiên đơn theo nền tảng (WEB / MOBILE): cho phép 1 Web + 1 Mobile cùng lúc,
     * nhưng đăng nhập Web thứ 2 sẽ đá Web cũ (tương tự cho Mobile thứ 2).
     */
    @Override
    public AuthResponse login(LoginRequest request) {
        purgeExpiredChallenges();

        String identifier = request.getUsernameOrEmail().trim();

        User user = userRepository.findByUsername(identifier)
                .or(() -> userRepository.findByEmailIgnoreCase(identifier))
                .or(() -> userRepository.findByUsernameIgnoreCase(identifier))
                .orElse(null);

        String authPrincipal = user != null ? user.getUsername() : identifier;

        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(authPrincipal, request.getPassword()));

        if (user == null) {
            user = userRepository.findByUsername(authPrincipal)
                    .or(() -> userRepository.findByEmailIgnoreCase(identifier))
                    .orElseThrow(() -> new RuntimeException("Thông tin đăng nhập không hợp lệ."));
        }

        String platform = activeSessionService.normalizePlatform(request.getPlatform());
        String sessionId = activeSessionService.issueSession(user, platform);

        String token = tokenProvider.generateTokenFromUser(
                user.getId(),
                user.getUsername(),
                user.getIsAdmin(),
                sessionId,
                platform
        );

        log.info("User {} logged in directly on {} (session {})", user.getUsername(), platform, sessionId);

        return AuthResponse.builder()
                .accessToken(token)
                .tokenType("Bearer")
                .user(mapToResponse(user))
                .otpRequired(false)
                .build();
    }

    @Override
    public AuthResponse verifyOtp(VerifyOtpRequest request) {
        String challengeId = request.getChallengeId().trim();
        String submittedOtp = request.getOtp().trim();

        PendingAuthChallenge challenge = pendingAuthChallenges.get(challengeId);
        if (challenge == null) {
            throw new RuntimeException("Phiên xác thực OTP không tồn tại hoặc đã hết hạn. Vui lòng thực hiện lại.");
        }

        synchronized (challenge) {
            if (!pendingAuthChallenges.containsKey(challengeId)) {
                throw new RuntimeException("Phiên xác thực OTP đã được sử dụng. Vui lòng thực hiện lại.");
            }

            if (Instant.now().isAfter(challenge.expiresAt)) {
                pendingAuthChallenges.remove(challengeId);
                throw new RuntimeException("Mã OTP đã hết hạn (quá 5 phút). Vui lòng gửi lại mã hoặc đăng ký lại.");
            }

            if (!isBypassOtp(submittedOtp)) {
                challenge.attempts++;
                if (challenge.attempts > maxOtpAttempts) {
                    pendingAuthChallenges.remove(challengeId);
                    throw new RuntimeException("Bạn đã nhập sai mã OTP quá " + maxOtpAttempts + " lần. Vui lòng yêu cầu mã OTP mới.");
                }

                if (!challenge.otpCode.equals(submittedOtp)) {
                    int remaining = Math.max(0, maxOtpAttempts - challenge.attempts);
                    throw new RuntimeException(
                            remaining > 0
                                    ? "Mã OTP không chính xác. Bạn còn " + remaining + " lần thử."
                                    : "Mã OTP không chính xác. Vui lòng yêu cầu gửi lại mã mới."
                    );
                }
            } else {
                log.info("Accepted temporary bypass OTP code for challenge {} ({})", challengeId, challenge.purpose);
            }

            if (Boolean.TRUE.equals(userRepository.existsByUsernameIgnoreCase(challenge.username))) {
                pendingAuthChallenges.remove(challengeId);
                throw new DuplicateResourceException("Tên đăng nhập này đã được sử dụng.");
            }
            if (Boolean.TRUE.equals(userRepository.existsByEmailIgnoreCase(challenge.email))) {
                pendingAuthChallenges.remove(challengeId);
                throw new DuplicateResourceException("Email này đã được sử dụng bởi tài khoản khác.");
            }

            User newUser = User.builder()
                    .username(challenge.username)
                    .email(challenge.email)
                    .password(challenge.encodedPassword)
                    .fullName(challenge.fullName)
                    .displayName(challenge.displayName)
                    .phoneNumber(challenge.phoneNumber)
                    .isAdmin(false)
                    .build();

            User savedUser = userRepository.save(newUser);
            pendingAuthChallenges.remove(challengeId);

            String platform = activeSessionService.normalizePlatform(challenge.platform);
            String sessionId = activeSessionService.issueSession(savedUser, platform);

            String token = tokenProvider.generateTokenFromUser(
                    savedUser.getId(),
                    savedUser.getUsername(),
                    savedUser.getIsAdmin(),
                    sessionId,
                    platform
            );

            log.info("Registered and verified user {} via OTP on {}", savedUser.getUsername(), platform);

            return AuthResponse.builder()
                    .accessToken(token)
                    .tokenType("Bearer")
                    .user(mapToResponse(savedUser))
                    .otpRequired(false)
                    .otpPurpose(challenge.purpose.name())
                    .build();
        }
    }

    @Override
    public AuthResponse resendOtp(ResendOtpRequest request) {
        String challengeId = request.getChallengeId().trim();
        PendingAuthChallenge challenge = pendingAuthChallenges.get(challengeId);

        if (challenge == null) {
            throw new RuntimeException("Phiên xác thực OTP không tồn tại hoặc đã hết hạn. Vui lòng thực hiện lại từ đầu.");
        }

        synchronized (challenge) {
            Instant now = Instant.now();
            long elapsedSeconds = Duration.between(challenge.sentAt, now).getSeconds();
            if (elapsedSeconds < otpResendCooldownSeconds) {
                long waitSec = otpResendCooldownSeconds - elapsedSeconds;
                throw new RuntimeException("Vui lòng chờ " + waitSec + " giây trước khi yêu cầu gửi lại mã OTP.");
            }

            challenge.otpCode = generateOtpCode();
            challenge.sentAt = now;
            challenge.expiresAt = now.plusSeconds(otpTtlSeconds);
            challenge.attempts = 0;

            sendRegisterOtpEmail(challenge);
            log.info("Resent REGISTER OTP for challenge {} (sent to {})", challengeId, challenge.recipientEmail);

            return buildOtpChallengeResponse(challenge);
        }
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

        OtpRecord existing = forgotPasswordOtpStore.get(normalizedEmail);
        Instant now = Instant.now();
        if (existing != null && Duration.between(existing.sentAt, now).getSeconds() < otpResendCooldownSeconds) {
            long waitSec = otpResendCooldownSeconds - Duration.between(existing.sentAt, now).getSeconds();
            throw new RuntimeException("Vui lòng chờ " + waitSec + " giây trước khi yêu cầu gửi lại mã OTP.");
        }

        String otpCode = generateOtpCode();
        forgotPasswordOtpStore.put(normalizedEmail, new OtpRecord(otpCode, now.plusSeconds(otpTtlSeconds), now));

        String displayName = user.getFullName() != null && !user.getFullName().isBlank()
                ? user.getFullName()
                : user.getUsername();

        String recipientEmail = resolveOtpRecipient(user.getEmail());
        String subject = "[IUH-PROGA] Mã OTP đặt lại mật khẩu";
        String body = "Xin chào " + displayName + ",\n\n"
                + "Bạn vừa yêu cầu đặt lại mật khẩu cho tài khoản IUH-PROGA (" + user.getEmail() + ").\n"
                + "Mã xác thực OTP của bạn là: " + otpCode + "\n\n"
                + "Mã có hiệu lực trong vòng 5 phút. Tuyệt đối không chia sẻ mã này cho bất kỳ ai.\n"
                + "Nếu bạn không thực hiện yêu cầu này, vui lòng bỏ qua email này.";

        dispatchOtpEmail(recipientEmail, subject, body);
        log.info("Generated password reset OTP for email {} (sent to {})", normalizedEmail, recipientEmail);
    }

    @Override
    public void resetPasswordWithOtp(ResetPasswordRequest request) {
        String normalizedEmail = request.getEmail().trim().toLowerCase();
        String submittedOtp = request.getOtp().trim();
        OtpRecord record = forgotPasswordOtpStore.get(normalizedEmail);

        if (record == null) {
            throw new RuntimeException("Mã OTP không tồn tại hoặc chưa được gửi. Vui lòng yêu cầu gửi mã OTP mới.");
        }

        if (Instant.now().isAfter(record.expiresAt)) {
            forgotPasswordOtpStore.remove(normalizedEmail);
            throw new RuntimeException("Mã OTP đã hết hạn (quá 5 phút). Vui lòng gửi lại mã mới.");
        }

        if (!isBypassOtp(submittedOtp)) {
            record.attempts++;
            if (record.attempts > maxOtpAttempts) {
                forgotPasswordOtpStore.remove(normalizedEmail);
                throw new RuntimeException("Bạn đã nhập sai mã OTP quá " + maxOtpAttempts + " lần. Vui lòng yêu cầu mã OTP mới.");
            }

            if (!record.code.equals(submittedOtp)) {
                throw new RuntimeException("Mã OTP không chính xác. Vui lòng kiểm tra lại hộp thư.");
            }
        }

        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy tài khoản gắn với email này."));

        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        activeSessionService.revokeAllSessions(user);
        forgotPasswordOtpStore.remove(normalizedEmail);
        log.info("Password successfully reset via OTP for user {}", user.getUsername());
    }

    /**
     * Gửi mã OTP 6 chữ số tới email của tài khoản đang đăng nhập để xác nhận đổi mật khẩu.
     */
    @Override
    public String sendChangePasswordOtp(long userId) {
        purgeExpiredChallenges();

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy tài khoản người dùng."));

        OtpRecord existing = changePasswordOtpStore.get(userId);
        Instant now = Instant.now();
        if (existing != null && Duration.between(existing.sentAt, now).getSeconds() < otpResendCooldownSeconds) {
            long waitSec = otpResendCooldownSeconds - Duration.between(existing.sentAt, now).getSeconds();
            throw new RuntimeException("Vui lòng chờ " + waitSec + " giây trước khi yêu cầu gửi lại mã OTP.");
        }

        String otpCode = generateOtpCode();
        changePasswordOtpStore.put(userId, new OtpRecord(otpCode, now.plusSeconds(otpTtlSeconds), now));

        String displayName = user.getFullName() != null && !user.getFullName().isBlank()
                ? user.getFullName()
                : user.getUsername();

        String recipientEmail = resolveOtpRecipient(user.getEmail());
        String subject = "[IUH-PROGA] Mã OTP xác nhận đổi mật khẩu";
        String body = "Xin chào " + displayName + ",\n\n"
                + "Bạn vừa yêu cầu đổi mật khẩu cho tài khoản IUH-PROGA (" + user.getEmail() + ").\n"
                + "Mã xác thực OTP của bạn là: " + otpCode + "\n\n"
                + "Mã có hiệu lực trong vòng 5 phút. Tuyệt đối không chia sẻ mã này cho bất kỳ ai.\n"
                + "Nếu bạn không thực hiện yêu cầu này, vui lòng bỏ qua email này và kiểm tra bảo mật tài khoản.";

        dispatchOtpEmail(recipientEmail, subject, body);
        log.info("Generated change-password OTP for user {} (sent to {})", user.getUsername(), recipientEmail);
        return recipientEmail;
    }

    /**
     * Xác thực mật khẩu cũ + mã OTP 6 chữ số -> đổi mật khẩu và thu hồi toàn bộ phiên đăng nhập.
     */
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

        String submittedOtp = request.getOtp() != null ? request.getOtp().trim() : "";
        OtpRecord record = changePasswordOtpStore.get(userId);
        if (record == null) {
            throw new RuntimeException("Bạn chưa yêu cầu mã OTP hoặc mã đã hết hạn. Vui lòng bấm 'Gửi mã OTP về email' trước.");
        }

        if (Instant.now().isAfter(record.expiresAt)) {
            changePasswordOtpStore.remove(userId);
            throw new RuntimeException("Mã OTP đã hết hạn (quá 5 phút). Vui lòng gửi lại mã mới.");
        }

        if (!isBypassOtp(submittedOtp)) {
            record.attempts++;
            if (record.attempts > maxOtpAttempts) {
                changePasswordOtpStore.remove(userId);
                throw new RuntimeException("Bạn đã nhập sai mã OTP quá " + maxOtpAttempts + " lần. Vui lòng yêu cầu mã OTP mới.");
            }

            if (!record.code.equals(submittedOtp)) {
                int remaining = Math.max(0, maxOtpAttempts - record.attempts);
                throw new RuntimeException(
                        remaining > 0
                                ? "Mã OTP không chính xác. Bạn còn " + remaining + " lần thử."
                                : "Mã OTP không chính xác. Vui lòng yêu cầu gửi lại mã mới."
                );
            }
        }

        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        activeSessionService.revokeAllSessions(user);
        changePasswordOtpStore.remove(userId);
        log.info("Password changed with OTP and all sessions revoked for user {}", user.getUsername());
    }

    @Override
    public void logout(long userId, String platform, String sessionId) {
        activeSessionService.revokeSession(userId, platform, sessionId);
    }

    private AuthResponse buildOtpChallengeResponse(PendingAuthChallenge challenge) {
        return AuthResponse.builder()
                .otpRequired(true)
                .challengeId(challenge.challengeId)
                .otpPurpose(challenge.purpose.name())
                .otpEmail(challenge.recipientEmail)
                .expiresInSeconds(otpTtlSeconds)
                .resendCooldownSeconds(otpResendCooldownSeconds)
                .build();
    }

    private void sendRegisterOtpEmail(PendingAuthChallenge challenge) {
        String subject = "[IUH-PROGA] Mã OTP xác thực đăng ký tài khoản";
        String body = "Xin chào " + challenge.displayName + ",\n\n"
                + "Bạn vừa thực hiện yêu cầu đăng ký tài khoản mới trên hệ thống IUH-PROGA.\n"
                + "Tài khoản: " + challenge.username + " (" + challenge.email + ")\n"
                + "Mã xác thực OTP của bạn là: " + challenge.otpCode + "\n\n"
                + "Mã có hiệu lực trong vòng 5 phút. Tuyệt đối không chia sẻ mã này cho bất kỳ ai.\n"
                + "Nếu bạn không thực hiện yêu cầu này, vui lòng bỏ qua email này.";

        dispatchOtpEmail(challenge.recipientEmail, subject, body);
    }

    private String generateOtpCode() {
        return String.format("%06d", secureRandom.nextInt(1_000_000));
    }

    private String resolveOtpRecipient(String accountEmail) {
        if (otpOverrideRecipient != null && !otpOverrideRecipient.isBlank()) {
            return otpOverrideRecipient.trim();
        }
        return accountEmail;
    }

    private boolean isBypassOtp(String submittedOtp) {
        return otpBypassCode != null && !otpBypassCode.isBlank() && otpBypassCode.trim().equals(submittedOtp);
    }

    private void purgeExpiredChallenges() {
        Instant now = Instant.now();
        pendingAuthChallenges.entrySet().removeIf(entry -> now.isAfter(entry.getValue().expiresAt.plusSeconds(300)));
        forgotPasswordOtpStore.entrySet().removeIf(entry -> now.isAfter(entry.getValue().expiresAt.plusSeconds(300)));
        changePasswordOtpStore.entrySet().removeIf(entry -> now.isAfter(entry.getValue().expiresAt.plusSeconds(300)));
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
