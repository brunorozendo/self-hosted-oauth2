package com.brunorozendo.oauth2.controller;

import com.brunorozendo.oauth2.config.JwtConfig;
import com.brunorozendo.oauth2.config.JwtPrincipal;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The API the frontend calls: who am I, renew my session, log me out.
 */
@RestController
@RequestMapping("/api/auth")
public class OAuth2Controller {

    private static final Logger logger = LoggerFactory.getLogger(OAuth2Controller.class);

    private final JwtConfig jwtConfig;

    public OAuth2Controller(JwtConfig jwtConfig) {
        this.jwtConfig = jwtConfig;
    }

    @GetMapping("/user")
    public ResponseEntity<?> getCurrentUser(Authentication authentication) {
        JwtPrincipal principal = (JwtPrincipal) authentication.getPrincipal();

        Map<String, Object> response = Map.of(
                "sub", principal.getSub(),
                "email", principal.getEmail(),
                "name", principal.getName(),
                "picture", principal.getPicture(),
                "emailVerified", principal.isEmailVerified(),
                "expiresAt", principal.getExpiresAtEpochMilli());

        logger.debug("User info returned for: {}", principal.getEmail());
        return ResponseEntity.ok(response);
    }

    /**
     * Web session refresh. The browser sends the REFRESH_TOKEN cookie (its
     * path limits it to this endpoint); we verify it, then issue a new access
     * token AND a new refresh token (rotation), both as cookies. JavaScript
     * only learns the new expiry time, never a token.
     *
     * <p>Works even after the access token expired — that is the point.
     */
    @PostMapping("/session/refresh")
    public ResponseEntity<?> refreshSession(HttpServletRequest request, HttpServletResponse response) {
        String refreshToken = readCookie(request, JwtConfig.REFRESH_COOKIE_NAME);
        if (refreshToken == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "no_refresh_token"));
        }

        Claims claims;
        try {
            claims = jwtConfig.parse(refreshToken, JwtConfig.TYPE_REFRESH);
        } catch (JwtException | IllegalArgumentException e) {
            logger.info("session/refresh: bad refresh token: {}", e.getMessage());
            response.addCookie(jwtConfig.createClearRefreshCookie());
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "invalid_refresh_token"));
        }

        Map<String, Object> userClaims = new LinkedHashMap<>();
        userClaims.put("sub", claims.getSubject());
        userClaims.put("email", claims.get("email"));
        userClaims.put("name", claims.get("name"));
        userClaims.put("picture", claims.get("picture"));
        userClaims.put("emailVerified", Boolean.TRUE.equals(claims.get("emailVerified")));

        response.addCookie(jwtConfig.createAuthCookie(jwtConfig.generateAccessToken(userClaims)));
        response.addCookie(jwtConfig.createRefreshCookie(jwtConfig.generateRefreshToken(userClaims)));

        long expiresAt = Instant.now().plusSeconds(jwtConfig.getExpirationSeconds()).toEpochMilli();
        logger.debug("Web session refreshed for: {}", userClaims.get("email"));
        return ResponseEntity.ok(Map.of("expiresAt", expiresAt));
    }

    /** Clears both cookies. Open to everyone (see SecurityConfig): it must
     *  work even when the access token already expired, or the refresh
     *  cookie would outlive the "logged out" user. */
    @PostMapping("/logout")
    public ResponseEntity<?> logout(HttpServletResponse response) {
        response.addCookie(jwtConfig.createClearAuthCookie());
        response.addCookie(jwtConfig.createClearRefreshCookie());
        logger.debug("User logged out, auth cookies cleared");

        return ResponseEntity.ok(Map.of("message", "Logged out successfully"));
    }

    private static String readCookie(HttpServletRequest request, String name) {
        if (request.getCookies() == null) return null;
        for (Cookie cookie : request.getCookies()) {
            if (name.equals(cookie.getName()) && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
