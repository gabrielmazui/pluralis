package com.example.demo.auth;

import com.example.demo.shared.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final JdbcClient jdbc;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final SessionCookie sessionCookie;
    private final RememberedSessions rememberedSessions;
    private final EmailCodes codes;
    private final String dummyPasswordHash;

    public AuthController(JdbcClient jdbc, PasswordEncoder encoder,
                          JwtService jwt, SessionCookie sessionCookie,
                          RememberedSessions rememberedSessions, EmailCodes codes) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.jwt = jwt;
        this.sessionCookie = sessionCookie;
        this.rememberedSessions = rememberedSessions;
        this.codes = codes;
        this.dummyPasswordHash = encoder.encode(UUID.randomUUID().toString());
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public TokenResponse register(@Valid @RequestBody RegisterRequest request, HttpServletResponse response,
                                  @CookieValue(name = SessionCookie.REFRESH_NAME, required = false) String previous) {
        validateNewPassword(request.senha(), request.confirmarSenha());
        UUID id = UUID.randomUUID();
        String userType = normalizeUserType(request.tipoUsuario());
        String specialty = normalizedSpecialty(request.especialidade());
        if ("profissional".equals(userType) && specialty == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Informe a especialidade profissional");
        }
        jdbc.sql("""
                INSERT INTO usuarios (id, nome, email, senha_hash, tipo_usuario, especialidade, registro_profissional,
                                      dois_fatores)
                VALUES (:id, :nome, :email, :senha, :tipo, :especialidade, :registro, :mfa)
                """)
            .param("id", id)
            .param("nome", request.nome().trim())
            .param("email", request.email().trim().toLowerCase())
            .param("senha", encoder.encode(request.senha()))
            .param("tipo", userType)
            .param("especialidade", "profissional".equals(userType) ? specialty : null)
            .param("registro", request.registroProfissional())
            .param("mfa", Boolean.TRUE.equals(request.doisFatores()))
            .update();
        clearRememberedSession(previous, response);
        if (Boolean.TRUE.equals(request.doisFatores())) {
            return challenge(id, request.email().trim(), false, response);
        }
        return tokenFor(id, response, jwt.expiresInSeconds());
    }

    @PostMapping("/login")
    @Transactional
    public TokenResponse login(@Valid @RequestBody LoginRequest request, HttpServletResponse response,
                               @CookieValue(name = SessionCookie.REFRESH_NAME, required = false) String previous) {
        if (request.senha().getBytes(StandardCharsets.UTF_8).length > 72) throw invalidCredentials();
        var accounts = jdbc.sql("""
                SELECT id, email, dois_fatores, tipo_usuario, senha_hash FROM usuarios
                WHERE lower(email) = lower(:email) AND ativo AND excluido_em IS NULL
                ORDER BY id FOR UPDATE
                """).param("email", request.email().trim()).query(LoginAccount.class).list();
        var candidates = accounts.stream()
            .filter(account -> request.tipoUsuario() == null || request.tipoUsuario().equals(account.tipoUsuario()))
            .toList();
        if (candidates.isEmpty()) {
            encoder.matches(request.senha(), dummyPasswordHash);
            throw invalidCredentials();
        }
        var matching = candidates.stream()
            .filter(account -> encoder.matches(request.senha(), account.senhaHash())).toList();
        if (matching.isEmpty()) throw invalidCredentials();
        if (request.tipoUsuario() == null && accounts.size() > 1) {
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            return new TokenResponse(0, null, null, accounts.stream().map(LoginAccount::tipoUsuario).toList());
        }
        var user = matching.getFirst();
        boolean remember = Boolean.TRUE.equals(request.lembrarDeMim());
        if (user.doisFatores()) return challenge(user.id(), user.email(), remember, response);
        return completeLogin(user.id(), remember, previous, response);
    }

    @PostMapping("/mfa/verify")
    @Transactional(noRollbackFor = EmailCodes.InvalidCode.class)
    public TokenResponse verifyLogin(@Valid @RequestBody ChallengeRequest request, HttpServletResponse response,
                                      @CookieValue(name = SessionCookie.REFRESH_NAME, required = false) String previous) {
        var challenge = jdbc.sql("""
                SELECT u.id AS usuario_id, c.lembrar FROM codigos_email c JOIN usuarios u ON u.id = c.usuario_id
                WHERE c.id = :id AND c.finalidade = 'LOGIN' AND u.ativo AND u.excluido_em IS NULL
                  AND u.dois_fatores FOR UPDATE OF u
                """).param("id", request.desafioId()).query(LoginChallenge.class).optional()
            .orElseThrow(EmailCodes.InvalidCode::new);
        if (!codes.consume(request.desafioId(), challenge.usuarioId(), EmailCodes.Purpose.LOGIN, request.codigo())) {
            throw new EmailCodes.InvalidCode();
        }
        markVerified(challenge.usuarioId());
        return completeLogin(challenge.usuarioId(), challenge.lembrar(), previous, response);
    }

    @PostMapping("/mfa/enable/request")
    @Transactional
    public ChallengeResponse requestEnable(Authentication auth) {
        var account = lockAccount(CurrentUser.id(auth));
        if (account.doisFatores()) throw new ResponseStatusException(HttpStatus.CONFLICT, "A verificação em duas etapas já está ativa");
        return new ChallengeResponse(codes.issue(account.id(), account.email(), EmailCodes.Purpose.ATIVAR_2FA, false));
    }

    @PostMapping("/mfa/enable/confirm")
    @Transactional(noRollbackFor = EmailCodes.InvalidCode.class)
    public UsuarioResponse confirmEnable(Authentication auth, @Valid @RequestBody ChallengeRequest request) {
        UUID user = lockAccount(CurrentUser.id(auth)).id();
        if (!codes.consume(request.desafioId(), user, EmailCodes.Purpose.ATIVAR_2FA, request.codigo())) {
            throw new EmailCodes.InvalidCode();
        }
        jdbc.sql("UPDATE usuarios SET dois_fatores = true WHERE id = :id").param("id", user).update();
        markVerified(user);
        jdbc.sql("DELETE FROM sessoes_lembradas WHERE usuario_id = :id").param("id", user).update();
        return user(user);
    }

    private LoginAccount lockAccount(UUID id) {
        return jdbc.sql("""
                SELECT id, email, dois_fatores FROM usuarios
                WHERE id = :id AND ativo AND excluido_em IS NULL FOR UPDATE
                """).param("id", id).query(LoginAccount.class).optional()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    private void markVerified(UUID user) {
        jdbc.sql("UPDATE usuarios SET email_verificado_em = COALESCE(email_verificado_em, now()) WHERE id = :id")
            .param("id", user).update();
    }

    private TokenResponse challenge(UUID user, String email, boolean remember, HttpServletResponse response) {
        UUID id = codes.issue(user, email, EmailCodes.Purpose.LOGIN, remember);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return new TokenResponse(0, null, id);
    }

    private TokenResponse completeLogin(UUID id, boolean remember, String previous, HttpServletResponse response) {
        if (remember) {
            rememberedSessions.revoke(previous);
            return tokenFor(rememberedSessions.create(id), response);
        }
        clearRememberedSession(previous, response);
        return tokenFor(id, response, jwt.expiresInSeconds());
    }

    private ResponseStatusException invalidCredentials() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "E-mail ou senha inválidos");
    }

    @DeleteMapping("/account")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void deleteAccount(Authentication auth, HttpServletResponse response) {
        UUID user = CurrentUser.id(auth);
        jdbc.sql("SELECT id FROM usuarios WHERE id = :id AND ativo AND excluido_em IS NULL FOR UPDATE")
            .param("id", user).query(UUID.class).optional()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Conta indisponível"));
        boolean coordinates = jdbc.sql("""
            SELECT EXISTS (SELECT 1 FROM equipe_crianca e JOIN criancas c ON c.id = e.crianca_id
                WHERE e.usuario_id = :id AND e.coordenador AND e.status = 'ativo'
                AND c.ativo AND c.excluido_em IS NULL)
            """).param("id", user).query(Boolean.class).single();
        if (coordinates) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Antes de excluir a conta, transfira a coordenação ou saia das equipes que você coordena.");
        }
        jdbc.sql("""
            UPDATE usuarios SET ativo = false, excluido_em = now(), versao_sessao = versao_sessao + 1,
                nome = 'Conta excluída', email = :email, senha_hash = :invalid, foto_url = NULL,
                telefone = NULL, bio = NULL, especialidade = NULL, registro_profissional = NULL,
                dois_fatores = false
            WHERE id = :id
            """).param("id", user).param("email", user + "@deleted.invalid")
            .param("invalid", encoder.encode(UUID.randomUUID().toString())).update();
        jdbc.sql("""
            UPDATE equipe_crianca SET status = 'inativo', administrador = false
            WHERE usuario_id = :id AND status <> 'inativo'
            """).param("id", user).update();
        jdbc.sql("DELETE FROM sessoes_lembradas WHERE usuario_id = :id").param("id", user).update();
        jdbc.sql("DELETE FROM codigos_email WHERE usuario_id = :id").param("id", user).update();
        jdbc.sql("DELETE FROM autorizacoes_redefinicao WHERE usuario_id = :id").param("id", user).update();
        response.addHeader(HttpHeaders.SET_COOKIE, sessionCookie.create("", 0).toString());
        response.addHeader(HttpHeaders.SET_COOKIE, sessionCookie.refresh("", 0).toString());
    }

    @PostMapping("/refresh")
    @Transactional
    public TokenResponse refresh(@CookieValue(name = SessionCookie.REFRESH_NAME, required = false) String previous,
                                 HttpServletResponse response) {
        var session = rememberedSessions.rotate(previous)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sessão expirada"));
        return tokenFor(session, response);
    }

    @GetMapping("/me")
    public UsuarioResponse me(Authentication authentication) {
        return user(CurrentUser.id(authentication));
    }

    @GetMapping("/csrf")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void csrf(CsrfToken token, HttpServletResponse response) {
        token.getToken();
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    private void clearRememberedSession(String previous, HttpServletResponse response) {
        rememberedSessions.revoke(previous);
        response.addHeader(HttpHeaders.SET_COOKIE, sessionCookie.refresh("", 0).toString());
    }

    private TokenResponse tokenFor(RememberedSessions.RenewedSession session, HttpServletResponse response) {
        long remaining = session.remainingSeconds();
        if (remaining <= 0) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sessão expirada");
        response.addHeader(HttpHeaders.SET_COOKIE, sessionCookie.refresh(session.token(), remaining).toString());
        return tokenFor(session.userId(), response, Math.min(remaining, jwt.expiresInSeconds()));
    }

    private TokenResponse tokenFor(UUID userId, HttpServletResponse response, long expiresIn) {
        var sessionUser = jdbc.sql("""
            SELECT id, nome, email, tipo_usuario, especialidade, registro_profissional, foto_url,
                   dois_fatores, email_verificado_em IS NOT NULL AS email_verificado, versao_sessao
            FROM usuarios WHERE id = :id AND ativo AND excluido_em IS NULL
            """).param("id", userId).query((rs, row) -> new SessionUser(
                new UsuarioResponse(rs.getObject("id", UUID.class), rs.getString("nome"), rs.getString("email"),
                    rs.getString("tipo_usuario"), rs.getString("especialidade"), rs.getString("registro_profissional"),
                    rs.getString("foto_url"), rs.getBoolean("dois_fatores"), rs.getBoolean("email_verificado")),
                rs.getLong("versao_sessao"))).single();
        response.addHeader(HttpHeaders.SET_COOKIE,
            sessionCookie.create(jwt.create(userId, expiresIn, sessionUser.versao()), expiresIn).toString());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return new TokenResponse(expiresIn, sessionUser.usuario(), null);
    }

    private UsuarioResponse user(UUID id) {
        return jdbc.sql("""
                SELECT id, nome, email, tipo_usuario, especialidade, registro_profissional, foto_url,
                       dois_fatores, email_verificado_em IS NOT NULL AS email_verificado
                FROM usuarios WHERE id = :id AND ativo = true AND excluido_em IS NULL
                """)
            .param("id", id)
            .query(UsuarioResponse.class).single();
    }

    public record RegisterRequest(
        @NotBlank @Size(max = 255) String nome,
        @NotBlank @Email @Size(max = 255) String email,
        @NotBlank @Size(min = 8, max = 72) String senha,
        @NotBlank @Size(max = 72) String confirmarSenha,
        @NotBlank @Pattern(regexp = "profissional|responsavel|familiar") String tipoUsuario,
        @Size(max = 100) String especialidade,
        @Size(max = 100) String registroProfissional, Boolean doisFatores) {}

    public record LoginRequest(@NotBlank @Email String email, @NotBlank String senha, Boolean lembrarDeMim,
                               @Pattern(regexp = "profissional|responsavel") String tipoUsuario) {}
    public record TokenResponse(long expiresIn, UsuarioResponse usuario, UUID desafioId, List<String> tiposConta) {
        public TokenResponse(long expiresIn, UsuarioResponse usuario, UUID desafioId) {
            this(expiresIn, usuario, desafioId, List.of());
        }
    }
    public record UsuarioResponse(UUID id, String nome, String email, String tipoUsuario,
                                  String especialidade, String registroProfissional, String fotoUrl,
                                  boolean doisFatores, boolean emailVerificado) {}
    private record SessionUser(UsuarioResponse usuario, long versao) {}
    private record LoginAccount(UUID id, String email, boolean doisFatores, String tipoUsuario, String senhaHash) {}
    private record LoginChallenge(UUID usuarioId, boolean lembrar) {}
    public record ChallengeResponse(UUID desafioId) {}
    public record ChallengeRequest(@jakarta.validation.constraints.NotNull UUID desafioId,
                                   @NotBlank @Pattern(regexp = "[0-9]{6}") String codigo) {}

    static void validateNewPassword(String password, String confirmation) {
        if (!password.equals(confirmation)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "As senhas não coincidem");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A senha excede o tamanho máximo");
        }
    }

    private String normalizeUserType(String type) {
        return "familiar".equals(type) ? "responsavel" : type;
    }

    private String normalizedSpecialty(String specialty) {
        return specialty == null || specialty.isBlank() ? null : specialty.trim();
    }
}
