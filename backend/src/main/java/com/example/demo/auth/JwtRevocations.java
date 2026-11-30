package com.example.demo.auth;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Base64;

@Service
public class JwtRevocations {
    private final JdbcClient jdbc;
    private final JwtService jwt;

    public JwtRevocations(JdbcClient jdbc, JwtService jwt) {
        this.jdbc = jdbc;
        this.jwt = jwt;
    }

    public boolean contains(String token) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM tokens_revogados WHERE token_hash = :hash)")
            .param("hash", hash(token)).query(Boolean.class).single();
    }

    public boolean stale(JwtService.Identity identity) {
        return !jdbc.sql("""
            SELECT EXISTS(SELECT 1 FROM usuarios
                WHERE id = :id AND versao_sessao = :version AND ativo AND excluido_em IS NULL)
            """).param("id", identity.userId()).param("version", identity.version()).query(Boolean.class).single();
    }

    @Transactional
    public void revoke(String token) {
        jdbc.sql("DELETE FROM tokens_revogados WHERE expira_em <= now()").update();
        jdbc.sql("""
                INSERT INTO tokens_revogados (token_hash, expira_em) VALUES (:hash, :expiration)
                ON CONFLICT (token_hash) DO NOTHING
                """)
            .param("hash", hash(token)).param("expiration", jwt.expiresAt(token)).update();
    }

    private String hash(String token) {
        try {
            int signatureStart = token.lastIndexOf('.') + 1;
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(token.substring(0, signatureStart).getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(digest.digest(
                Base64.getUrlDecoder().decode(token.substring(signatureStart))));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
