package com.brunorozendo.oauth2.config;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Runs on every request: if the AUTH_TOKEN cookie holds a valid access token,
 * the caller is authenticated for this request (as a {@link JwtPrincipal}).
 * No cookie, a bad signature, an expired token or a refresh token: the request
 * goes on anonymous, and protected endpoints answer 401.
 */
@Configuration
public class JwtAuthFilterConfig {

    @Bean
    public OncePerRequestFilter jwtAuthFilter(JwtConfig jwtConfig) {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request,
                                            HttpServletResponse response,
                                            FilterChain filterChain)
                    throws ServletException, IOException {

                String token = readCookie(request, JwtConfig.ACCESS_COOKIE_NAME);
                if (token != null) {
                    try {
                        Claims claims = jwtConfig.parse(token, JwtConfig.TYPE_ACCESS);
                        JwtPrincipal principal = new JwtPrincipal(
                                claims.getSubject(),
                                (String) claims.get("email"),
                                (String) claims.get("name"),
                                (String) claims.get("picture"),
                                Boolean.TRUE.equals(claims.get("emailVerified")),
                                claims.getExpiration().getTime());
                        SecurityContextHolder.getContext().setAuthentication(
                                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
                    } catch (JwtException | IllegalArgumentException e) {
                        // Invalid token: stay anonymous.
                    }
                }

                filterChain.doFilter(request, response);
            }
        };
    }

    private static String readCookie(HttpServletRequest request, String name) {
        if (request.getCookies() == null) return null;
        for (Cookie cookie : request.getCookies()) {
            if (name.equals(cookie.getName()) && !cookie.getValue().isBlank()) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
