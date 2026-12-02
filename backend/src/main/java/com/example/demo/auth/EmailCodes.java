package com.example.demo.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

@Service
public class EmailCodes {
    public enum Purpose { LOGIN, ATIVAR_2FA, RECUPERAR }
    private final SecureRandom random = new SecureRandom();
    private final JdbcClient jdbc;
    private final AuthEmail email;
    private final SecretKeySpec key;

    public EmailCodes(JdbcClient jdbc, AuthEmail email, @Value("${app.jwt.secret}") String secret) {
        this.jdbc = jdbc;
        this.email = email;
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Transactional
    public UUID issue(UUID user, String address, Purpose purpose, boolean remember) {
        UUID id = UUID.randomUUID();
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        int changed = jdbc.sql("""
            INSERT INTO codigos_email (id, usuario_id, finalidade, codigo_mac, expira_em, reenviar_apos, tentativas, lembrar)
            VALUES (:id, :user, :purpose, :mac, now() + interval '10 minutes', now() + interval '1 minute', 5, :remember)
            ON CONFLICT (usuario_id, finalidade) DO UPDATE SET id = EXCLUDED.id, codigo_mac = EXCLUDED.codigo_mac,
                expira_em = EXCLUDED.expira_em, reenviar_apos = EXCLUDED.reenviar_apos,
                tentativas = 5, usado = false, lembrar = EXCLUDED.lembrar
            WHERE codigos_email.usado OR codigos_email.reenviar_apos <= now()
            """).param("id", id).param("user", user).param("purpose", purpose.name())
            .param("mac", sign(id, purpose, code)).param("remember", remember).update();
        if (changed == 0) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Aguarde um minuto antes de pedir outro código");
        email.sendCode(address, purpose, code);
        return id;
    }

    @Transactional
    public void issueRecovery(String address, String type) {
        var accounts = jdbc.sql("""
            SELECT id, email FROM usuarios
            WHERE lower(email) = lower(:email) AND ativo AND excluido_em IS NULL
              AND tipo_usuario = COALESCE(:tipo, tipo_usuario)
            FOR UPDATE
            """).param("email", address).param("tipo", type)
            .query((rs, row) -> new Account(rs.getObject("id", UUID.class), rs.getString("email")))
            .list();
        if (accounts.size() == 1) {
            var account = accounts.getFirst();
            issue(account.id(), account.email(), Purpose.RECUPERAR, false);
        }
    }

    private record Account(UUID id, String email) {}

    // Call inside a transaction, after locking the account. Failed attempts must commit.
    public boolean consume(UUID id, UUID user, Purpose purpose, String code) {
        return jdbc.sql("""
            UPDATE codigos_email
            SET usado = (codigo_mac = :mac), tentativas = tentativas - 1
            WHERE id = :id AND usuario_id = :user AND finalidade = :purpose
                AND NOT usado AND expira_em > now() AND tentativas > 0
            RETURNING usado
            """).param("id", id).param("user", user).param("purpose", purpose.name())
            .param("mac", sign(id, purpose, code)).query(Boolean.class).optional().orElse(false);
    }

    private String sign(UUID id, Purpose purpose, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            String value = "pluralis-email-code:" + purpose.name() + ":" + id + ":" + code;
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static class InvalidCode extends ResponseStatusException {
        public InvalidCode() {
            super(HttpStatus.BAD_REQUEST, "Código inválido ou expirado");
        }
    }
}
