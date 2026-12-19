package dev.voicesorcery.blueprint;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import dev.voicesorcery.program.SpellDocument;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramCodec;

/**
 * Stable content signature for a spell document. Legacy schema-1 Blueprint
 * signatures remain SHA-256 over canonical Blueprint JSON (byte-exact to
 * v0.1.4). Schema-2 graph programs are domain-separated with a version prefix.
 */
public final class SpellSignature {
	public static final String PROGRAM_DOMAIN_PREFIX = "voicesorcery:spell-program:v2\0";

	private SpellSignature() {
	}

	public static String of(Blueprint blueprint) {
		return ofCanonicalJson(BlueprintCodec.encode(blueprint));
	}

	public static String of(SpellProgram program) {
		String canonical = SpellProgramCodec.encodeCanonical(program);
		return sha256Hex(PROGRAM_DOMAIN_PREFIX.getBytes(StandardCharsets.UTF_8),
				canonical.getBytes(StandardCharsets.UTF_8));
	}

	public static String of(SpellDocument document) {
		if (document instanceof Blueprint blueprint) {
			return of(blueprint);
		}
		if (document instanceof SpellProgram program) {
			return of(program);
		}
		throw new IllegalArgumentException("Unknown spell document type: " + document);
	}

	public static String ofCanonicalJson(String canonicalJson) {
		return sha256Hex(canonicalJson.getBytes(StandardCharsets.UTF_8));
	}

	private static String sha256Hex(byte[]... chunks) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			for (byte[] chunk : chunks) {
				digest.update(chunk);
			}
			return HexFormat.of().formatHex(digest.digest());
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is required on every Java platform", exception);
		}
	}
}
