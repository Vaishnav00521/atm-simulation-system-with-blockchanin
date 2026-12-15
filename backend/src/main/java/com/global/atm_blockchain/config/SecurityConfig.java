package com.global.atm_blockchain.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.global.atm_blockchain.common.Problems;
import com.global.atm_blockchain.config.properties.AppProperties;
import com.global.atm_blockchain.config.properties.IntegrationProperties;
import com.global.atm_blockchain.integration.ServiceAuthFilter;
import org.springframework.http.HttpStatus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final JwtFilter jwtFilter;
    private final List<String> allowedOrigins;
    private final ObjectMapper objectMapper;
    private final IntegrationProperties integration;

    public SecurityConfig(JwtFilter jwtFilter, AppProperties properties, ObjectMapper objectMapper,
                          IntegrationProperties integration) {
        this.jwtFilter = jwtFilter;
        this.allowedOrigins = properties.cors().allowedOrigins();
        this.objectMapper = objectMapper;
        this.integration = integration;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .headers(headers -> headers
                        // This server sends data, not pages: nothing may be loaded from or around it
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'none'; frame-ancestors 'none'"))
                        // Eliminates Clickjacking by preventing our app from being embedded in an iframe
                        .frameOptions(frame -> frame.deny())
                        // Forces HTTPS for 1 year (production) — prevents SSL stripping attacks
                        .httpStrictTransportSecurity(hsts -> hsts
                                .includeSubDomains(true)
                                .maxAgeInSeconds(31_536_000)
                        )
                        // Prevents browsers from MIME-sniffing the content-type — blocks polyglot attacks
                        .contentTypeOptions(contentType -> {})
                        // Disables legacy XSS auditor (replaced by our CSP which is more powerful)
                        .xssProtection(xss -> xss.disable())
                )
                .authorizeHttpRequests(auth -> auth
                        // Everything needs a login unless it is listed here
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/", "/api/config", "/ws", "/api/v1/health").permitAll()
                        .requestMatchers(HttpMethod.POST,
                                "/api/auth/register",
                                "/api/auth/login",
                                "/api/auth/precheck",
                                "/api/auth/refresh",
                                "/api/auth/logout",
                                "/api/auth/webauthn/authenticate/start",
                                "/api/auth/webauthn/authenticate/finish").permitAll()
                        .requestMatchers("/error").permitAll()
                        // Only a call signed by the Cashflow Platform gets this role (ServiceAuthFilter)
                        .requestMatchers("/api/v1/service/**").hasRole(ServiceAuthFilter.ROLE)
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated()
                )
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, ex) -> Problems.write(
                                response, objectMapper, HttpStatus.UNAUTHORIZED, "Please log in."))
                        .accessDeniedHandler((request, response, ex) -> Problems.write(
                                response, objectMapper, HttpStatus.FORBIDDEN,
                                "You do not have permission to access this resource."))
                )
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));

        // Before the token filter: a service call is let in by its signature, and a person's token is never read on it
        http.addFilterBefore(new ServiceAuthFilter(integration, objectMapper), UsernamePasswordAuthenticationFilter.class);
        http.addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();

        // Only the listed frontends may call the API (see app.cors.allowed-origins)
        configuration.setAllowedOrigins(allowedOrigins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        configuration.setAllowedHeaders(List.of("Authorization", "Cache-Control", "Content-Type", "X-CSRF-Token", "X-Request-Id", "Idempotency-Key", "X-Approval"));
        configuration.setExposedHeaders(List.of("Authorization", "X-Request-Id", "Retry-After", "Idempotent-Replayed"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}