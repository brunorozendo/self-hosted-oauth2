package com.brunorozendo.oauth2.config;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.Cookie;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The app's own tokens: minting, verifying, and the cookies that carry them.
 *
 * <p>After login the app does not use Keycloak's tokens. It issues two JWTs,
 * HS256-signed with {@code app.jwt.secret}, carrying the same profile claims:
 * <ul>
 *   <li><b>Access token</b> ({@code typ=access}, 1 hour) in the
 *       {@code AUTH_TOKEN} cookie, sent on every API call.</li>
 *   <li><b>Refresh token</b> ({@code typ=refresh}, 30 days) in the
 *       {@code REFRESH_TOKEN} cookie, sent only to {@code /api/auth/session/...}
 *       (its cookie Path), where it buys a new pair.</li>
 * </ul>
 * The {@code typ} claim keeps the two apart: the API rejects a refresh token,
 * and the refresh endpoint rejects an access token.
 */
@Configuration
public class JwtConfig {

    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";

    public static final String ACCESS_COOKIE_NAME = "AUTH_TOKEN";
    public static final String REFRESH_COOKIE_NAME = "REFRESH_TOKEN";
    public static final String REFRESH_COOKIE_PATH = "/api/auth/session";

    private final SecretKey signingKey;
    private final int accessExpirationSeconds;
    private final int refreshExpirationSeconds;

    public JwtConfig(
            @Value("${app.jwt.secret}") String secret,
            @Value("${app.jwt.expiration-seconds}") int accessExpirationSeconds,
            @Value("${app.jwt.refresh-expiration-seconds}") int refreshExpirationSeconds) {
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.accessExpirationSeconds = accessExpirationSeconds;
        this.refreshExpirationSeconds = refreshExpirationSeconds;
    }

    public String generateAccessToken(Map<String, Object> claims) {
        return generate(claims, TYPE_ACCESS, accessExpirationSeconds);
    }

    public String generateRefreshToken(Map<String, Object> claims) {
        return generate(claims, TYPE_REFRESH, refreshExpirationSeconds);
    }

    private String generate(Map<String, Object> baseClaims, String type, int expirationSeconds) {
        Map<String, Object> claims = new LinkedHashMap<>(baseClaims);
        claims.put("typ", type);
        Instant now = Instant.now();
        return Jwts.builder()
                .claims(claims)
                .subject(String.valueOf(baseClaims.get("sub")))
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(expirationSeconds)))
                .signWith(signingKey)
                .compact();
    }

    /** Verifies signature + expiry, and that the token is of the expected type.
     *  Throws {@link JwtException} otherwise. */
    public Claims parse(String token, String expectedType) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        if (!expectedType.equals(claims.get("typ"))) {
            throw new JwtException("expected a " + expectedType + " token, got typ=" + claims.get("typ"));
        }
        return claims;
    }

    public Cookie createAuthCookie(String token) {
        return cookie(ACCESS_COOKIE_NAME, token, "/", accessExpirationSeconds);
    }

    public Cookie createClearAuthCookie() {
        return cookie(ACCESS_COOKIE_NAME, "", "/", 0);
    }

    public Cookie createRefreshCookie(String token) {
        return cookie(REFRESH_COOKIE_NAME, token, REFRESH_COOKIE_PATH, refreshExpirationSeconds);
    }

    public Cookie createClearRefreshCookie() {
        return cookie(REFRESH_COOKIE_NAME, "", REFRESH_COOKIE_PATH, 0);
    }

    /** HttpOnly: invisible to JavaScript. Secure: only sent over HTTPS.
     *  SameSite=Lax: not sent on cross-site subrequests (CSRF protection);
     *  frontend and backend are both under brunorozendo.dev, so same-site. */
    private static Cookie cookie(String name, String value, String path, int maxAgeSeconds) {
        Cookie cookie = new Cookie(name, value);
        cookie.setHttpOnly(true);
        cookie.setSecure(true);
        cookie.setPath(path);
        cookie.setMaxAge(maxAgeSeconds);
        cookie.setAttribute("SameSite", "Lax");
        return cookie;
    }

    public int getExpirationSeconds() {
        return accessExpirationSeconds;
    }
}
