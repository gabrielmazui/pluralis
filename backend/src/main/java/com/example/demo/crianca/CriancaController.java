package com.example.demo.crianca;

import com.example.demo.security.DataEncryption;
import com.example.demo.shared.CurrentUser;
import com.example.demo.upload.FotosEnviadas;
import com.example.demo.shared.validation.NotOlderThan;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import jakarta.annotation.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/criancas")
public class CriancaController {
    private final JdbcClient jdbc;
    private final DataEncryption encryption;
    private final AcessoCriancaService acesso;

    public CriancaController(JdbcClient jdbc, AcessoCriancaService acesso, DataEncryption encryption) {
        this.jdbc = jdbc;
        this.encryption = encryption;
        this.acesso = acesso;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public CriancaResponse create(@Valid @RequestBody CriancaRequest request, Authentication auth) {
        UUID userId = CurrentUser.id(auth);
        String type = jdbc.sql("SELECT tipo_usuario FROM usuarios WHERE id = :id AND ativo AND excluido_em IS NULL FOR UPDATE")
            .param("id", userId).query(String.class).optional()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Conta indisponível"));
        validateRelationship(request.relacaoResponsavel(), request.descricaoRelacao(), type);
        if (request.fotoUrl() != null) FotosEnviadas.validar(jdbc, request.fotoUrl(), null, userId);
        UUID childId = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO criancas (id, nome, data_nascimento, observacoes, foto_url, criado_por_id)
                VALUES (:id, :nome, :nascimento, :observacoes, :fotoUrl, :userId)
                """)
            .param("id", childId).param("nome", encryption.encode(request.nome().trim(), "criancas.nome", childId))
            .param("nascimento", encryption.encode(request.dataNascimento() == null ? null : request.dataNascimento().toString(), "criancas.data_nascimento", childId)).param("observacoes", encryption.encode(request.observacoes(), "criancas.observacoes", childId))
            .param("fotoUrl", request.fotoUrl()).param("userId", userId).update();
        jdbc.sql("""
                INSERT INTO equipe_crianca
                    (crianca_id, usuario_id, papel, funcao_profissional,
                     relacao_responsavel, descricao_relacao, pode_ver_chat,
                     pode_gerenciar_membros, pode_editar_crianca, coordenador, adicionado_por_id)
                VALUES (:childId, :userId, :papel, NULL, :relacao, :descricaoRelacao,
                        :chat, true, true, true, :userId)
                """)
            .param("childId", childId).param("userId", userId)
            .param("papel", type)
            .param("relacao", "responsavel".equals(type) ? request.relacaoResponsavel() : null)
            .param("descricaoRelacao", "responsavel".equals(type)
                ? trimmedOrNull(request.descricaoRelacao()) : null)
            .param("chat", true).update();
        return get(childId, auth);
    }

    @GetMapping
    public List<CriancaResponse> list(Authentication auth) {
        return jdbc.sql("""
                SELECT c.id, c.nome, c.data_nascimento, c.foto_url, c.observacoes,
                       c.diagnostico, c.cid_10 AS cid10,
                       ec.papel, ec.pode_publicar, ec.pode_comentar, ec.pode_ver_chat,
                       (ec.pode_gerenciar_membros OR ec.coordenador OR ec.administrador) AS pode_gerenciar_membros,
                       (ec.pode_editar_crianca OR ec.coordenador OR ec.administrador) AS pode_editar_crianca,
                       ec.coordenador, ec.administrador, ec.relacao_responsavel, ec.descricao_relacao,
                       c.criado_em
                FROM criancas c JOIN equipe_crianca ec ON ec.crianca_id = c.id
                WHERE ec.usuario_id = :userId AND ec.status = 'ativo'
                  AND c.ativo = true AND c.excluido_em IS NULL
                """)
            .param("userId", CurrentUser.id(auth)).query(StoredChild.class).list().stream().map(this::decode)
            .sorted(java.util.Comparator.comparing(CriancaResponse::nome,
                java.text.Collator.getInstance(java.util.Locale.forLanguageTag("pt-BR")))).toList();
    }

    @PutMapping("/{childId}")
    @Transactional
    public CriancaResponse update(@PathVariable UUID childId,
                                  @Valid @RequestBody CriancaUpdateRequest request,
                                  Authentication auth) {
        UUID userId = CurrentUser.id(auth);
        var member = acesso.requireMember(childId, userId);
        if (!member.podeEditarCrianca()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Você não pode editar esta criança");
        }
        if (request.fotoUrl() != null && request.fotoUrl().startsWith("/api/uploads/")) {
            FotosEnviadas.validar(jdbc, request.fotoUrl(), get(childId, auth).fotoUrl(), userId);
        }
        jdbc.sql("""
                UPDATE criancas SET
                    nome = :nome,
                    data_nascimento = :nascimento,
                    foto_url = :fotoUrl,
                    observacoes = :observacoes,
                    diagnostico = :diagnostico,
                    cid_10 = :cid10
                WHERE id = :id
                """)
            .param("id", childId)
            .param("nome", encryption.encode(request.nome() != null ? request.nome().trim() : null, "criancas.nome", childId))
            .param("nascimento", encryption.encode(request.dataNascimento() == null ? null : request.dataNascimento().toString(), "criancas.data_nascimento", childId))
            .param("fotoUrl", request.fotoUrl())
            .param("observacoes", encryption.encode(request.observacoes(), "criancas.observacoes", childId))
            .param("diagnostico", encryption.encode(request.diagnostico(), "criancas.diagnostico", childId))
            .param("cid10", encryption.encode(request.cid10(), "criancas.cid_10", childId))
            .update();
        return get(childId, auth);
    }

    @GetMapping("/{childId}")
    public CriancaResponse get(@PathVariable UUID childId, Authentication auth) {
        UUID userId = CurrentUser.id(auth);
        acesso.requireMember(childId, userId);
        return decode(jdbc.sql("""
                SELECT c.id, c.nome, c.data_nascimento, c.foto_url, c.observacoes,
                       c.diagnostico, c.cid_10 AS cid10,
                       ec.papel, ec.pode_publicar, ec.pode_comentar, ec.pode_ver_chat,
                       (ec.pode_gerenciar_membros OR ec.coordenador OR ec.administrador) AS pode_gerenciar_membros,
                       (ec.pode_editar_crianca OR ec.coordenador OR ec.administrador) AS pode_editar_crianca,
                       ec.coordenador, ec.administrador, ec.relacao_responsavel, ec.descricao_relacao,
                       c.criado_em
                FROM criancas c JOIN equipe_crianca ec ON ec.crianca_id = c.id
                WHERE c.id = :childId AND ec.usuario_id = :userId
                """)
            .param("childId", childId).param("userId", userId)
            .query(StoredChild.class).single());
    }

    @GetMapping("/convites")
    public List<ConviteResponse> convites(Authentication auth) {
        return jdbc.sql("""
            SELECT c.id, c.nome, u.nome AS convidado_por
            FROM equipe_crianca e JOIN criancas c ON c.id = e.crianca_id
            JOIN usuarios u ON u.id = e.adicionado_por_id
            WHERE e.usuario_id = :user AND e.status = 'convidado' AND c.ativo AND c.excluido_em IS NULL
            """).param("user", CurrentUser.id(auth)).query((rs, row) -> {
                UUID id = rs.getObject("id", UUID.class);
                return new ConviteResponse(id, encryption.decode(rs.getString("nome"), "criancas.nome", id),
                    rs.getString("convidado_por"));
            }).list();
    }

    @PutMapping("/convites/{childId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void responder(@PathVariable UUID childId, @Valid @RequestBody ConviteDecision decision, Authentication auth) {
        UUID userId = CurrentUser.id(auth);
        jdbc.sql("""
            SELECT c.id FROM criancas c
            WHERE c.id = :child AND c.ativo AND c.excluido_em IS NULL
              AND EXISTS (SELECT 1 FROM equipe_crianca e WHERE e.crianca_id = c.id
                          AND e.usuario_id = :user AND e.status = 'convidado')
            FOR UPDATE OF c
            """).param("child", childId).param("user", userId).query(UUID.class).optional()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Convite indisponível"));
        int changed = jdbc.sql("""
            UPDATE equipe_crianca SET status = :status
            WHERE crianca_id = :child AND usuario_id = :user AND status = 'convidado'
              AND EXISTS (SELECT 1 FROM criancas c WHERE c.id = :child AND c.ativo AND c.excluido_em IS NULL)
            """).param("status", decision.aceitar() ? "ativo" : "inativo")
            .param("child", childId).param("user", userId).update();
        if (changed == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Convite indisponível");
    }

    public record ConviteResponse(UUID id, String nome, String convidadoPor) {}
    public record ConviteDecision(@jakarta.validation.constraints.NotNull Boolean aceitar) {}

    @GetMapping("/{childId}/membros")
    public List<MembroResponse> members(@PathVariable UUID childId, Authentication auth) {
        acesso.requireMember(childId, CurrentUser.id(auth));
        return jdbc.sql("""
                SELECT u.id, u.nome, u.tipo_usuario, u.especialidade, u.foto_url,
                       ec.papel, ec.funcao_profissional, ec.relacao_responsavel,
                       ec.descricao_funcao, ec.descricao_relacao,
                       (ec.pode_gerenciar_membros OR ec.coordenador OR ec.administrador) AS pode_gerenciar_membros,
                       ec.coordenador, ec.administrador, ec.status
                FROM equipe_crianca ec JOIN usuarios u ON u.id = ec.usuario_id
                WHERE ec.crianca_id = :childId AND ec.status <> 'inativo'
                  AND u.excluido_em IS NULL ORDER BY u.nome
                """)
            .param("childId", childId).query(MembroResponse.class).list();
    }

    @PostMapping("/{childId}/membros")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public MembroResponse addMember(@PathVariable UUID childId,
                                    @Valid @RequestBody AddMemberRequest request,
                                    Authentication auth) {
        UUID actorId = CurrentUser.id(auth);
        var actor = memberForTeamChange(childId, actorId);
        if (!actor.podeGerenciarMembros()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Você não pode adicionar membros");
        }
        var members = jdbc.sql("""
                SELECT id, tipo_usuario FROM usuarios
                WHERE lower(email) = lower(:email) AND ativo = true AND excluido_em IS NULL
                  AND tipo_usuario = COALESCE(:tipo, tipo_usuario)
                """)
            .param("email", request.email().trim()).param("tipo", request.papel())
            .query((rs, row) -> new UsuarioTipo(
                rs.getObject("id", UUID.class), rs.getString("tipo_usuario")))
            .list();
        if (members.size() > 1) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
            "Este e-mail tem duas contas. Escolha qual delas convidar.");
        var member = members.stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuário não encontrado"));
        boolean professional = "profissional".equals(member.tipo());
        if (request.papel() != null && !member.tipo().equals(request.papel())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "O papel informado não corresponde ao tipo da conta");
        }
        validateMemberDetails(request, professional);
        boolean targetIsCreator = jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM criancas
                    WHERE id = :childId AND criado_por_id = :userId
                )
                """)
            .param("childId", childId).param("userId", member.id())
            .query(Boolean.class).single();
        boolean canManageMembers = targetIsCreator || !professional;
        int invited = jdbc.sql("""
                INSERT INTO equipe_crianca
                    (crianca_id, usuario_id, papel, funcao_profissional, relacao_responsavel,
                     descricao_funcao, descricao_relacao, pode_ver_chat,
                     pode_gerenciar_membros, status, adicionado_por_id)
                VALUES (:childId, :userId, :papel, :funcao, :relacao,
                        :descricaoFuncao, :descricaoRelacao, :chat,
                        :gerencia, 'convidado', :actorId)
                ON CONFLICT (crianca_id, usuario_id) DO UPDATE SET
                    papel = EXCLUDED.papel,
                    funcao_profissional = EXCLUDED.funcao_profissional,
                    relacao_responsavel = EXCLUDED.relacao_responsavel,
                    descricao_funcao = EXCLUDED.descricao_funcao,
                    descricao_relacao = EXCLUDED.descricao_relacao,
                    pode_ver_chat = EXCLUDED.pode_ver_chat,
                    pode_gerenciar_membros = EXCLUDED.pode_gerenciar_membros,
                    status = 'convidado', administrador = false,
                    adicionado_por_id = EXCLUDED.adicionado_por_id
                WHERE equipe_crianca.status = 'inativo'
                """)
            .param("childId", childId).param("userId", member.id())
            .param("papel", member.tipo())
            .param("funcao", professional ? request.funcaoProfissional() : null)
            .param("relacao", professional ? null : request.relacaoResponsavel())
            .param("descricaoFuncao", professional ? trimmedOrNull(request.descricaoFuncao()) : null)
            .param("descricaoRelacao", professional ? null : trimmedOrNull(request.descricaoRelacao()))
            .param("chat", true).param("gerencia", canManageMembers)
            .param("actorId", actorId).update();
        if (invited == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Usuário já possui vínculo ou convite");
        return jdbc.sql("""
                SELECT u.id, u.nome, u.tipo_usuario, u.especialidade, u.foto_url,
                       ec.papel, ec.funcao_profissional, ec.relacao_responsavel,
                       ec.descricao_funcao, ec.descricao_relacao,
                       (ec.pode_gerenciar_membros OR ec.coordenador OR ec.administrador) AS pode_gerenciar_membros,
                       ec.coordenador, ec.administrador, ec.status
                FROM equipe_crianca ec JOIN usuarios u ON u.id = ec.usuario_id
                WHERE ec.crianca_id = :childId AND u.id = :userId
                """)
            .param("childId", childId).param("userId", member.id())
            .query(MembroResponse.class).single();
    }

    @PutMapping("/{childId}/membros/{memberId}/administrador")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void setAdministrator(@PathVariable UUID childId, @PathVariable UUID memberId,
                                  @Valid @RequestBody AdministratorRequest request, Authentication auth) {
        var actor = memberForTeamChange(childId, CurrentUser.id(auth));
        if (!actor.coordenador()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Somente o coordenador pode definir administradores");
        }
        var target = acesso.requireMember(childId, memberId);
        if (target.coordenador()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "O coordenador já tem as permissões de administração");
        }
        jdbc.sql("""
                UPDATE equipe_crianca SET administrador = :administrator
                WHERE crianca_id = :childId AND usuario_id = :memberId
                """).param("administrator", request.administrador())
            .param("childId", childId).param("memberId", memberId).update();
    }

