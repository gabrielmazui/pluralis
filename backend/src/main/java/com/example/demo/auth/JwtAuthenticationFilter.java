package com.example.demo.auth;

import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtService jwt;
    private final JwtRevocations revocations;

    public JwtAuthenticationFilter(JwtService jwt, JwtRevocations revocations) {
        this.jwt = jwt;
        this.revocations = revocations;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String token = SessionCookie.token(request);
        if (token != null
            && SecurityContextHolder.getContext().getAuthentication() == null) {
            try {
                var identity = jwt.identity(token);
                if (!revocations.contains(token) && !revocations.stale(identity)) {
                    var authentication = new UsernamePasswordAuthenticationToken(
                        identity.userId().toString(), null, List.of());
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                }
            } catch (JwtException | IllegalArgumentException ignored) {
                // Um token inválido simplesmente não autentica a requisição.
            }
        }
        chain.doFilter(request, response);
    }
}
