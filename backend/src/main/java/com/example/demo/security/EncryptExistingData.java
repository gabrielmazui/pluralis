package com.example.demo.security;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@Configuration(proxyBeanMethods = false)
class EncryptExistingData {
    @Bean
    V11__EncryptExistingData encryptStoredData(DataEncryption encryption, EncryptedUploads uploads) {
        return new V11__EncryptExistingData(encryption, uploads);
    }

    @Bean
    @DependsOnDatabaseInitialization
    DataKeyCheck dataKeyCheck(JdbcClient jdbc, DataEncryption encryption) {
        String sealed = jdbc.sql("SELECT valor FROM chave_dados_verificacao WHERE id = 1").query(String.class).single();
        if (!"pluralis".equals(encryption.decode(sealed, "verificacao", 1))) {
            throw new IllegalStateException("A chave de dados não corresponde a este banco.");
        }
        return new DataKeyCheck();
    }

    record DataKeyCheck() {}

    static final class V11__EncryptExistingData extends BaseJavaMigration {
        private final DataEncryption encryption;
        private final EncryptedUploads uploads;

        V11__EncryptExistingData(DataEncryption encryption, EncryptedUploads uploads) {
            this.encryption = encryption;
            this.uploads = uploads;
        }

        @Override
        public void migrate(Context context) throws Exception {
            Connection connection = context.getConnection();
            encryptRows(connection, "criancas", List.of("id"), "id", "criancas.",
                "nome", "data_nascimento", "observacoes", "diagnostico", "cid_10");
            encryptRows(connection, "registros", List.of("id"), "id", "registros.", "conteudo");
            encryptRows(connection, "comentarios", List.of("id"), "id", "comentarios.", "conteudo");
            encryptRows(connection, "mensagens_chat", List.of("id"), "id", "mensagens_chat.", "conteudo");
            encryptRows(connection, "anotacoes_pei", List.of("id"), "id", "anotacoes_pei.", "conteudo");
            encryptRows(connection, "documentos_pei", List.of("crianca_id", "ano", "semestre"),
                "concat_ws(':', crianca_id, ano, semestre)", "documentos_pei.", "conteudo");
            encryptRows(connection, "arquivos", List.of("id"), "url", "arquivo.", "nome_arquivo");
            encryptRows(connection, "anexos", List.of("id"), "url", "arquivo.", "nome_arquivo");
            uploads.migrateExisting();
            try (var statement = connection.prepareStatement("INSERT INTO chave_dados_verificacao (id, valor) VALUES (1, ?)")) {
                statement.setString(1, encryption.encode("pluralis", "verificacao", 1));
                statement.executeUpdate();
            }
        }

        private void encryptRows(Connection connection, String table, List<String> keys, String scope,
                                 String fieldPrefix, String... fields) throws SQLException {
            String selected = String.join(", ", keys) + ", " + String.join(", ", fields);
            String assignments = Arrays.stream(fields).map(field -> field + " = ?").collect(Collectors.joining(", "));
            String where = keys.stream().map(key -> key + " = ?").collect(Collectors.joining(" AND "));
            try (var schema = connection.createStatement();
                 var select = connection.prepareStatement("SELECT " + selected + ", " + scope + " AS encryption_scope FROM " + table);
                 var update = connection.prepareStatement("UPDATE " + table + " SET " + assignments + " WHERE " + where)) {
                // Preserve the original timestamps while rewriting the storage format.
                schema.execute("ALTER TABLE " + table + " DISABLE TRIGGER USER");
                select.setFetchSize(50);
                try (var rows = select.executeQuery()) {
                    while (rows.next()) {
                        String contextId = rows.getString("encryption_scope");
                        for (int i = 0; i < fields.length; i++) {
                            update.setString(i + 1, encryption.encode(rows.getString(fields[i]), fieldPrefix + fields[i], contextId));
                        }
                        for (int i = 0; i < keys.size(); i++) {
                            update.setObject(fields.length + i + 1, rows.getObject(keys.get(i)));
                        }
                        update.executeUpdate();
                    }
                }
                schema.execute("ALTER TABLE " + table + " ENABLE TRIGGER USER");
            }
        }
    }
}
