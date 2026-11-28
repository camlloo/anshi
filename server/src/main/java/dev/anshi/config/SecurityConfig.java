package dev.anshi.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.anshi.common.ErrorCode;
import dev.anshi.common.Result;
import dev.anshi.security.JwtAuthFilter;
import dev.anshi.security.JwtService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * 无状态安全配置：/api/auth/** 与 /api/health 公开，其余一律凭 JWT。
 * 401/403 也输出统一 Result 结构，前端只认 {code, msg, data}。
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtService jwtService,
                                                   ObjectMapper objectMapper) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                    .requestMatchers("/api/auth/**", "/api/health").permitAll()
                    .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                    .requestMatchers("/doc.html", "/webjars/**", "/favicon.ico").permitAll()
                    // 演示时间控制器只在 anshi.clock.mode=virtual 时装配（生产无此 Bean）
                    .requestMatchers("/api/dev/clock/**").permitAll()
                    .anyRequest().authenticated())
            .exceptionHandling(e -> e
                    .authenticationEntryPoint((req, resp, ex) -> writeJson(resp, objectMapper, ErrorCode.UNAUTHORIZED))
                    .accessDeniedHandler((req, resp, ex) -> writeJson(resp, objectMapper, ErrorCode.FORBIDDEN)))
            .addFilterBefore(new JwtAuthFilter(jwtService), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    private static void writeJson(HttpServletResponse response, ObjectMapper objectMapper,
                                  ErrorCode errorCode) throws java.io.IOException {
        response.setStatus(errorCode.getHttpStatus());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getWriter(),
                new Result<>(errorCode.getCode(), errorCode.getMsg(), null));
    }
}
