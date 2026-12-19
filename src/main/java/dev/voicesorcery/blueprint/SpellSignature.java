package dev.voicesorcery.blueprint;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Stable content signature for a blueprint: lowercase hex SHA-256 over the
 * canonical JSON from {@link BlueprintCodec}. Display name, timestamps, owner
 * and argument order are not part of the hash.
 */
public final class SpellSignature {
	private SpellSignature() {
	}

	public static String of(Blueprint blueprint) {
		return ofCanonicalJson(BlueprintCodec.encode(blueprint));
	}

	public static String ofCanonicalJson(String canonicalJson) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] hash = digest.digest(canonicalJson.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash);
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is required on every Java platform", exception);
		}
	}
}
