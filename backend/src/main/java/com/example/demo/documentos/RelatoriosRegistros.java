package com.example.demo.documentos;

import com.example.demo.crianca.AcessoCriancaService;
import com.example.demo.security.DataEncryption;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Service
public class RelatoriosRegistros {
    private static final Logger log = LoggerFactory.getLogger(RelatoriosRegistros.class);
    private static final String CONTEXT = "relatorios_registros.resultado";
    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
    private static final int MAX_RECORDS = 1000;
    private static final int AI_SAMPLE = 48;
    private final JdbcClient jdbc;
    private final AcessoCriancaService acesso;
    private final DataEncryption encryption;
    private final ObjectMapper mapper;
    private final RelatorioIa ai;
    private final int retentionDays;

    public RelatoriosRegistros(JdbcClient jdbc, AcessoCriancaService acesso, DataEncryption encryption,
                               ObjectMapper mapper, RelatorioIa ai, @Value("${app.report.retention-days}") int retentionDays) {
        this.jdbc = jdbc;
        this.acesso = acesso;
        this.encryption = encryption;
        this.mapper = mapper;
        this.ai = ai;
        this.retentionDays = Math.clamp(retentionDays, 1, 365);
    }

    public Listagem list(UUID child, UUID user) {
        var member = acesso.requireProfessional(child, user);
        var reports = jdbc.sql("""
            SELECT r.id, r.meses, r.inicio, r.fim, r.expira_em, r.estado, r.erro,
                   COALESCE(u.nome, 'Usuário removido') AS criado_por
            FROM relatorios_registros r LEFT JOIN usuarios u ON u.id = r.criado_por_id
            WHERE r.crianca_id = :child AND r.expira_em > now()
            ORDER BY r.fim DESC
            """).param("child", child).query(Resumo.class).list();
        return new Listagem(member.podeModerar(), ai.enabled(), retentionDays, reports);
    }

