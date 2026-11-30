package com.example.demo.pei;

import com.example.demo.crianca.AcessoCriancaService;
import com.example.demo.security.DataEncryption;
import com.example.demo.shared.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.ObjectMapper;
import java.util.*;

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
                        @NotNull @Size(max=200) List<@NotBlank @Size(max=100) String> selected) {}
    public record Document(@Min(0) @Max(9223372036854775806L) long version, @NotNull @Size(max=50) List<@NotNull @Valid Topic> topics) {}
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
}
