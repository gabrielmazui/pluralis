package com.example.demo.pei;

import com.example.demo.crianca.AcessoCriancaService;
import com.example.demo.security.DataEncryption;
import com.example.demo.shared.CurrentUser;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import tools.jackson.databind.ObjectMapper;
import java.util.*;
import java.time.OffsetDateTime;

@RestController
@RequestMapping("/api/criancas/{childId}/pei")
public class PeiDocumentoController {
    private final JdbcClient jdbc;
    private final AcessoCriancaService acesso;
    private final ObjectMapper mapper;
    private final DataEncryption encryption;
    public PeiDocumentoController(JdbcClient jdbc, AcessoCriancaService acesso, ObjectMapper mapper, DataEncryption encryption) {
        this.jdbc = jdbc; this.acesso = acesso; this.mapper = mapper; this.encryption = encryption;
    }
    public record Topic(@NotBlank @Size(max=60) String key, @NotBlank @Size(max=160) String title,
                        boolean enabled, @NotNull @Size(max=30) Map<@Size(max=60) String, @NotNull @Size(max=20000) String> fields,
                        @NotNull @Size(max=200) List<@NotBlank @Size(max=100) String> selected,
                        @Size(max=30) List<@NotNull @Valid Subtopic> subtopics,
                        @Size(max=10) List<@NotNull @Valid Table> tables,
                        @Size(max=40) List<@NotNull @Valid Check> checks,
                        @Size(max=30) List<@NotNull @Size(max=20000) String> texts,
                        @Size(max=30) List<@NotBlank @Size(max=60) String> hiddenFields) {}
    public record Subtopic(@NotBlank @Size(max=60) String key, @NotBlank @Size(max=160) String title,
                           @NotNull @Size(max=20000) String text,
                           @Size(max=10) List<@NotNull @Valid Table> tables,
                           @Size(max=40) List<@NotNull @Valid Check> checks,
                           @Size(max=30) List<@NotNull @Size(max=20000) String> texts,
                           Boolean hideText) {
        public Subtopic {
            hideText = Boolean.TRUE.equals(hideText);
        }
    }
    public record Table(@Size(max=120) String title,
                        @NotNull @Size(min=1,max=8) List<@NotNull @Size(max=120) String> columns,
                        @NotNull @Size(max=40) List<@NotNull @Size(min=1,max=8) List<@NotNull @Size(max=1000) String>> rows) {
        @JsonIgnore @AssertTrue public boolean isRectangular() {
            return columns == null || rows == null || rows.stream().allMatch(row -> row != null && row.size() == columns.size());
        }
    }
    public record Check(@NotNull @Size(max=500) String label, boolean checked) {}
    public record Document(@Min(0) @Max(9223372036854775806L) long version, @NotNull @Size(max=50) List<@NotNull @Valid Topic> topics) {}
    public record SavedVersion(UUID id, int ano, int semestre, OffsetDateTime criadoEm, OffsetDateTime expiraEm) {}
    private UUID authorize(UUID childId, int ano, int semestre, Authentication auth) {
        UUID userId = CurrentUser.id(auth);
        acesso.requireProfessional(childId, userId);
        if (ano < 2000 || ano > 2200 || semestre < 1 || semestre > 2)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Período inválido.");
        return userId;
    }
    private String scope(UUID id, int ano, int semestre) {
        return id + ":" + ano + ":" + semestre;
    }

    @GetMapping
    public Document get(@PathVariable UUID childId, @RequestParam int ano, @RequestParam int semestre, Authentication auth) {
        UUID userId = authorize(childId, ano, semestre, auth);
        String scope = scope(childId, ano, semestre);
        return jdbc.sql("""
                SELECT conteudo, versao FROM rascunhos_pei
                WHERE crianca_id=:id AND usuario_id=:user AND ano=:ano AND semestre=:sem
                """).param("id", childId).param("user", userId).param("ano", ano).param("sem", semestre)
            .query((rs, row) -> readDocument(rs.getLong("versao"), rs.getString("conteudo"),
                "rascunhos_pei.conteudo", scope + ":" + userId))
            .optional().orElseGet(() -> legacyDraft(childId, ano, semestre));
    }

    private Document legacyDraft(UUID childId, int ano, int semestre) {
        return jdbc.sql("SELECT conteudo::text, versao FROM documentos_pei WHERE crianca_id=:id AND ano=:ano AND semestre=:sem")
            .param("id", childId).param("ano", ano).param("sem", semestre)
            .query((rs, row) -> readDocument(0, rs.getString("conteudo"),
                "documentos_pei.conteudo", scope(childId, ano, semestre)))
            .optional().orElse(new Document(0, List.of()));
    }

