package com.example.demo.upload;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

public final class FotosEnviadas {
    private FotosEnviadas() {}

    public static void validar(JdbcClient jdbc, String url, String atual, UUID usuario) {
        if (url == null || !url.startsWith("/api/uploads/") || url.equals(atual)) return;
        boolean disponivel = jdbc.sql("""
                SELECT id FROM arquivos WHERE url = :url AND uploader_id = :usuario
                    AND tipo = 'imagem' AND NOT vinculado FOR UPDATE
                """)
            .param("url", url).param("usuario", usuario).query(UUID.class).optional().isPresent();
        if (!disponivel) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Foto enviada inválida");
    }
}
