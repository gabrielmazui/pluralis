package com.example.demo.glossario;

import com.example.demo.shared.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/meu-glossario")
public class GlossarioPessoalController {
    private final JdbcClient jdbc;

    public GlossarioPessoalController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public List<TermoPessoal> list(Authentication auth) {
        return jdbc.sql("""
                SELECT id, termo, definicao, criado_em, atualizado_em
                FROM termos_glossario_pessoal WHERE usuario_id = :user
                ORDER BY lower(termo), id
                """).param("user", professionalId(auth)).query(TermoPessoal.class).list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TermoPessoal create(@Valid @RequestBody GlossarioController.TermoRequest request, Authentication auth) {
        return jdbc.sql("""
                INSERT INTO termos_glossario_pessoal (usuario_id, termo, definicao)
                VALUES (:user, :term, :definition) RETURNING id, termo, definicao, criado_em, atualizado_em
                """).param("user", professionalId(auth)).param("term", request.termo().trim())
            .param("definition", request.definicao().trim()).query(TermoPessoal.class).single();
    }

    @PutMapping("/{termId}")
    public TermoPessoal update(@PathVariable UUID termId, @Valid @RequestBody GlossarioController.TermoRequest request,
                                Authentication auth) {
        return jdbc.sql("""
                UPDATE termos_glossario_pessoal SET termo = :term, definicao = :definition
                WHERE id = :id AND usuario_id = :user RETURNING id, termo, definicao, criado_em, atualizado_em
                """).param("id", termId).param("user", professionalId(auth)).param("term", request.termo().trim())
            .param("definition", request.definicao().trim()).query(TermoPessoal.class).optional()
            .orElseThrow(GlossarioPessoalController::notFound);
    }

    @DeleteMapping("/{termId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID termId, Authentication auth) {
        int deleted = jdbc.sql("DELETE FROM termos_glossario_pessoal WHERE id = :id AND usuario_id = :user")
            .param("id", termId).param("user", professionalId(auth)).update();
        if (deleted == 0) throw notFound();
    }

    private UUID professionalId(Authentication auth) {
        UUID user = CurrentUser.id(auth);
        boolean professional = jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM usuarios
                    WHERE id = :user AND tipo_usuario = 'profissional' AND ativo AND excluido_em IS NULL)
                """).param("user", user).query(Boolean.class).single();
        if (!professional) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Glossário pessoal disponível apenas para profissionais");
        }
        return user;
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Termo não encontrado no seu glossário");
    }

    public record TermoPessoal(UUID id, String termo, String definicao,
                               OffsetDateTime criadoEm, OffsetDateTime atualizadoEm) {}
}
