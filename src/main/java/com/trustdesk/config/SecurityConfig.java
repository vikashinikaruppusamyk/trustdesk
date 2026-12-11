package com.trustdesk.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Demo bearer-token auth with two roles. AGENT can read, triage, draft and request actions; MANAGER can also
 * approve or reject sensitive actions, ingest documents and run evals. Tokens come from the environment.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, TrustDeskProperties props) throws Exception {
        http.csrf(csrf -> csrf.disable()) // stateless bearer tokens, no cookies
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/", "/index.html", "/app.js", "/styles.css", "/favicon.ico",
                                "/actuator/health", "/error").permitAll()
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**").permitAll()
                        .requestMatchers("/actuator/prometheus").hasRole("MANAGER")
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().denyAll())
                .exceptionHandling(e -> e.authenticationEntryPoint((req, res, ex) ->
                        writeError(res, HttpStatus.UNAUTHORIZED, "unauthorized", "Missing or invalid bearer token")))
                .addFilterBefore(new TokenFilter(props.auth()), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /** No username/password users: authentication is by bearer token only. */
    @Bean
    UserDetailsService noUsers() {
        return new InMemoryUserDetailsManager();
    }

    static void writeError(HttpServletResponse res, HttpStatus status, String code, String message) throws IOException {
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        String requestId = org.slf4j.MDC.get(RequestIdFilter.MDC_KEY);
        res.getWriter().write("{\"error\":{\"code\":\"" + code + "\",\"message\":\"" + message + "\""
                + (requestId == null ? "" : ",\"request_id\":\"" + requestId + "\"") + "}}");
    }

    static final class TokenFilter extends OncePerRequestFilter {

        private final TrustDeskProperties.Auth auth;

        TokenFilter(TrustDeskProperties.Auth auth) {
            this.auth = auth;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                throws ServletException, IOException {
            String header = req.getHeader("Authorization");
            if (header != null && header.startsWith("Bearer ")) {
                String token = header.substring(7).trim();
                UsernamePasswordAuthenticationToken user = null;
                if (matches(token, auth.managerToken())) {
                    user = new UsernamePasswordAuthenticationToken("demo-manager", null,
                            List.of(new SimpleGrantedAuthority("ROLE_MANAGER"), new SimpleGrantedAuthority("ROLE_AGENT")));
                } else if (matches(token, auth.agentToken())) {
                    user = new UsernamePasswordAuthenticationToken("demo-agent", null,
                            List.of(new SimpleGrantedAuthority("ROLE_AGENT")));
                }
                if (user != null) {
                    SecurityContextHolder.getContext().setAuthentication(user);
                }
            }
            chain.doFilter(req, res);
        }

        /** Constant-time comparison so response timing does not leak the token. */
        private static boolean matches(String given, String expected) {
            return expected != null && !expected.isBlank() && MessageDigest.isEqual(
                    given.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8));
        }
    }
}
