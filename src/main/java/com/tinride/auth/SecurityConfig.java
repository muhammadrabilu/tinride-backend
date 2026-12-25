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
 * Stateless bearer-token security. /auth/* (except logout) and the API docs are open; everything else needs a valid
 * access token, checked by its signature and expiry alone (TokenService).
 */
@Configuration
public class SecurityConfig {

    private static final String[] OPEN = {
            "/auth/login", "/auth/register", "/auth/validate-otp", "/auth/refresh",
            // The web page for deleting an account without the app (Google Play asks for one)
            "/delete-account", "/account/delete", "/account/delete/code",
            "/doc", "/media/**", "/files/**", "/v3/api-docs/**", "/swagger-ui/**", "/error",
    };

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** Access tokens: signature, expiry, issuer and type only. No database lookup: the tokens are stateless. */
    @Bean
    JwtDecoder jwtDecoder(TokenKeys keys, Clock clock) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(keys.accessKey()).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(TokenService.validators(TokenService.ACCESS, clock));
        return decoder;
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
                        // An expired access token: the app refreshes it and retries, the person never sees this
                        .authenticationEntryPoint((request, response, e) ->
                                write(json, response, 401, "Your session has ended. Log in again to continue."))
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

    private static void write(JsonMapper json, HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(json.writeValueAsString(ApiResponse.error(status, message)));
    }
}
