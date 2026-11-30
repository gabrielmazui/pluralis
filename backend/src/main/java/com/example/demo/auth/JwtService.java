package com.example.demo.auth;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.UUID;

@Service
public class JwtService {
    private final SecretKey key;
    private final Duration expiration;

    public JwtService(@Value("${app.jwt.secret}") String secret,
                      @Value("${app.jwt.expiration-minutes}") long expirationMinutes) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expiration = Duration.ofMinutes(expirationMinutes);
    }

    public String create(UUID userId) {
        return create(userId, expiresInSeconds());
    }

    public String create(UUID userId, long expiresInSeconds) {
        return create(userId, expiresInSeconds, 0);
    }

    public String create(UUID userId, long expiresInSeconds, long sessionVersion) {
        var now = Instant.now();
        return Jwts.builder()
            .id(UUID.randomUUID().toString())
            .subject(userId.toString())
            .claim("sv", sessionVersion)
            .issuedAt(Date.from(now))
            .expiration(Date.from(now.plusSeconds(expiresInSeconds)))
            .signWith(key)
            .compact();
    }

    public UUID subject(String token) {
        return identity(token).userId();
    }

    public Identity identity(String token) {
        var claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
        Long version = claims.get("sv", Long.class);
        return new Identity(UUID.fromString(claims.getSubject()), version == null ? 0 : version);
    }

    public record Identity(UUID userId, long version) {}

    public long expiresInSeconds() {
        return expiration.toSeconds();
    }

    public OffsetDateTime expiresAt(String token) {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(token)
            .getPayload().getExpiration().toInstant().atOffset(ZoneOffset.UTC);
    }
}
