package app.cashflow.config;

import app.cashflow.auth.AuthService;
import app.cashflow.bank.ServiceAuthFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * The web app and the API share one address (a proxy in front), so there is no CORS.
 * Requests carry a bearer token, which another site cannot send, so no CSRF token.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, AuthService auth, AppProperties properties)
            throws Exception {
        OncePerRequestFilter bearer = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                            FilterChain chain) throws ServletException, IOException {
                String header = request.getHeader("Authorization");
                if (header != null && header.startsWith("Bearer ")) {
                    auth.userOfAccessToken(header.substring(7)).ifPresent(userId ->
                            SecurityContextHolder.getContext().setAuthentication(
                                    new UsernamePasswordAuthenticationToken(userId, null, List.of())));
                }
                chain.doFilter(request, response);
            }
        };
        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(headers -> headers.contentSecurityPolicy(csp ->
                        csp.policyDirectives("default-src 'none'; frame-ancestors 'none'")))
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/api/auth/**", "/api/public/**", "/api/health", "/api/v1/health", "/error")
                        .permitAll()
                        // Only a call signed by the Demo Bank gets this role (ServiceAuthFilter)
                        .requestMatchers("/api/v1/service/**").hasRole(ServiceAuthFilter.ROLE)
                        .anyRequest().authenticated())
                .addFilterBefore(bearer, UsernamePasswordAuthenticationFilter.class)
                // A service call is let in by its signature; a person's token is never read on it
                .addFilterBefore(new ServiceAuthFilter(properties.integration()),
                        UsernamePasswordAuthenticationFilter.class)
                // After the bearer filter, so that signed-in people are counted as people
                .addFilterAfter(new RequestLimits(properties.limits()), UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
