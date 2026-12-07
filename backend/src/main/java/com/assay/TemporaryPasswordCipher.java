package com.assay;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

@Component
class TemporaryPasswordCipher {
  private static final int NONCE_BYTES = 12;
  private final SecureRandom random = new SecureRandom();
  private final SecretKey key;

  TemporaryPasswordCipher(SecretKey signingKey) throws GeneralSecurityException {
    Mac derive = Mac.getInstance("HmacSHA256");
    derive.init(signingKey);
    key = new SecretKeySpec(derive.doFinal(bytes("assay:temporary-password:v1")), "AES");
  }

  String encrypt(String password, String account) {
    byte[] nonce = new byte[NONCE_BYTES];
    random.nextBytes(nonce);
    byte[] encrypted = crypt(Cipher.ENCRYPT_MODE, nonce, account, bytes(password));
    return Base64.getEncoder().encodeToString(ByteBuffer.allocate(nonce.length + encrypted.length).put(nonce).put(encrypted).array());
  }

  String decrypt(String encoded, String account) {
    ByteBuffer payload = ByteBuffer.wrap(Base64.getDecoder().decode(encoded));
    byte[] nonce = new byte[NONCE_BYTES];
    payload.get(nonce);
    byte[] encrypted = new byte[payload.remaining()];
    payload.get(encrypted);
    return new String(crypt(Cipher.DECRYPT_MODE, nonce, account, encrypted), StandardCharsets.UTF_8);
  }

  private byte[] crypt(int mode, byte[] nonce, String account, byte[] input) {
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(mode, key, new GCMParameterSpec(128, nonce));
      cipher.updateAAD(bytes(account));
      return cipher.doFinal(input);
    } catch (GeneralSecurityException error) {
      throw new IllegalStateException("Temporary password encryption failed", error);
    }
  }

  private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }
}