    @DeleteMapping("/{childId}/membros/{memberId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void removeMember(@PathVariable UUID childId, @PathVariable UUID memberId,
                             Authentication auth) {
        var actor = memberForTeamChange(childId, CurrentUser.id(auth));
        if (!actor.podeModerar()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Você não pode remover membros");
        }
        var role = jdbc.sql("""
                SELECT coordenador, administrador FROM equipe_crianca
                WHERE crianca_id = :childId AND usuario_id = :memberId AND status <> 'inativo'
                """)
            .param("childId", childId).param("memberId", memberId)
            .query(TeamAuthority.class).optional()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Membro não encontrado"));
        if (role.coordenador()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "O coordenador deve transferir a coordenação antes de sair");
        }
        if (role.administrador() && !actor.coordenador()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Somente o coordenador pode remover um administrador");
        }
        boolean creator = jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM criancas
                    WHERE id = :childId AND criado_por_id = :memberId
                )
                """)
            .param("childId", childId).param("memberId", memberId)
            .query(Boolean.class).single();
        if (creator) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "O criador da criança não pode ser removido");
        }
        int updated = jdbc.sql("""
                UPDATE equipe_crianca SET status = 'inativo', administrador = false
                WHERE crianca_id = :childId AND usuario_id = :memberId AND status <> 'inativo'
                """)
            .param("childId", childId).param("memberId", memberId).update();
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Membro não encontrado");
        }
    }

    @PostMapping("/{childId}/sair")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void leaveChild(@PathVariable UUID childId,
                           @Valid @RequestBody LeaveChildRequest request,
                           Authentication auth) {
        UUID userId = CurrentUser.id(auth);
        var member = memberForTeamChange(childId, userId);
        List<UsuarioTipo> otherMembers = jdbc.sql("""
                SELECT u.id, u.tipo_usuario
                FROM equipe_crianca ec
                JOIN usuarios u ON u.id = ec.usuario_id
                WHERE ec.crianca_id = :childId AND ec.usuario_id <> :userId
                  AND ec.status = 'ativo' AND u.ativo = true AND u.excluido_em IS NULL
                """)
            .param("childId", childId).param("userId", userId)
            .query((rs, row) -> new UsuarioTipo(
                rs.getObject("id", UUID.class), rs.getString("tipo_usuario")))
            .list();

        if (otherMembers.isEmpty()) {
            if (!request.confirmarExclusao()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Ao sair, a criança será excluída do sistema. Confirme a exclusão para continuar");
            }
            jdbc.sql("""
                    UPDATE criancas
                    SET ativo = false, excluido_em = CURRENT_TIMESTAMP
                    WHERE id = :childId
                    """).param("childId", childId).update();
            jdbc.sql("""
                    UPDATE equipe_crianca SET status = 'inativo', administrador = false
                    WHERE crianca_id = :childId
                    """).param("childId", childId).update();
            return;
        }

        boolean coordinator = member.coordenador();
        if (coordinator) {
            if (request.novoCoordenadorId() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Escolha outro profissional para assumir a coordenação");
            }
            boolean eligible = otherMembers.stream().anyMatch(candidate ->
                candidate.id().equals(request.novoCoordenadorId()));
            if (!eligible) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "O novo coordenador deve ser outro membro ativo da equipe");
            }
            jdbc.sql("SELECT id FROM usuarios WHERE id = :id AND ativo AND excluido_em IS NULL FOR UPDATE")
                .param("id", request.novoCoordenadorId()).query(UUID.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "O novo coordenador está indisponível"));
            jdbc.sql("""
                    UPDATE equipe_crianca
                    SET coordenador = false
                    WHERE crianca_id = :childId AND usuario_id = :userId
                    """)
                .param("childId", childId)
                .param("userId", userId).update();
            jdbc.sql("""
                    UPDATE equipe_crianca
                    SET coordenador = true, administrador = false, pode_gerenciar_membros = true
                    WHERE crianca_id = :childId AND usuario_id = :newCoordinatorId
                    """)
                .param("childId", childId)
                .param("newCoordinatorId", request.novoCoordenadorId()).update();
            jdbc.sql("""
                    UPDATE criancas SET criado_por_id = :newCoordinatorId
                    WHERE id = :childId AND criado_por_id = :userId
                    """)
                .param("childId", childId).param("userId", userId)
                .param("newCoordinatorId", request.novoCoordenadorId()).update();
        } else {
            jdbc.sql("""
                    UPDATE criancas SET criado_por_id = NULL
                    WHERE id = :childId AND criado_por_id = :userId
                    """)
                .param("childId", childId).param("userId", userId).update();
        }

        jdbc.sql("""
                UPDATE equipe_crianca SET status = 'inativo', administrador = false
                WHERE crianca_id = :childId AND usuario_id = :userId
                """)
            .param("childId", childId).param("userId", userId).update();
    }

    private AcessoCriancaService.Vinculo memberForTeamChange(UUID childId, UUID userId) {
        jdbc.sql("""
                SELECT c.id FROM criancas c WHERE c.id = :childId AND c.ativo AND c.excluido_em IS NULL
                AND EXISTS (SELECT 1 FROM equipe_crianca e WHERE e.crianca_id = c.id
                    AND e.usuario_id = :userId AND e.status = 'ativo')
                FOR UPDATE OF c
                """).param("childId", childId).param("userId", userId).query(UUID.class).optional()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Criança não encontrada"));
        return acesso.requireMember(childId, userId);
    }

    @PutMapping("/{childId}/meu-vinculo")
    @Transactional
    public CriancaResponse updateMyRelationship(@PathVariable UUID childId,
                                                @Valid @RequestBody MeuVinculoRequest request,
                                                Authentication auth) {
        UUID userId = CurrentUser.id(auth);
        var member = acesso.requireMember(childId, userId);
        if (member.profissional()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Apenas responsáveis possuem parentesco com a criança");
        }
        validateRelationship(request.relacaoResponsavel(), request.descricaoRelacao(), "responsavel");
        jdbc.sql("""
                UPDATE equipe_crianca
                SET relacao_responsavel = :relacao, descricao_relacao = :descricao
                WHERE crianca_id = :childId AND usuario_id = :userId AND status = 'ativo'
                """)
            .param("childId", childId).param("userId", userId)
            .param("relacao", request.relacaoResponsavel())
            .param("descricao", trimmedOrNull(request.descricaoRelacao())).update();
        return get(childId, auth);
    }

    private void validateMemberDetails(AddMemberRequest request, boolean professional) {
        if (professional && request.relacaoResponsavel() != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Profissionais não podem ter parentesco informado");
        }
        if (!professional && (request.funcaoProfissional() != null || request.descricaoFuncao() != null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Responsáveis não podem ter função profissional informada");
        }
        if ("outro".equals(request.relacaoResponsavel())
            && trimmedOrNull(request.descricaoRelacao()) == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Descreva o parentesco quando a opção Outro for selecionada");
        }
        if (!"outro".equals(request.relacaoResponsavel())
            && trimmedOrNull(request.descricaoRelacao()) != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "A descrição do parentesco só pode ser usada com a opção Outro");
        }
    }

    private String trimmedOrNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private void validateRelationship(String relationship, String description, String userType) {
        if ("profissional".equals(userType)
            && (relationship != null || trimmedOrNull(description) != null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Profissionais não podem informar parentesco");
        }
        if ("outro".equals(relationship) && trimmedOrNull(description) == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Descreva o parentesco quando a opção Outro for selecionada");
        }
        if (!"outro".equals(relationship) && trimmedOrNull(description) != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "A descrição do parentesco só pode ser usada com a opção Outro");
        }
    }

    public record CriancaRequest(@NotBlank @Size(max = 255) String nome,
                                 @PastOrPresent(message = "não pode estar no futuro")
                                 @NotOlderThan(years = 100, message = "a idade não pode ser maior que 100 anos")
                                 LocalDate dataNascimento,
                                 @Size(max = 5000) String observacoes,
                                 @Nullable @Pattern(regexp = "mae|pai|outro") String relacaoResponsavel,
                                 @Size(max = 150) String descricaoRelacao,
                                 @Pattern(regexp = "/api/uploads/[^/]+") @Size(max = 1000) String fotoUrl) {
        public CriancaRequest(String nome, LocalDate nascimento, String observacoes, String relacao, String descricao) {
            this(nome, nascimento, observacoes, relacao, descricao, null);
        }
    }
    public record CriancaUpdateRequest(@Size(max = 255) String nome,
                                       @PastOrPresent(message = "não pode estar no futuro")
                                       @NotOlderThan(years = 100, message = "a idade não pode ser maior que 100 anos")
                                       LocalDate dataNascimento,
                                       @Size(max = 1000) String fotoUrl,
                                       @Size(max = 5000) String observacoes,
                                       @Size(max = 255) String diagnostico,
                                       @Size(max = 20) String cid10) {}
    public record AddMemberRequest(
        @NotBlank String email,
        @Pattern(regexp = "profissional|responsavel") String papel,
        @Nullable @Pattern(regexp = "professor|terapeuta|outro") String funcaoProfissional,
        @Nullable @Pattern(regexp = "mae|pai|outro") String relacaoResponsavel,
        @Size(max = 150) String descricaoFuncao,
        @Size(max = 150) String descricaoRelacao) {}
    public record LeaveChildRequest(UUID novoCoordenadorId, boolean confirmarExclusao) {}
    public record MeuVinculoRequest(
        @Nullable @Pattern(regexp = "mae|pai|outro") String relacaoResponsavel,
        @Size(max = 150) String descricaoRelacao) {}
    private CriancaResponse decode(StoredChild row) {
        UUID id = row.id();
        String birth = encryption.decode(row.dataNascimento(), "criancas.data_nascimento", id);
        return new CriancaResponse(id, encryption.decode(row.nome(), "criancas.nome", id),
            birth == null ? null : LocalDate.parse(birth), row.fotoUrl(),
            encryption.decode(row.observacoes(), "criancas.observacoes", id),
            encryption.decode(row.diagnostico(), "criancas.diagnostico", id),
            encryption.decode(row.cid10(), "criancas.cid_10", id), row.papel(),
            row.podePublicar(), row.podeComentar(), row.podeVerChat(), row.podeGerenciarMembros(),
            row.podeEditarCrianca(), row.coordenador(), row.administrador(), row.relacaoResponsavel(), row.descricaoRelacao(), row.criadoEm());
    }

    private record StoredChild(UUID id, String nome, String dataNascimento, String fotoUrl,
                               String observacoes, String diagnostico, String cid10,
                               String papel, boolean podePublicar, boolean podeComentar,
                               boolean podeVerChat, boolean podeGerenciarMembros, boolean podeEditarCrianca,
                               boolean coordenador, boolean administrador, String relacaoResponsavel, String descricaoRelacao,
                               OffsetDateTime criadoEm) {}

    public record CriancaResponse(UUID id, String nome, LocalDate dataNascimento, String fotoUrl,
                                  String observacoes, String diagnostico, String cid10,
                                  String papel, boolean podePublicar, boolean podeComentar,
                                  boolean podeVerChat, boolean podeGerenciarMembros,
                                  boolean podeEditarCrianca, boolean coordenador, boolean administrador,
                                  String relacaoResponsavel, String descricaoRelacao,
                                  OffsetDateTime criadoEm) {}
    public record MembroResponse(UUID id, String nome, String tipoUsuario, String especialidade,
                                 String fotoUrl, String papel, String funcaoProfissional,
                                 String relacaoResponsavel, String descricaoFuncao,
                                 String descricaoRelacao, boolean podeGerenciarMembros,
                                 boolean coordenador, boolean administrador, String status) {}
    public record AdministratorRequest(@jakarta.validation.constraints.NotNull Boolean administrador) {}
    private record TeamAuthority(boolean coordenador, boolean administrador) {}
    private record UsuarioTipo(UUID id, String tipo) {}
}
