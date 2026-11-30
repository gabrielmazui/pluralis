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
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final JdbcClient jdbc;
    private final PasswordEncoder encoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwt;
    private final SessionCookie sessionCookie;
    private final RememberedSessions rememberedSessions;

    public AuthController(JdbcClient jdbc, PasswordEncoder encoder,
                          AuthenticationManager authenticationManager, JwtService jwt, SessionCookie sessionCookie,
                          RememberedSessions rememberedSessions) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.authenticationManager = authenticationManager;
        this.jwt = jwt;
        this.sessionCookie = sessionCookie;
        this.rememberedSessions = rememberedSessions;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public TokenResponse register(@Valid @RequestBody RegisterRequest request, HttpServletResponse response,
                                  @CookieValue(name = SessionCookie.REFRESH_NAME, required = false) String previous) {
        if (!request.senha().equals(request.confirmarSenha())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "As senhas não coincidem");
        }
        UUID id = UUID.randomUUID();
        String userType = normalizeUserType(request.tipoUsuario());
        String specialty = normalizedSpecialty(request.especialidade());
        if ("profissional".equals(userType) && specialty == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Informe a especialidade profissional");
        }
        jdbc.sql("""
                INSERT INTO usuarios (id, nome, email, senha_hash, tipo_usuario, especialidade, registro_profissional)
                VALUES (:id, :nome, :email, :senha, :tipo, :especialidade, :registro)
                """)
            .param("id", id)
            .param("nome", request.nome().trim())
            .param("email", request.email().trim().toLowerCase())
            .param("senha", encoder.encode(request.senha()))
            .param("tipo", userType)
            .param("especialidade", "profissional".equals(userType) ? specialty : null)
            .param("registro", request.registroProfissional())
            .update();
        clearRememberedSession(previous, response);
        return tokenFor(id, response, jwt.expiresInSeconds());
    }

    @PostMapping("/login")
    @Transactional
    public TokenResponse login(@Valid @RequestBody LoginRequest request, HttpServletResponse response,
                               @CookieValue(name = SessionCookie.REFRESH_NAME, required = false) String previous) {
        try {
            authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(
                request.email().trim(), request.senha()));
        } catch (AuthenticationException exception) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "E-mail ou senha inválidos");
        }
        UUID id = jdbc.sql("SELECT id FROM usuarios WHERE lower(email) = lower(:email)")
            .param("email", request.email().trim())
            .query(UUID.class).single();
        if (Boolean.TRUE.equals(request.lembrarDeMim())) {
            rememberedSessions.revoke(previous);
            return tokenFor(rememberedSessions.create(id), response);
        }
        clearRememberedSession(previous, response);
        return tokenFor(id, response, jwt.expiresInSeconds());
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
        UsuarioResponse usuario = user(userId);
        response.addHeader(HttpHeaders.SET_COOKIE,
            sessionCookie.create(jwt.create(userId, expiresIn), expiresIn).toString());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return new TokenResponse(expiresIn, usuario);
    }

    private UsuarioResponse user(UUID id) {
        return jdbc.sql("""
                SELECT id, nome, email, tipo_usuario, especialidade, registro_profissional, foto_url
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
        @Size(max = 100) String registroProfissional) {}

    public record LoginRequest(@NotBlank @Email String email, @NotBlank String senha, Boolean lembrarDeMim) {}
    public record TokenResponse(long expiresIn, UsuarioResponse usuario) {}
    public record UsuarioResponse(UUID id, String nome, String email, String tipoUsuario,
                                  String especialidade, String registroProfissional, String fotoUrl) {}

    private String normalizeUserType(String type) {
        return "familiar".equals(type) ? "responsavel" : type;
    }

    private String normalizedSpecialty(String specialty) {
        return specialty == null || specialty.isBlank() ? null : specialty.trim();
    }
}
