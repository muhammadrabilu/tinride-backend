package com.tinride.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.tinride.common.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stateless bearer-token security. /auth/* (except logout) and the API docs are open; everything else needs an
 * access token whose session is still on.
 */
@Configuration
public class SecurityConfig {

    private static final String[] OPEN = {
            "/auth/login", "/auth/register", "/auth/validate-otp", "/auth/refresh",
            "/doc", "/media/**", "/v3/api-docs/**", "/swagger-ui/**", "/error",
    };
    private static final String REPLACED_ERROR = "session_replaced";

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    SecretKey jwtKey(AuthProperties properties) {
        return new SecretKeySpec(properties.jwtSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey jwtKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(jwtKey));
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey jwtKey, AuthSessionRepository sessions, Clock clock) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtKey).macAlgorithm(MacAlgorithm.HS256).build();
        // Expiry against the app's clock, the same one that stamps the tokens
        JwtTimestampValidator expiry = new JwtTimestampValidator();
        expiry.setClock(clock);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                expiry, new JwtIssuerValidator(TokenService.ISSUER), sessionIsOn(sessions, clock)));
        return decoder;
    }

    /** A token stops working as soon as its session ends (logout, or a login on another device). */
    private static OAuth2TokenValidator<Jwt> sessionIsOn(AuthSessionRepository sessions, Clock clock) {
        return jwt -> {
            String sid = jwt.getClaimAsString(TokenService.SESSION_CLAIM);
            AuthSession session;
            try {
                session = sid == null ? null : sessions.findById(UUID.fromString(sid)).orElse(null);
            } catch (IllegalArgumentException e) {
                session = null;
            }
            if (session != null && session.getEndReason() == SessionEndReason.REPLACED) {
                return OAuth2TokenValidatorResult.failure(new OAuth2Error(REPLACED_ERROR, SessionReplacedException.MESSAGE, null));
            }
            if (session == null || !session.isActive(clock.instant())) {
                return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Session ended", null));
            }
            return OAuth2TokenValidatorResult.success();
        };
    }

    /**
     * The open endpoints ignore any Authorization header: an expired token sent along with a refresh (or a login)
     * mustn't stop it.
     */
    @Bean
    BearerTokenResolver bearerTokenResolver() {
        DefaultBearerTokenResolver resolver = new DefaultBearerTokenResolver();
        return request -> {
            String path = request.getRequestURI().substring(request.getContextPath().length());
            for (String open : OPEN) {
                if (open.endsWith("/**") ? path.startsWith(open.substring(0, open.length() - 3)) : path.equals(open)) {
                    return null;
                }
            }
            return resolver.resolve(request);
        };
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JsonMapper json) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(OPEN).permitAll()
                        // By the role in the token (set at login): each app's own part of the API
                        .requestMatchers("/driver/**").hasRole("DRIVER")
                        .requestMatchers("/rides/**").hasRole("PASSENGER")
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(rolesFromToken()))
                        .authenticationEntryPoint((request, response, e) -> {
                            if (replaced(e)) {
                                response.setHeader(SessionReplacedException.HEADER, "1");
                                write(json, response, 401, SessionReplacedException.MESSAGE);
                            } else {
                                write(json, response, 401, "Your session has ended. Log in again to continue.");
                            }
                        })
                        .accessDeniedHandler((request, response, e) ->
                                write(json, response, 403, "This isn't available for your account.")))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, e) ->
                                write(json, response, 401, "Log in to continue."))
                        .accessDeniedHandler((request, response, e) ->
                                write(json, response, 403, "This isn't available for your account.")));
        return http.build();
    }

    /** The token's "role" claim (PASSENGER, DRIVER, PARK, ADMIN) as ROLE_… authorities. */
    private static JwtAuthenticationConverter rolesFromToken() {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName(TokenService.ROLE_CLAIM);
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }

    private static boolean replaced(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof JwtValidationException v
                    && v.getErrors().stream().anyMatch(err -> REPLACED_ERROR.equals(err.getErrorCode()))) {
                return true;
            }
        }
        return false;
    }

    private static void write(JsonMapper json, HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(json.writeValueAsString(ApiResponse.error(status, message)));
    }
}
