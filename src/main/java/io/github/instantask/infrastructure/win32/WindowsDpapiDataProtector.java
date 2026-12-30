package io.github.instantask.infrastructure.win32;

import com.sun.jna.platform.win32.Crypt32Util;
import io.github.instantask.domain.port.SecretStoreException;
import java.util.Objects;

public final class WindowsDpapiDataProtector implements DataProtector {

    @Override
    public byte[] protect(byte[] plaintext) {
        Objects.requireNonNull(plaintext, "plaintext must not be null");
        try {
            return Crypt32Util.cryptProtectData(plaintext);
        } catch (RuntimeException e) {
            throw new SecretStoreException("Failed to protect secret using Windows DPAPI", e);
        }
    }

    @Override
    public byte[] unprotect(byte[] ciphertext) {
        Objects.requireNonNull(ciphertext, "ciphertext must not be null");
        try {
            return Crypt32Util.cryptUnprotectData(ciphertext);
        } catch (RuntimeException e) {
            throw new SecretStoreException("Failed to unprotect secret using Windows DPAPI", e);
        }
    }
}