    public UUID request(UUID child, UUID user, int months, boolean useAi) {
        requireModerator(child, user);
        if (useAi && !ai.enabled()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A IA online está desativada.");
        UUID id = UUID.randomUUID();
        var now = ZonedDateTime.now(ZONE);
        int inserted = jdbc.sql("""
            INSERT INTO relatorios_registros (id, crianca_id, criado_por_id, meses, inicio, fim, expira_em, estado, usar_ia)
            VALUES (:id, :child, :user, :months, :start, :end, :expires, 'pendente', :ai)
            ON CONFLICT DO NOTHING
            """).param("id", id).param("child", child).param("user", user).param("months", months)
            .param("start", now.minusMonths(months).toOffsetDateTime()).param("end", now.toOffsetDateTime())
            .param("expires", now.plusDays(retentionDays).toOffsetDateTime()).param("ai", useAi).update();
        if (inserted == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Já há um relatório sendo gerado nesta equipe.");
        return id;
    }

    public Documento get(UUID child, UUID report, UUID user) {
        acesso.requireProfessional(child, user);
        return jdbc.sql("""
            SELECT r.inicio, r.fim, r.resultado, COALESCE(u.nome, 'Usuário removido') AS criado_por
            FROM relatorios_registros r LEFT JOIN usuarios u ON u.id = r.criado_por_id
            WHERE r.id = :report AND r.crianca_id = :child AND r.expira_em > now() AND r.estado = 'pronto'
            """).param("report", report).param("child", child).query((rs, row) -> new Documento(
                rs.getObject("inicio", OffsetDateTime.class), rs.getObject("fim", OffsetDateTime.class),
                rs.getString("criado_por"),
                mapper.readValue(encryption.decode(rs.getString("resultado"), CONTEXT, report), Resultado.class)))
            .optional().orElseThrow(RelatoriosRegistros::notFound);
    }

    public void delete(UUID child, UUID report, UUID user) {
        requireModerator(child, user);
        int removed = jdbc.sql("DELETE FROM relatorios_registros WHERE crianca_id = :child AND id = :report")
            .param("child", child).param("report", report).update();
        if (removed == 0) throw notFound();
    }

    private void requireModerator(UUID child, UUID user) {
        if (!acesso.requireProfessional(child, user).podeModerar()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Só administradores ou coordenadores profissionais podem gerenciar relatórios.");
        }
    }

    @Scheduled(fixedDelay = 3000)
    public void processNext() {
        UUID attempt = UUID.randomUUID();
        jdbc.sql("""
            WITH next_job AS (
                SELECT id FROM relatorios_registros
                WHERE expira_em > now() AND (estado = 'pendente' OR (estado = 'processando' AND prazo_tentativa <= now()))
                ORDER BY fim LIMIT 1 FOR UPDATE SKIP LOCKED
            )
            UPDATE relatorios_registros r SET estado = 'processando', tentativa_id = :attempt,
                prazo_tentativa = now() + interval '8 minutes'
            FROM next_job WHERE r.id = next_job.id
            RETURNING r.id, r.crianca_id, r.criado_por_id, r.inicio, r.fim, r.usar_ia
            """).param("attempt", attempt).query(Job.class).optional().ifPresent(job -> process(job, attempt));
    }

    @Scheduled(fixedDelay = 3600000)
    public void removeExpired() {
        jdbc.sql("DELETE FROM relatorios_registros WHERE expira_em <= now()").update();
    }

    private void process(Job job, UUID attempt) {
        try {
            if (job.criadoPorId() == null) {
                finish(job.id(), attempt, null, "O autor perdeu o acesso à equipe.");
                return;
            }
            requireModerator(job.criancaId(), job.criadoPorId());
            var sources = sources(job);
            if (sources.size() > MAX_RECORDS) {
                finish(job.id(), attempt, null, "Há mais de 1.000 registros neste período. Gere um relatório de um intervalo menor.");
                return;
            }
            int missingAudio = sources.stream().mapToInt(s -> (int) s.audios().stream().filter(a -> a.texto() == null).count()).sum();
            var summary = List.<RelatorioIa.Observation>of();
            int sampled = 0;
            String mode = "cronologico";
            if (job.usarIa()) {
                var sample = sample(sources.stream().filter(Fonte::hasText).toList());
                if (sample.isEmpty()) {
                    finish(job.id(), attempt, null, "O período não tem textos ou transcrições para resumir.");
                    return;
                }
                try {
                    sampled = sample.size();
                    summary = ai.summarize(sample);
                } catch (RuntimeException failure) {
                    log.warn("Resumo local indisponível ({})", failure.getClass().getSimpleName());
                }
                if (summary.isEmpty()) {
                    finish(job.id(), attempt, null, "A IA online não conseguiu gerar uma síntese. Tente novamente.");
                    return;
                }
                mode = "ia";
            }
            var data = new Resultado(mode, sampled, missingAudio, summary, sources);
            finish(job.id(), attempt, encryption.encode(mapper.writeValueAsString(data), CONTEXT, job.id()), null);
        } catch (ResponseStatusException failure) {
            finish(job.id(), attempt, null, "O autor perdeu a permissão de gerar relatórios.");
        } catch (RuntimeException failure) {
            log.warn("Falha ao montar relatório ({})", failure.getClass().getSimpleName());
            finish(job.id(), attempt, null, "Não foi possível gerar o relatório. Tente novamente.");
        }
    }

    private List<Fonte> sources(Job job) {
        var rows = jdbc.sql("""
            SELECT r.id, r.criado_em, r.conteudo,
                   COALESCE(u.nome, 'Usuário removido') AS autor
            FROM registros r LEFT JOIN usuarios u ON u.id = r.autor_id
            WHERE r.crianca_id = :child AND r.excluido_em IS NULL
              AND r.criado_em >= :start AND r.criado_em <= :end
            ORDER BY r.criado_em DESC, r.id DESC LIMIT :limit
            """).param("child", job.criancaId()).param("start", job.inicio()).param("end", job.fim())
            .param("limit", MAX_RECORDS + 1).query(SourceRow.class).list();
        if (rows.size() > MAX_RECORDS) return rows.stream()
            .map(r -> new Fonte(r.id(), "", "", "", List.of())).toList();
        if (rows.isEmpty()) return List.of();
        var ids = rows.stream().map(SourceRow::id).toList();
        var audio = jdbc.sql("""
            SELECT x.registro_id, a.id AS arquivo_id, t.texto
            FROM anexos x
            LEFT JOIN arquivos a ON a.url = x.url
            LEFT JOIN transcricoes_audio t ON t.arquivo_id = a.id AND t.estado = 'pronta'
            WHERE x.registro_id IN (:ids) AND x.tipo = 'audio'
            ORDER BY x.criado_em, x.id
            """).param("ids", ids).query(AudioRow.class).list().stream()
            .collect(Collectors.groupingBy(AudioRow::registroId));
        var result = new ArrayList<Fonte>(rows.size());
        for (var row : rows) {
            var audios = audio.getOrDefault(row.id(), List.of()).stream().map(a -> new Audio(
                a.texto() == null ? null : RelatorioIa.excerpt(
                    encryption.decode(a.texto(), "transcricoes_audio.texto", a.arquivoId()), 1800))).toList();
            result.add(new Fonte(row.id(), row.criadoEm().atZoneSameInstant(ZONE).toLocalDate().toString(),
                row.autor(), RelatorioIa.excerpt(encryption.decode(row.conteudo(), "registros.conteudo", row.id()), 1800), audios));
        }
        return result;
    }

    private List<Fonte> sample(List<Fonte> records) {
        if (records.size() <= AI_SAMPLE) return records;
        return IntStream.range(0, AI_SAMPLE)
            .mapToObj(i -> records.get(i * (records.size() - 1) / (AI_SAMPLE - 1))).toList();
    }

    private void finish(UUID id, UUID attempt, String result, String error) {
        jdbc.sql("""
            UPDATE relatorios_registros
            SET estado = :state, resultado = :result, erro = :error, tentativa_id = NULL, prazo_tentativa = NULL
            WHERE id = :id AND tentativa_id = :attempt
            """).param("state", error == null ? "pronto" : "falhou").param("result", result).param("error", error)
            .param("id", id).param("attempt", attempt).update();
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Relatório não encontrado ou indisponível.");
    }

    private record Job(UUID id, UUID criancaId, UUID criadoPorId, OffsetDateTime inicio, OffsetDateTime fim, boolean usarIa) {}
    private record SourceRow(UUID id, OffsetDateTime criadoEm, String conteudo, String autor) {}
    private record AudioRow(UUID registroId, UUID arquivoId, String texto) {}
    public record Audio(String texto) {}
    public record Fonte(UUID id, String data, String autor, String texto, List<Audio> audios) {
        boolean hasText() {
            return !texto.isBlank() || audios.stream().anyMatch(a -> a.texto() != null && !a.texto().isBlank());
        }
    }
    public record Resultado(String modo, int fontesResumidas, int audiosSemTranscricao,
                            List<RelatorioIa.Observation> observacoes, List<Fonte> fontes) {}
    public record Resumo(UUID id, int meses, OffsetDateTime inicio, OffsetDateTime fim, OffsetDateTime expiraEm,
                         String estado, String erro, String criadoPor) {}
    public record Listagem(boolean podeGerar, boolean iaDisponivel, int retencaoDias, List<Resumo> relatorios) {}
    public record Documento(OffsetDateTime inicio, OffsetDateTime fim, String criadoPor, Resultado resultado) {}
}
