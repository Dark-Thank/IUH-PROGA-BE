package com.proga.auth_service.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Slf4j
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider tokenProvider;
    private final CustomUserDetailsService customUserDetailsService;
    private final ActiveSessionService activeSessionService;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        try {
            String jwt = getJwtFromRequest(request);

            if (StringUtils.hasText(jwt) && tokenProvider.validateToken(jwt)) {
                long userId = tokenProvider.getUserIdFromJWT(jwt);
                String sessionId = tokenProvider.getSessionIdFromJWT(jwt);
                String platform = tokenProvider.getPlatformFromJWT(jwt);

                // Bỏ qua kiểm tra phiên cho các endpoint công khai (login/register/forgot-password)
                String path = request.getRequestURI();
                boolean isPublicAuthPath = path != null && (
                        path.endsWith("/login")
                                || path.endsWith("/register")
                                || path.endsWith("/verify-otp")
                                || path.endsWith("/resend-otp")
                                || path.endsWith("/forgot-password")
                                || path.endsWith("/reset-password")
                );

                if (!isPublicAuthPath && !activeSessionService.isSessionActive(userId, platform, sessionId)) {
                    log.info("Rejected replaced/revoked {} session {} for user {}", platform, sessionId, userId);
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType("application/json;charset=UTF-8");
                    String msg = ActiveSessionService.PLATFORM_MOBILE.equalsIgnoreCase(platform)
                            ? "SESSION_REPLACED: Tài khoản đã được đăng nhập trên một thiết bị di động khác. Phiên làm việc hiện tại đã kết thúc."
                            : "SESSION_REPLACED: Tài khoản đã được đăng nhập trên một trình duyệt Web khác. Phiên làm việc hiện tại đã kết thúc.";
                    String payload = "{\"status\":401,\"message\":\"" + msg + "\",\"data\":null}";
                    response.getOutputStream().write(payload.getBytes(StandardCharsets.UTF_8));
                    return;
                }

                UserDetails userDetails = customUserDetailsService.loadUserById(userId);
                UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                        userDetails, null, userDetails.getAuthorities());
                authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

                SecurityContextHolder.getContext().setAuthentication(authentication);
            }
        } catch (Exception ex) {
            log.error("Could not set user authentication in security context", ex);
        }

        filterChain.doFilter(request, response);
    }

    private String getJwtFromRequest(HttpServletRequest request) {
        String bearerToken = request.getHeader("Authorization");
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7);
        }
        return null;
    }
}
