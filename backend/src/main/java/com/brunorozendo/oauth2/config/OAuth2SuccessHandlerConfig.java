package com.brunorozendo.oauth2.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Runs once Spring has finished the OAuth2 part: the code was exchanged and the
 * ID token verified. From here on Keycloak is out of the picture: we issue our
 * own tokens as HttpOnly cookies and send the browser to the dashboard.
 */
@Configuration
public class OAuth2SuccessHandlerConfig {

    private static final Logger logger = LoggerFactory.getLogger(OAuth2SuccessHandlerConfig.class);

    @Bean
    public AuthenticationSuccessHandler oAuth2SuccessHandler(
            JwtConfig jwtConfig,
            @Value("${app.frontend.origin}") String frontendOrigin) {

        return (HttpServletRequest request, HttpServletResponse response,
                Authentication authentication) -> {

            // The claims of Keycloak's ID token + userinfo: sub (a UUID), email,
            // email_verified, name, preferred_username, given_name, family_name.
            // Keycloak sends no "picture" unless you add a mapper for it.
            OAuth2User oauth2User = (OAuth2User) authentication.getPrincipal();
            Map<String, Object> attributes = oauth2User.getAttributes();

            Map<String, Object> userClaims = new LinkedHashMap<>();
            userClaims.put("sub", attributes.get("sub"));
            userClaims.put("email", attributes.getOrDefault("email", "unknown@example.com"));
            userClaims.put("name", attributes.getOrDefault("name",
                    attributes.getOrDefault("preferred_username", "Unknown User")));
            userClaims.put("picture", attributes.getOrDefault("picture", "/assets/default-avatar.svg"));
            userClaims.put("emailVerified", Boolean.TRUE.equals(attributes.get("email_verified")));

            // The HTTP session only held the login state (state, nonce,
            // code_verifier). It has done its job.
            if (request.getSession(false) != null) {
                request.getSession(false).invalidate();
            }

            // Short-lived access token in AUTH_TOKEN, long-lived refresh token in
            // REFRESH_TOKEN (sent only to /api/auth/session/...). Both HttpOnly:
            // JavaScript can't read them.
            response.addCookie(jwtConfig.createAuthCookie(jwtConfig.generateAccessToken(userClaims)));
            response.addCookie(jwtConfig.createRefreshCookie(jwtConfig.generateRefreshToken(userClaims)));

            logger.debug("Login complete for {}", userClaims.get("email"));
            response.sendRedirect(frontendOrigin + "/dashboard.html");
        };
    }
}
