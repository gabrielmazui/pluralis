package com.example.demo.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import static java.nio.charset.StandardCharsets.UTF_8;

@Component
public class DataEncryption {
    private static final String PREFIX = "pluralis:v1:";
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    @Autowired
    public DataEncryption(@Value("${app.data.key}") String encodedKey) {
        this(readKey(encodedKey));
    }

    public DataEncryption(byte[] key) {
        if (key.length != 32) throw new IllegalArgumentException("A chave de dados precisa ter 32 bytes.");
        this.key = new SecretKeySpec(key, "AES");
    }

    public String encode(String value, String field, Object id) {
        if (value == null) return null;
        return PREFIX + Base64.getEncoder().encodeToString(seal(value.getBytes(UTF_8), field, id));
    }

    public String decode(String value, String field, Object id) {
        if (value == null) return null;
        if (!value.startsWith(PREFIX)) throw new IllegalStateException("Formato de dado protegido inválido.");
        try {
            return new String(open(Base64.getDecoder().decode(value.substring(PREFIX.length())), field, id), UTF_8);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Formato de dado protegido inválido.");
        }
    }

    public byte[] seal(byte[] value, String field, Object id) {
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        try {
            byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, nonce, field, id).doFinal(value);
            return ByteBuffer.allocate(nonce.length + encrypted.length).put(nonce).put(encrypted).array();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Falha ao proteger dados.", e);
        }
    }

    public byte[] open(byte[] data, String field, Object id) {
        return open(data, 0, field, id);
    }

    byte[] open(byte[] data, int offset, String field, Object id) {
        if (data.length - offset < NONCE_BYTES + TAG_BITS / Byte.SIZE) {
            throw new IllegalStateException("Formato de dado protegido inválido.");
        }
        byte[] nonce = java.util.Arrays.copyOfRange(data, offset, offset + NONCE_BYTES);
        try {
            return cipher(Cipher.DECRYPT_MODE, nonce, field, id)
                .doFinal(data, offset + NONCE_BYTES, data.length - offset - NONCE_BYTES);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("A chave não corresponde aos dados ou os dados foram alterados.", e);
        }
    }

    private Cipher cipher(int mode, byte[] nonce, String field, Object id) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD((PREFIX + field + ":" + id).getBytes(UTF_8));
        return cipher;
    }

    private static byte[] readKey(String encodedKey) {
        try {
            byte[] key = Base64.getDecoder().decode(encodedKey.strip());
            if (key.length == 32) return key;
        } catch (IllegalArgumentException ignored) {
            // Do not include the configured value in errors.
        }
        throw new IllegalStateException("Configure DATA_ENCRYPTION_KEY com uma chave de 32 bytes em Base64.");
    }
}
