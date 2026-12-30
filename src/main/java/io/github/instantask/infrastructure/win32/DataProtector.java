package io.github.instantask.infrastructure.win32;

public interface DataProtector {

    byte[] protect(byte[] plaintext);

    byte[] unprotect(byte[] ciphertext);
}
