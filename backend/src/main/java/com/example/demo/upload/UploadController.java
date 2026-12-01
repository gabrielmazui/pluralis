package com.example.demo.upload;

import com.example.demo.shared.CurrentUser;
import com.example.demo.security.DataEncryption;
import com.example.demo.security.EncryptedUploads;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/upload")
public class UploadController {

    private static final List<String> ALLOWED_MIME_PREFIXES =
        List.of("image/", "audio/", "video/", "application/pdf",
                "application/msword", "application/vnd.", "text/plain");

    private final JdbcClient jdbc;
    private final EncryptedUploads uploads;
    private final DataEncryption encryption;
    private final TranscricoesAudio transcricoes;

    public UploadController(JdbcClient jdbc, EncryptedUploads uploads, DataEncryption encryption,
                            TranscricoesAudio transcricoes) {
        this.jdbc = jdbc;
        this.uploads = uploads;
        this.encryption = encryption;
        this.transcricoes = transcricoes;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public ArquivoResponse upload(@RequestParam("file") MultipartFile file,
                                  Authentication auth) {
        if (file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Arquivo vazio");
        if (file.getSize() > EncryptedUploads.MAX_BYTES) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Arquivo muito grande (máx 50 MB)");

        String mime = file.getContentType() != null ? file.getContentType() : "application/octet-stream";
        if (ALLOWED_MIME_PREFIXES.stream().noneMatch(mime::startsWith)) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Tipo de arquivo não suportado");
        }

        String tipo = detectTipo(mime);
        String original = file.getOriginalFilename() != null ? file.getOriginalFilename() : "arquivo";
        String ext = original.contains(".") ? original.substring(original.lastIndexOf('.')) : "";
        if (!ext.matches("\\.[\\p{L}\\p{N}_ -]{1,32}")) ext = "";
        String filename = UUID.randomUUID() + ext;
        String url = "/api/uploads/" + filename;

        try (var input = file.getInputStream()) {
            uploads.save(filename, input);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Erro ao salvar arquivo");
        }

        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO arquivos (id, url, nome_arquivo, mime_type, tamanho_bytes, tipo, uploader_id)
                VALUES (:id, :url, :nome, :mime, :tamanho, :tipo, :uploader)
                """)
            .param("id", id).param("url", url).param("nome", encryption.encode(original, "arquivo.nome_arquivo", url))
            .param("mime", mime).param("tamanho", file.getSize())
            .param("tipo", tipo).param("uploader", CurrentUser.id(auth))
            .update();

        if ("audio".equals(tipo)) transcricoes.enqueue(id);

        return new ArquivoResponse(id, url, original, tipo, mime, file.getSize());
    }

    private String detectTipo(String mime) {
        if (mime.startsWith("image/")) return "imagem";
        if (mime.startsWith("audio/")) return "audio";
        if (mime.startsWith("video/")) return "video";
        return "documento";
    }

    public record ArquivoResponse(UUID id, String url, String nomeArquivo, String tipo,
                                  String mimeType, long tamanhoBytes) {}
}
