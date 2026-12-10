package com.project.assistant.auth;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** 비밀번호는 원문을 저장하지 않고 PBKDF2 해시("솔트:해시")로만 저장한다. */
final class Passwords {

	private static final int ITERATIONS = 210_000;

	private static final SecureRandom RANDOM = new SecureRandom();

	private Passwords() {
	}

	static String hash(String password) {
		byte[] salt = new byte[16];
		RANDOM.nextBytes(salt);
		Base64.Encoder encoder = Base64.getEncoder();
		return encoder.encodeToString(salt) + ":" + encoder.encodeToString(derive(password, salt));
	}

	static boolean matches(String password, String stored) {
		String[] parts = stored.split(":", 2);
		Base64.Decoder decoder = Base64.getDecoder();
		return MessageDigest.isEqual(decoder.decode(parts[1]), derive(password, decoder.decode(parts[0])));
	}

	private static byte[] derive(String password, byte[] salt) {
		try {
			PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256);
			return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
