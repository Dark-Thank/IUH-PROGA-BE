package com.proga.auth_service.security;

import com.proga.auth_service.model.User;
import com.proga.auth_service.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Quản lý phiên đăng nhập đơn theo từng nền tảng (WEB / MOBILE):
 * - Cho phép đồng thời 1 phiên WEB + 1 phiên MOBILE trên cùng tài khoản.
 * - Khi đăng nhập phiên WEB thứ 2 -> tự động vô hiệu hóa phiên WEB cũ.
 * - Khi đăng nhập phiên MOBILE thứ 2 -> tự động vô hiệu hóa phiên MOBILE cũ.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ActiveSessionService {

    public static final String PLATFORM_WEB = "WEB";
    public static final String PLATFORM_MOBILE = "MOBILE";
    private static final String EMPTY_SENTINEL = "__NONE__";

    private final UserRepository userRepository;
    private final Map<String, String> sessionCache = new ConcurrentHashMap<>();

    public String normalizePlatform(String platform) {
        if (platform != null && PLATFORM_MOBILE.equalsIgnoreCase(platform.trim())) {
            return PLATFORM_MOBILE;
        }
        return PLATFORM_WEB;
    }

    public String issueSession(User user, String platform) {
        String normPlatform = normalizePlatform(platform);
        String newSessionId = UUID.randomUUID().toString();

        if (PLATFORM_MOBILE.equals(normPlatform)) {
            user.setActiveMobileSessionId(newSessionId);
        } else {
            user.setActiveWebSessionId(newSessionId);
        }

        userRepository.save(user);
        sessionCache.put(cacheKey(user.getId(), normPlatform), newSessionId);
        log.info("Issued new {} session {} for user {}", normPlatform, newSessionId, user.getUsername());
        return newSessionId;
    }

    public boolean isSessionActive(long userId, String platform, String sessionId) {
        // Hỗ trợ token cũ phát hành trước khi nâng cấp không có claim sid/platform
        if (sessionId == null || sessionId.isBlank() || platform == null || platform.isBlank()) {
            return true;
        }

        String normPlatform = normalizePlatform(platform);
        String key = cacheKey(userId, normPlatform);
        String activeId = sessionCache.get(key);

        if (activeId == null) {
            Optional<User> userOpt = userRepository.findById(userId);
            if (userOpt.isEmpty()) {
                return false;
            }
            User user = userOpt.get();
            String dbSid = PLATFORM_MOBILE.equals(normPlatform)
                    ? user.getActiveMobileSessionId()
                    : user.getActiveWebSessionId();
            activeId = (dbSid != null && !dbSid.isBlank()) ? dbSid : EMPTY_SENTINEL;
            sessionCache.put(key, activeId);
        }

        if (EMPTY_SENTINEL.equals(activeId)) {
            return false;
        }

        return activeId.equals(sessionId);
    }

    public void revokeSession(long userId, String platform, String sessionId) {
        if (platform == null || platform.isBlank()) {
            return;
        }
        String normPlatform = normalizePlatform(platform);
        String key = cacheKey(userId, normPlatform);

        userRepository.findById(userId).ifPresent(user -> {
            String currentSid = PLATFORM_MOBILE.equals(normPlatform)
                    ? user.getActiveMobileSessionId()
                    : user.getActiveWebSessionId();

            // Chỉ xóa phiên nếu khớp đúng sid (tránh phiên cũ bị đá xóa nhầm phiên mới)
            if (sessionId == null || sessionId.equals(currentSid)) {
                if (PLATFORM_MOBILE.equals(normPlatform)) {
                    user.setActiveMobileSessionId(null);
                } else {
                    user.setActiveWebSessionId(null);
                }
                userRepository.save(user);
                sessionCache.put(key, EMPTY_SENTINEL);
                log.info("Revoked {} session for user {}", normPlatform, user.getUsername());
            }
        });
    }

    public void revokeAllSessions(User user) {
        user.setActiveWebSessionId(null);
        user.setActiveMobileSessionId(null);
        userRepository.save(user);
        sessionCache.put(cacheKey(user.getId(), PLATFORM_WEB), EMPTY_SENTINEL);
        sessionCache.put(cacheKey(user.getId(), PLATFORM_MOBILE), EMPTY_SENTINEL);
        log.info("Revoked all WEB & MOBILE sessions for user {}", user.getUsername());
    }

    private String cacheKey(long userId, String platform) {
        return userId + ":" + platform;
    }
}
