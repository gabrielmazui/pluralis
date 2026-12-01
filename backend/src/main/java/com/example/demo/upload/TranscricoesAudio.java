package com.example.demo.upload;

import com.example.demo.security.DataEncryption;
import com.example.demo.security.EncryptedUploads;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.JdkClientHttpRequestFactory;

import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.UUID;

@Service
public class TranscricoesAudio {
    private static final Logger log = LoggerFactory.getLogger(TranscricoesAudio.class);
    private static final String CONTEXT = "transcricoes_audio.texto";
    private final JdbcClient jdbc;
    private final DataEncryption encryption;
    private final EncryptedUploads uploads;
    private final RestClient worker;

    public TranscricoesAudio(JdbcClient jdbc, DataEncryption encryption, EncryptedUploads uploads,
                              @Value("${app.transcription.url}") String workerUrl) {
        this.jdbc = jdbc;
        this.encryption = encryption;
        this.uploads = uploads;
        if (workerUrl.isBlank()) {
            worker = null;
        } else {
            var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5)).build();
            var requests = new JdkClientHttpRequestFactory(client);
            requests.setReadTimeout(Duration.ofMinutes(5));
            worker = RestClient.builder().baseUrl(workerUrl).requestFactory(requests).build();
        }
    }

    public Transcricao get(UUID audioId) {
        return jdbc.sql("SELECT estado, texto, motivo FROM transcricoes_audio WHERE arquivo_id = :id")
            .param("id", audioId).query((rs, row) -> {
                String state = rs.getString("estado");
                if (worker == null && !"pronta".equals(state)) return unavailable();
                return new Transcricao(state, encryption.decode(rs.getString("texto"), CONTEXT, audioId),
                    rs.getString("motivo"));
            }).optional().orElseGet(() -> worker == null ? unavailable() : new Transcricao("nova", null, null));
    }

    public Transcricao request(UUID audioId) {
        enqueue(audioId);
        return get(audioId);
    }

    void enqueue(UUID audioId) {
        if (worker != null) {
            jdbc.sql("""
                INSERT INTO transcricoes_audio (arquivo_id, estado) VALUES (:id, 'pendente')
                ON CONFLICT (arquivo_id) DO UPDATE SET estado = 'pendente', motivo = NULL, atualizado_em = now()
                WHERE transcricoes_audio.estado = 'falhou' AND transcricoes_audio.motivo = 'temporario'
                """).param("id", audioId).update();
        }
    }

    @Scheduled(fixedDelay = 2000)
    public void processNext() {
        if (worker == null) return;
        UUID attempt = UUID.randomUUID();
        jdbc.sql("""
            WITH proxima AS (
                SELECT arquivo_id FROM transcricoes_audio
                WHERE estado = 'pendente' OR (estado = 'processando' AND prazo_tentativa <= now())
                ORDER BY atualizado_em LIMIT 1 FOR UPDATE SKIP LOCKED
            )
            UPDATE transcricoes_audio t SET estado = 'processando', tentativa_id = :attempt,
                   prazo_tentativa = now() + interval '6 minutes', atualizado_em = now()
            FROM proxima p JOIN arquivos a ON a.id = p.arquivo_id WHERE t.arquivo_id = p.arquivo_id
            RETURNING t.arquivo_id, a.url
            """).param("attempt", attempt).query(Job.class).optional().ifPresent(job -> process(job, attempt));
    }

    private void process(Job job, UUID attempt) {
        try {
            String filename = job.url().substring(job.url().lastIndexOf('/') + 1);
            if (!EncryptedUploads.validFilename(filename)) throw new IOException("Invalid stored filename");
            byte[] audio = uploads.read(filename);
            String text = worker.post().uri("/transcribe").contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(audio.length).body(audio).retrieve().body(String.class);
            finish(job, attempt, "pronta", encryption.encode(text == null ? "" : text, CONTEXT, job.arquivoId()), null);
        } catch (HttpClientErrorException error) {
            int status = error.getStatusCode().value();
            String reason = status == 413 ? "limite" : status == 422 ? "invalido" : "temporario";
            finish(job, attempt, "falhou", null, reason);
        } catch (org.springframework.web.client.HttpServerErrorException error) {
            log.warn("Serviço de transcrição respondeu com HTTP {}", error.getStatusCode().value());
            finish(job, attempt, "falhou", null, "temporario");
        } catch (IOException | RuntimeException error) {
            log.warn("Falha ao processar transcrição de áudio ({})", error.getClass().getSimpleName());
            finish(job, attempt, "falhou", null, "temporario");
        }
    }

    private void finish(Job job, UUID attempt, String state, String text, String reason) {
        jdbc.sql("""
            UPDATE transcricoes_audio SET estado = :state, texto = :text, motivo = :reason,
                tentativa_id = NULL, prazo_tentativa = NULL, atualizado_em = now()
            WHERE arquivo_id = :id AND tentativa_id = :attempt
            """).param("state", state).param("text", text).param("reason", reason)
            .param("id", job.arquivoId()).param("attempt", attempt).update();
    }

    private Transcricao unavailable() {
        return new Transcricao("indisponivel", null, null);
    }

    private record Job(UUID arquivoId, String url) {}
    public record Transcricao(String estado, String texto, String motivo) {}
}
