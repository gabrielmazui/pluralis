package com.example.demo.auth;

import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/auth/password-reset")
public class PasswordResetController {
    private static final String COOKIE = "pluralis_password_reset";
    private final JdbcClient jdbc;
    private final EmailCodes codes;
    private final PasswordEncoder encoder;
    private final boolean secureCookies;
    private final SecureRandom random = new SecureRandom();
    private final ThreadPoolExecutor sender = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(32));

    public PasswordResetController(JdbcClient jdbc, EmailCodes codes, PasswordEncoder encoder,
                                   @Value("${app.session.cookie-secure}") boolean secureCookies) {
        this.jdbc = jdbc;
        this.codes = codes;
        this.encoder = encoder;
        this.secureCookies = secureCookies;
    }

    @PreDestroy void stopSender() { sender.shutdownNow(); }

    @PostMapping("/request")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void request(@Valid @RequestBody EmailRequest request) {
        try {
            sender.execute(() -> {
                try {
                    codes.issueRecovery(request.email().trim(), request.tipoUsuario());
                } catch (ResponseStatusException e) {
                    if (e.getStatusCode().is5xxServerError()) {
                        LoggerFactory.getLogger(getClass()).warn("Falha no envio de e-mail de recuperação");
                    }
                } catch (RuntimeException e) {
                    LoggerFactory.getLogger(getClass()).error("Falha ao processar recuperação por e-mail");
                }
            });
        } catch (RejectedExecutionException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Tente novamente em instantes");
        }
    }

    @PostMapping("/verify")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional(noRollbackFor = EmailCodes.InvalidCode.class)
    public void verify(@Valid @RequestBody VerifyRequest request, HttpServletResponse response) {
        var accounts = jdbc.sql("""
            SELECT id FROM usuarios WHERE lower(email) = lower(:email) AND ativo AND excluido_em IS NULL
              AND tipo_usuario = COALESCE(:tipo, tipo_usuario) FOR UPDATE
            """).param("email", request.email().trim()).param("tipo", request.tipoUsuario()).query(UUID.class).list();
        if (accounts.size() != 1) throw new EmailCodes.InvalidCode();
        UUID user = accounts.getFirst();
        UUID challenge = jdbc.sql("""
            SELECT id FROM codigos_email WHERE usuario_id = :user AND finalidade = 'RECUPERAR'
            """).param("user", user).query(UUID.class).optional().orElseThrow(EmailCodes.InvalidCode::new);
        if (!codes.consume(challenge, user, EmailCodes.Purpose.RECUPERAR, request.codigo())) {
            throw new EmailCodes.InvalidCode();
        }
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.sql("""
            INSERT INTO autorizacoes_redefinicao (token_hash, usuario_id, expira_em)
            VALUES (:hash, :user, now() + interval '10 minutes')
            ON CONFLICT (usuario_id) DO UPDATE SET token_hash = EXCLUDED.token_hash, expira_em = EXCLUDED.expira_em
            """).param("hash", hash(token)).param("user", user).update();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(token, Duration.ofMinutes(10)).toString());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    @PostMapping("/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void confirm(@CookieValue(name = COOKIE, required = false) String token,
                        @Valid @RequestBody NewPassword request, HttpServletResponse response) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) throw expired();
        String hash = hash(token);
        var account = jdbc.sql("""
            SELECT u.id, u.senha_hash FROM autorizacoes_redefinicao r JOIN usuarios u ON u.id = r.usuario_id
            WHERE r.token_hash = :hash AND r.expira_em > now() AND u.ativo AND u.excluido_em IS NULL
            FOR UPDATE OF u
            """).param("hash", hash).query(ResetAccount.class).optional().orElseThrow(this::expired);
        int removed = jdbc.sql("DELETE FROM autorizacoes_redefinicao WHERE token_hash = :hash AND expira_em > now()")
            .param("hash", hash).update();
        if (removed != 1) throw expired();
        AuthController.validateNewPassword(request.senhaNova(), request.confirmarSenha());
        if (encoder.matches(request.senhaNova(), account.senhaHash())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Escolha uma senha diferente da atual");
        }
        jdbc.sql("UPDATE usuarios SET senha_hash = :password, versao_sessao = versao_sessao + 1 WHERE id = :id")
            .param("password", encoder.encode(request.senhaNova())).param("id", account.id()).update();
        jdbc.sql("DELETE FROM sessoes_lembradas WHERE usuario_id = :id").param("id", account.id()).update();
        jdbc.sql("DELETE FROM codigos_email WHERE usuario_id = :id").param("id", account.id()).update();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    private ResponseStatusException expired() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "A autorização de recuperação expirou. Peça outro código.");
    }

    private ResponseCookie cookie(String token, Duration lifetime) {
        return ResponseCookie.from(COOKIE, token).httpOnly(true).sameSite("Lax").secure(secureCookies)
            .path("/api/auth/password-reset/confirm").maxAge(lifetime).build();
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record ResetAccount(UUID id, String senhaHash) {}
    public record EmailRequest(@NotBlank @Email @Size(max = 255) String email, @jakarta.validation.constraints.Pattern(regexp = "profissional|responsavel") String tipoUsuario) {}
    public record VerifyRequest(@NotBlank @Email @Size(max = 255) String email,
                                @jakarta.validation.constraints.Pattern(regexp = "profissional|responsavel") String tipoUsuario,
                                @NotBlank @Pattern(regexp = "[0-9]{6}") String codigo) {}
    public record NewPassword(@NotBlank @Size(min = 8, max = 72) String senhaNova,
                              @NotBlank @Size(max = 72) String confirmarSenha) {}
}
