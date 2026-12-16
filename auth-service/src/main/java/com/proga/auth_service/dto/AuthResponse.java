package com.proga.auth_service.dto;

import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AuthResponse {
    private String accessToken;
    private String tokenType;
    private UserResponse user;
    private Boolean otpRequired;
    private String challengeId;
    private String otpPurpose;
    private String otpEmail;
    private Long expiresInSeconds;
    private Long resendCooldownSeconds;
}
