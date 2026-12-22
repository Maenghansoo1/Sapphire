package com.sapphire.hawe.global.security;

import tools.jackson.databind.ObjectMapper;
import com.sapphire.hawe.auth.dao.UserMapper;
import com.sapphire.hawe.global.exception.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.io.IOException;

@Configuration
public class SecurityConfig {

    private final JwtTokenProvider jwtTokenProvider;
    private final ObjectMapper objectMapper;
    private final UserMapper users;
    /** 개발자 도구(/api/dev/**)를 열지 여부. 꺼져 있으면 로그인한 사용자도 거부한다. */
    private final boolean devEnabled;

    public SecurityConfig(JwtTokenProvider jwtTokenProvider, ObjectMapper objectMapper, UserMapper users,
            @Value("${hawe.dev.enabled:false}") boolean devEnabled) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.objectMapper = objectMapper;
        this.users = users;
        this.devEnabled = devEnabled;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/auth/**").permitAll()
                        .requestMatchers("/api/dev/**").access((authentication, context) ->
                                new AuthorizationDecision(devEnabled))
                        .requestMatchers(HttpMethod.GET, "/api/characters").permitAll()
                        .requestMatchers(HttpMethod.GET, "/files/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/badges/**").permitAll()
                        .requestMatchers("/actuator/**").permitAll()
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        // 내부 리포트는 사용자 JWT 대신 컨트롤러가 X-Admin-Token 으로 막는다 (B9)
                        .requestMatchers(HttpMethod.GET, "/internal/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/internal/badges/**").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(handling -> handling.authenticationEntryPoint(this::handleUnauthenticated))
                .addFilterBefore(new JwtAuthenticationFilter(jwtTokenProvider, objectMapper, users),
                        UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    private void handleUnauthenticated(HttpServletRequest request, HttpServletResponse response, Exception ex)
            throws IOException {
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(ErrorResponse.of(TokenErrorCode.INVALID_TOKEN)));
    }
}
