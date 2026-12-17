package com.proga.auth_service.security;

import io.jsonwebtoken.*;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.util.Date;

@Slf4j
@Component
public class JwtTokenProvider {

    @Value("${jwt.secret:404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970}")
    private String jwtSecret;

    @Value("${jwt.expiration-ms:86400000}")
    private long jwtExpirationInMs;

    private SecretKey getSigningKey() {
        byte[] keyBytes = Decoders.BASE64.decode(jwtSecret);
        return Keys.hmacShaKeyFor(keyBytes);
    }

    public String generateToken(Authentication authentication) {
        CustomUserDetails userPrincipal = (CustomUserDetails) authentication.getPrincipal();
        return generateTokenFromUser(userPrincipal.getId(), userPrincipal.getUsername(), userPrincipal.getIsAdmin());
    }

    public String generateTokenFromUser(long userId, String username, Boolean isAdmin) {
        return generateTokenFromUser(userId, username, isAdmin, null, null);
    }

    public String generateTokenFromUser(long userId, String username, Boolean isAdmin, String sessionId, String platform) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + jwtExpirationInMs);

        JwtBuilder builder = Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("username", username)
                .claim("isAdmin", isAdmin)
                .issuedAt(now)
                .expiration(expiryDate);

        if (sessionId != null && !sessionId.isBlank()) {
            builder.claim("sid", sessionId);
        }
        if (platform != null && !platform.isBlank()) {
            builder.claim("platform", platform);
        }

        return builder
                .signWith(getSigningKey(), Jwts.SIG.HS256)
                .compact();
    }

    public Claims getAllClaimsFromJWT(String token) {
        return Jwts.parser()
                .verifyWith(getSigningKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public long getUserIdFromJWT(String token) {
        return Long.parseLong(getAllClaimsFromJWT(token).getSubject());
    }

    public String getSessionIdFromJWT(String token) {
        Object sid = getAllClaimsFromJWT(token).get("sid");
        return sid != null ? String.valueOf(sid) : null;
    }

    public String getPlatformFromJWT(String token) {
        Object platform = getAllClaimsFromJWT(token).get("platform");
        return platform != null ? String.valueOf(platform) : null;
    }

    public boolean validateToken(String authToken) {
        try {
            Jwts.parser()
                    .verifyWith(getSigningKey())
                    .build()
                    .parseSignedClaims(authToken);
            return true;
        } catch (JwtException | IllegalArgumentException ex) {
            log.error("Invalid JWT token: {}", ex.getMessage());
        }
        return false;
    }
}
