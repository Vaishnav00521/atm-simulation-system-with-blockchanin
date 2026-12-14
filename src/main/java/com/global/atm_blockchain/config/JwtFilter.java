package com.global.atm_blockchain.config;

import com.global.atm_blockchain.auth.SessionService;
import com.global.atm_blockchain.common.ClientIpResolver;
import com.global.atm_blockchain.util.JwtUtil;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Signs a request in when it carries an access token whose session is still alive, so
 * that logging out takes effect at once. Anything else stays anonymous, and the
 * security rules decide whether that is enough.
 */
@Component
public class JwtFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtFilter.class);

    private final JwtUtil jwtUtil;
    private final SessionService sessions;
    private final ClientIpResolver clientIpResolver;

    public JwtFilter(JwtUtil jwtUtil, SessionService sessions, ClientIpResolver clientIpResolver) {
        this.jwtUtil = jwtUtil;
        this.sessions = sessions;
        this.clientIpResolver = clientIpResolver;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            authenticate(header.substring(7), request);
        }
        filterChain.doFilter(request, response);
    }

    private void authenticate(String token, HttpServletRequest request) {
        JwtUtil.AccessClaims claims;
        try {
            claims = jwtUtil.parse(token);
        } catch (RuntimeException e) {
            log.debug("Invalid or expired token");
            return;
        }
        sessions.findUsable(claims, clientIpResolver.resolve(request)).ifPresent(session -> {
            // The role is read from the database each time, never from the token
            UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                    claims.username(), null,
                    List.of(new SimpleGrantedAuthority("ROLE_" + session.getUser().getRole())));
            authentication.setDetails(claims);
            SecurityContextHolder.getContext().setAuthentication(authentication);
        });
    }
}
