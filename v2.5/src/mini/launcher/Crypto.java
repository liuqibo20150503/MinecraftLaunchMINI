package mini.launcher;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * Small AES/GCM helper used for account tokens in launcher.json.
 *
 * <p>The key lives in a separate file next to the configuration. This protects
 * against casually copying launcher.json to another machine, but it is not a
 * replacement for the Windows Credential Manager. Keep that trade-off in mind
 * when storing a real Microsoft/LittleSkin refresh token.</p>
 */
public final class Crypto {

    private static final String PREFIX = "enc:v1:";
    private static final int KEY_BYTES = 32;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private Crypto() {
    }

    public static String encrypt(String plain, Path keyFile) throws IOException, GeneralSecurityException {
        if (plain == null || plain.isEmpty()) return "";
        byte[] iv = new byte[IV_BYTES];
        RANDOM.nextBytes(iv);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, readOrCreateKey(keyFile), new GCMParameterSpec(TAG_BITS, iv));
        byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));

        byte[] payload = new byte[iv.length + encrypted.length];
        System.arraycopy(iv, 0, payload, 0, iv.length);
        System.arraycopy(encrypted, 0, payload, iv.length, encrypted.length);
        return PREFIX + Base64.getEncoder().encodeToString(payload);
    }

    public static String decrypt(String encoded, Path keyFile) throws IOException, GeneralSecurityException {
        if (encoded == null || encoded.isEmpty()) return "";
        // Allow migrating a hand-written plaintext config.
        if (!encoded.startsWith(PREFIX)) return encoded;

        byte[] payload = Base64.getDecoder().decode(encoded.substring(PREFIX.length()));
        if (payload.length <= IV_BYTES) throw new GeneralSecurityException("Encrypted value is too short");

        byte[] iv = Arrays.copyOfRange(payload, 0, IV_BYTES);
        byte[] cipherText = Arrays.copyOfRange(payload, IV_BYTES, payload.length);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, readOrCreateKey(keyFile), new GCMParameterSpec(TAG_BITS, iv));
        return new String(cipher.doFinal(cipherText), StandardCharsets.UTF_8);
    }

    private static SecretKeySpec readOrCreateKey(Path keyFile) throws IOException {
        Path parent = keyFile.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);

        if (!Files.exists(keyFile)) {
            byte[] key = new byte[KEY_BYTES];
            RANDOM.nextBytes(key);
            try {
                Files.write(keyFile, key, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                hardenPermissions(keyFile);
            } catch (FileAlreadyExistsException ignored) {
                // Another launcher instance created it first.
            }
        }

        byte[] key = Files.readAllBytes(keyFile);
        if (key.length != KEY_BYTES) {
            throw new IOException("Invalid key file (expected " + KEY_BYTES + " bytes): " + keyFile);
        }
        return new SecretKeySpec(key, "AES");
    }

    private static void hardenPermissions(Path keyFile) {
        try {
            Files.setPosixFilePermissions(keyFile,
                    java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
        } catch (Exception ignored) {
            // POSIX permissions are unavailable on Windows.
        }
        try {
            Files.setAttribute(keyFile, "dos:hidden", true);
        } catch (Exception ignored) {
            // Best effort only.
        }
    }
}
