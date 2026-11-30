package com.example.demo.auth;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Service
public class RememberedSessions {
    private static final Duration LIFETIME = Duration.ofDays(30);
    private final SecureRandom random = new SecureRandom();
    private final JdbcClient jdbc;

    public RememberedSessions(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public RenewedSession create(UUID userId) {
        String token = newToken();
        var expiresAt = OffsetDateTime.now(ZoneOffset.UTC).plus(LIFETIME);
        jdbc.sql("DELETE FROM sessoes_lembradas WHERE expira_em <= now()").update();
        jdbc.sql("""
                INSERT INTO sessoes_lembradas (token_hash, usuario_id, expira_em)
                VALUES (:hash, :userId, :expiresAt)
                """)
            .param("hash", hash(token)).param("userId", userId).param("expiresAt", expiresAt).update();
        return new RenewedSession(userId, token, expiresAt);
    }

    public Optional<RenewedSession> rotate(String previous) {
        if (!validFormat(previous)) return Optional.empty();
        String token = newToken();
        return jdbc.sql("""
                UPDATE sessoes_lembradas s SET token_hash = :newHash
                FROM usuarios u
                WHERE s.token_hash = :oldHash AND s.expira_em >= now() + interval '1 second'
                  AND u.id = s.usuario_id AND u.ativo AND u.excluido_em IS NULL
                RETURNING s.usuario_id, s.expira_em
                """)
            .param("newHash", hash(token)).param("oldHash", hash(previous))
            .query((rs, row) -> new RenewedSession(rs.getObject("usuario_id", UUID.class), token,
                rs.getObject("expira_em", OffsetDateTime.class))).optional();
    }

    public void revoke(String token) {
        if (!validFormat(token)) return;
        jdbc.sql("DELETE FROM sessoes_lembradas WHERE token_hash = :hash")
            .param("hash", hash(token)).update();
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static boolean validFormat(String token) {
        return token != null && token.length() == 43 && token.matches("[A-Za-z0-9_-]+");
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public record RenewedSession(UUID userId, String token, OffsetDateTime expiresAt) {
        long remainingSeconds() {
            return Math.max(0, Duration.between(OffsetDateTime.now(ZoneOffset.UTC), expiresAt).toSeconds());
        }
    }
}
