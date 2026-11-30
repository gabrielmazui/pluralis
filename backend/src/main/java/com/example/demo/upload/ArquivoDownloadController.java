package com.example.demo.upload;

import com.example.demo.shared.CurrentUser;
import com.example.demo.security.DataEncryption;
import com.example.demo.security.EncryptedUploads;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.UUID;

@RestController
@RequestMapping("/api/uploads")
public class ArquivoDownloadController {
    private final JdbcClient jdbc;
    private final EncryptedUploads uploads;
    private final DataEncryption encryption;
    private final TranscricoesAudio transcricoes;

    public ArquivoDownloadController(JdbcClient jdbc, EncryptedUploads uploads, DataEncryption encryption,
                                     TranscricoesAudio transcricoes) {
        this.jdbc = jdbc;
        this.uploads = uploads;
        this.encryption = encryption;
        this.transcricoes = transcricoes;
    }

    @GetMapping("/{filename}")
    public ResponseEntity<Resource> download(@PathVariable String filename, Authentication auth) throws IOException {
        var file = requireFile(filename, auth);
        String url = "/api/uploads/" + filename;
        MediaType type = safeContentType(file.mimeType());
        var response = ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .header("X-Content-Type-Options", "nosniff").contentType(type);
        if (MediaType.APPLICATION_OCTET_STREAM.equals(type)) {
            response.header(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(encryption.decode(file.nomeArquivo(), "arquivo.nome_arquivo", url),
                    java.nio.charset.StandardCharsets.UTF_8)
                    .build().toString());
        }
        return response.body(new ByteArrayResource(uploads.read(filename)));
    }

    @GetMapping("/{filename}/transcricao")
    public ResponseEntity<TranscricoesAudio.Transcricao> transcription(@PathVariable String filename, Authentication auth) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(transcricoes.get(requireLinkedAudio(filename, auth)));
    }

    @PostMapping("/{filename}/transcricao")
    public ResponseEntity<TranscricoesAudio.Transcricao> requestTranscription(@PathVariable String filename, Authentication auth) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(transcricoes.request(requireLinkedAudio(filename, auth)));
    }

    private UUID requireLinkedAudio(String filename, Authentication auth) {
        var file = requireFile(filename, auth);
        if (!file.vinculado() || !"audio".equals(safeContentType(file.mimeType()).getType())) throw notFound();
        return file.id();
    }

    private Arquivo requireFile(String filename, Authentication auth) {
        if (!EncryptedUploads.validFilename(filename)) throw notFound();
        String url = "/api/uploads/" + filename;
        var file = jdbc.sql("""
                WITH usos AS (
                    SELECT c.id AS crianca_id, false AS profissional, false AS chat,
                           true AS ativo
                    FROM criancas c WHERE c.foto_url = :url
                    UNION ALL
                    SELECT COALESCE(r.crianca_id, m.crianca_id),
                           COALESCE(m.somente_profissionais, r.visibilidade = 'profissionais'),
                           m.id IS NOT NULL,
                           r.excluido_em IS NULL AND m.excluido_em IS NULL AND co.excluido_em IS NULL
                    FROM anexos x
                    LEFT JOIN comentarios co ON co.id = x.comentario_id
                    LEFT JOIN registros r ON r.id = COALESCE(x.registro_id, co.registro_id)
                    LEFT JOIN mensagens_chat m ON m.id = x.mensagem_chat_id
                    WHERE x.url = :url
                )
                SELECT a.id, a.mime_type, a.nome_arquivo, a.vinculado FROM arquivos a
                JOIN usuarios u ON u.id = :usuario AND u.ativo AND u.excluido_em IS NULL
                WHERE a.url = :url AND (
                    (EXISTS (SELECT 1 FROM usos) AND NOT EXISTS (
                        SELECT 1 FROM usos uso
                        WHERE NOT uso.ativo OR NOT EXISTS (
                            SELECT 1 FROM equipe_crianca e
                            JOIN criancas c ON c.id = e.crianca_id
                            WHERE e.crianca_id = uso.crianca_id AND e.usuario_id = u.id
                              AND e.status = 'ativo' AND c.ativo AND c.excluido_em IS NULL
                              AND (uso.profissional IS NOT TRUE OR u.tipo_usuario = 'profissional')
                              AND (NOT uso.chat OR e.pode_ver_chat)
                        )
                    ))
                    OR (NOT EXISTS (SELECT 1 FROM usos) AND (
                        (NOT a.vinculado AND a.uploader_id = u.id)
                        OR EXISTS (SELECT 1 FROM usuarios p
                            WHERE p.foto_url = a.url AND p.id = a.uploader_id
                              AND p.ativo AND p.excluido_em IS NULL)
                    ))
                )
                """)
            .param("url", url).param("usuario", CurrentUser.id(auth))
            .query(Arquivo.class).optional().orElseThrow(this::notFound);

        if (!uploads.exists(filename)) throw notFound();
        return file;
    }

    private MediaType safeContentType(String mime) {
        MediaType type;
        try {
            type = MediaType.parseMediaType(mime);
        } catch (InvalidMediaTypeException ex) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
        if (type.isWildcardSubtype()) return MediaType.APPLICATION_OCTET_STREAM;
        if ("audio".equals(type.getType()) || "video".equals(type.getType())
            || ("image".equals(type.getType()) && !"svg+xml".equalsIgnoreCase(type.getSubtype()))
            || MediaType.APPLICATION_PDF.equals(type)) return type;
        return MediaType.APPLICATION_OCTET_STREAM;
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Arquivo não encontrado");
    }

    private record Arquivo(UUID id, String mimeType, String nomeArquivo, boolean vinculado) {}
}
