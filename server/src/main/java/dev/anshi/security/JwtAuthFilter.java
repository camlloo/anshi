package dev.anshi.security;

import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Bearer 令牌过滤器：解析成功 → 放入 AuthPrincipal（authority=ROLE_USER/ROLE_ELDER）；
 * 解析失败不直接拒绝——交给 SecurityConfig 的 authenticationEntryPoint 统一返回 401 JSON。
 * 注意：不注册为 @Component，避免 Spring Boot 把它重复挂到全局 Servlet 过滤链。
 */
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtService jwtService;

    public JwtAuthFilter(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        // EventSource 无法携带请求头：SSE 允许 ?token= 查询参数鉴权（仅 /api/stream 使用）
        String queryToken = "/api/stream".equals(request.getRequestURI())
                ? request.getParameter("token") : null;
        String bearer = header != null && header.startsWith("Bearer ")
                ? header.substring(7) : queryToken;
        if (bearer != null) {
            try {
                JwtService.AuthPrincipal principal = jwtService.parse(bearer);
                String role = principal.isElder() ? "ROLE_ELDER" : "ROLE_USER";
                var authentication = new UsernamePasswordAuthenticationToken(
                        principal, null, List.of(new SimpleGrantedAuthority(role)));
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } catch (JwtException | IllegalArgumentException ignored) {
                // 非法令牌按未登录处理，由 entry point 返回统一 401
            }
        }
        chain.doFilter(request, response);
    }
}
