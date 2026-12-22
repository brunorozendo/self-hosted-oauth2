package com.brunorozendo.oauth2.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.util.List;

/**
 * Who may call what, and how the OAuth2 login is wired.
 *
 * <p>{@code oauth2Login()} gives us two endpoints for free:
 * <ul>
 *   <li>{@code GET /oauth2/authorization/keycloak}: creates state, nonce and the
 *       PKCE code_verifier, keeps them in the HTTP session, and redirects the
 *       browser to Keycloak. (Spring Security 7 adds PKCE by default, even for
 *       confidential clients like this one.)</li>
 *   <li>{@code GET /login/oauth2/code/keycloak}: Keycloak sends the browser back
 *       here with {@code ?code&state}. Spring checks the state, sends code +
 *       code_verifier + client_secret to Keycloak's token endpoint, verifies the
 *       ID token, then calls our {@link OAuth2SuccessHandlerConfig success handler}.</li>
 * </ul>
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Value("${app.frontend.origin}")
    private String frontendOrigin;

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http,
                                           AuthenticationSuccessHandler oAuth2SuccessHandler,
                                           OncePerRequestFilter jwtAuthFilter) throws Exception {
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                // Our cookies are SameSite=Lax and the API only accepts JSON
                // fetches from the allowed origin (CORS), so no CSRF token here.
                .csrf(csrf -> csrf.disable())
                // The session only lives during the login dance (it holds state,
                // nonce and code_verifier). After login we use our own JWT cookie.
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                // Who-is-logged-in lives only for the current request, never in
                // the HTTP session. Without this, Spring would save the user our
                // JWT filter found into a session, and that JSESSIONID alone would
                // keep you logged in after logout deleted the JWT cookies.
                .securityContext(context -> context
                        .securityContextRepository(new RequestAttributeSecurityContextRepository()))
                .authorizeHttpRequests(auth -> auth
                        // Needs a valid access token (AUTH_TOKEN cookie).
                        .requestMatchers("/api/auth/user").authenticated()
                        // /api/auth/session/refresh checks the REFRESH_TOKEN cookie
                        // itself; /api/auth/logout must work with an expired access
                        // token; the login endpoints are public by nature.
                        .anyRequest().permitAll())
                // API calls without a valid token get 401 (not a redirect to a login page).
                .exceptionHandling(e -> e
                        .defaultAuthenticationEntryPointFor(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                                request -> request.getRequestURI().startsWith("/api/")))
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)
                .oauth2Login(oauth2 -> oauth2
                        .successHandler(oAuth2SuccessHandler)
                        .failureHandler((request, response, exception) ->
                                response.sendRedirect(frontendOrigin + "/?error=auth_failed")));
        return http.build();
    }

    /** The frontend lives on another origin (local.frontend…:8631), so the
     *  browser asks permission (CORS) before sending our cookies to the API. */
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(List.of(frontendOrigin));
        config.setAllowedMethods(List.of("GET", "POST", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);  // lets fetch(..., {credentials: 'include'}) send cookies

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
