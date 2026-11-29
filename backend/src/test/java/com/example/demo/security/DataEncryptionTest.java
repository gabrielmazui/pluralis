package com.example.demo.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class DataEncryptionTest {
    private final DataEncryption encryption = new DataEncryption(new byte[32]);

    @Test void textUsesFreshNonceAndRejectsWrongKeyOrContext() {
        String text = "Observação da criança";
        String a = encryption.encode(text, "criancas.observacoes", 1);
        assertNotEquals(a, encryption.encode(text, "criancas.observacoes", 1));
        assertFalse(a.contains(text));
        assertEquals(text, encryption.decode(a, "criancas.observacoes", 1));
        assertThrows(IllegalStateException.class, () -> encryption.decode(a, "criancas.observacoes", 2));
        byte[] wrong = new byte[32];
        wrong[0] = 1;
        assertThrows(IllegalStateException.class, () -> new DataEncryption(wrong).decode(a, "criancas.observacoes", 1));
    }

    @Test void legacyUploadMigrationIsRepeatableAndRejectsTampering(@TempDir Path path) throws Exception {
        var uploads = new EncryptedUploads(path.toString(), encryption);
        String legacy = UUID.randomUUID() + ".txt";
        String fresh = UUID.randomUUID() + ".txt";
        byte[] original = "Dados de teste para proteger".getBytes(UTF_8);
        Files.write(path.resolve(legacy), original);
        uploads.save(fresh, new ByteArrayInputStream(original));
        uploads.migrateExisting();
        byte[] saved = Files.readAllBytes(path.resolve(legacy));
        assertFalse(new String(saved, UTF_8).contains(new String(original, UTF_8)));
        assertArrayEquals(original, uploads.read(legacy));
        assertArrayEquals(original, uploads.read(fresh));
        uploads.migrateExisting();
        assertArrayEquals(saved, Files.readAllBytes(path.resolve(legacy)));
        saved[saved.length - 1] ^= 1;
        Files.write(path.resolve(legacy), saved);
        assertThrows(IllegalStateException.class, () -> uploads.read(legacy));
    }
}