    private Document readDocument(long version, String content, String context, String scope) {
        return new Document(version, Arrays.asList(mapper.readValue(encryption.decode(content, context, scope), Topic[].class)));
    }
    @PutMapping
    public Document save(@PathVariable UUID childId, @RequestParam int ano, @RequestParam int semestre,
                         @Valid @RequestBody Document document, Authentication auth) {
        UUID userId = authorize(childId, ano, semestre, auth);
        if (document.topics().stream().map(Topic::key).distinct().count() != document.topics().size())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Partes duplicadas.");
        String json = mapper.writeValueAsString(document.topics());
        if (json.length() > 500000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Documento muito extenso.");
        String sql = document.version() == 0
            ? "INSERT INTO rascunhos_pei(crianca_id,usuario_id,ano,semestre,conteudo) VALUES(:id,:user,:ano,:sem,:json) ON CONFLICT DO NOTHING"
            : "UPDATE rascunhos_pei SET conteudo=:json,versao=versao+1,atualizado_em=now() WHERE crianca_id=:id AND usuario_id=:user AND ano=:ano AND semestre=:sem AND versao=:version";
        var query = jdbc.sql(sql).param("id", childId).param("user", userId).param("ano", ano).param("sem", semestre)
            .param("json", encryption.encode(json, "rascunhos_pei.conteudo", scope(childId, ano, semestre) + ":" + userId));
        if (document.version() > 0) query.param("version", document.version());
        if (query.update() != 1) throw new ResponseStatusException(HttpStatus.CONFLICT,
            "Seu PEI foi atualizado em outra aba ou dispositivo. Copie suas alterações antes de recarregar.");
        return new Document(document.version()+1, document.topics());
    }

    @GetMapping("/versoes")
    public List<SavedVersion> versions(@PathVariable UUID childId, Authentication auth) {
        UUID user = CurrentUser.id(auth);
        acesso.requireProfessional(childId, user);
        return jdbc.sql("""
            SELECT id, ano, semestre, criado_em, expira_em FROM versoes_pei
            WHERE crianca_id=:id AND usuario_id=:user AND expira_em>now()
            ORDER BY criado_em DESC
            """).param("id", childId).param("user", user).query(SavedVersion.class).list();
    }

    @PostMapping("/versoes")
    @ResponseStatus(HttpStatus.CREATED)
    public SavedVersion publish(@PathVariable UUID childId, @RequestParam int ano, @RequestParam int semestre,
                                @RequestParam long versao, Authentication auth) {
        UUID user = authorize(childId, ano, semestre, auth);
        return jdbc.sql("""
            INSERT INTO versoes_pei (id, crianca_id, usuario_id, ano, semestre, conteudo)
            SELECT :snapshot, crianca_id, usuario_id, ano, semestre, conteudo FROM rascunhos_pei
            WHERE crianca_id=:id AND usuario_id=:user AND ano=:ano AND semestre=:sem AND versao=:version
            RETURNING id, ano, semestre, criado_em, expira_em
            """).param("snapshot", UUID.randomUUID()).param("id", childId).param("user", user)
            .param("ano", ano).param("sem", semestre).param("version", versao)
            .query(SavedVersion.class).optional().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.CONFLICT, "O rascunho mudou. Salve a versão novamente."));
    }

    @GetMapping("/versoes/{versionId}")
    public ResponseEntity<Document> version(@PathVariable UUID childId, @PathVariable UUID versionId, Authentication auth) {
        UUID user = CurrentUser.id(auth);
        acesso.requireProfessional(childId, user);
        var result = jdbc.sql("""
            SELECT ano, semestre, conteudo FROM versoes_pei
            WHERE id=:version AND crianca_id=:id AND usuario_id=:user AND expira_em>now()
            """).param("version", versionId).param("id", childId).param("user", user)
            .query((rs, row) -> readDocument(0, rs.getString("conteudo"), "rascunhos_pei.conteudo",
                scope(childId, rs.getInt("ano"), rs.getInt("semestre")) + ":" + user))
            .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Versão indisponível."));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

    @DeleteMapping("/versoes/{versionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteVersion(@PathVariable UUID childId, @PathVariable UUID versionId, Authentication auth) {
        UUID user = CurrentUser.id(auth);
        acesso.requireProfessional(childId, user);
        int removed = jdbc.sql("""
            DELETE FROM versoes_pei WHERE id=:version AND crianca_id=:id AND usuario_id=:user AND expira_em>now()
            """).param("version", versionId).param("id", childId).param("user", user).update();
        if (removed == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Versão indisponível.");
    }

    @Scheduled(fixedDelay = 3600000)
    public void removeExpiredVersions() {
        jdbc.sql("DELETE FROM versoes_pei WHERE expira_em <= now()").update();
    }
}
