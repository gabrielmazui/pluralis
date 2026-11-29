package com.example.demo.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

@Component
public class EncryptedUploads {
    public static final int MAX_BYTES = 50 * 1024 * 1024;
    private static final byte[] HEADER = "PLURALIS-AES-GCM-V1\n".getBytes(US_ASCII);
    private final Path directory;
    private final DataEncryption encryption;

    public EncryptedUploads(@Value("${app.uploads.dir}") String directory, DataEncryption encryption) {
        this.directory = Path.of(directory);
        this.encryption = encryption;
    }

    public void save(String filename, InputStream input) throws IOException {
        write(filename, readBounded(input, MAX_BYTES), false);
    }

    public boolean exists(String filename) {
        return Files.isRegularFile(directory.resolve(filename), NOFOLLOW_LINKS);
    }

    public byte[] read(String filename) throws IOException {
        byte[] bytes = readStored(filename);
        if (!hasHeader(bytes)) throw new IllegalStateException("Arquivo fora do formato protegido.");
        return encryption.open(bytes, HEADER.length, "upload", filename);
    }

    public void migrateExisting() throws IOException {
        if (!Files.exists(directory)) return;
        try (var paths = Files.newDirectoryStream(directory)) {
            for (Path path : paths) {
                String filename = path.getFileName().toString();
                if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || !validFilename(filename)) continue;
                byte[] existing = readStored(filename);
                if (hasHeader(existing)) {
                    encryption.open(existing, HEADER.length, "upload", filename);
                } else {
                    write(filename, existing, true);
                }
            }
        }
    }

    public static boolean validFilename(String name) {
        return name.matches("[a-fA-F0-9-]{36}(\\.[\\p{L}\\p{N}_ -]+)?");
    }

    private byte[] readStored(String filename) throws IOException {
        try (var input = Files.newInputStream(directory.resolve(filename), NOFOLLOW_LINKS)) {
            return readBounded(input, MAX_BYTES + HEADER.length + 28);
        }
    }

    private byte[] readBounded(InputStream input, int max) throws IOException {
        byte[] bytes = input.readNBytes(max + 1);
        if (bytes.length > max) throw new IOException("Arquivo ultrapassa o limite suportado.");
        return bytes;
    }

    private boolean hasHeader(byte[] bytes) {
        return bytes.length >= HEADER.length && Arrays.equals(bytes, 0, HEADER.length, HEADER, 0, HEADER.length);
    }

    private void write(String filename, byte[] plaintext, boolean replace) throws IOException {
        byte[] encrypted = encryption.seal(plaintext, "upload", filename);
        Files.createDirectories(directory);
        Path temp = Files.createTempFile(directory, ".pluralis-", ".enc");
        try {
            try (var out = Files.newOutputStream(temp)) {
                out.write(HEADER);
                out.write(encrypted);
            }
            Path destination = directory.resolve(filename);
            if (replace) Files.move(temp, destination, ATOMIC_MOVE, REPLACE_EXISTING);
            else Files.move(temp, destination, ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
