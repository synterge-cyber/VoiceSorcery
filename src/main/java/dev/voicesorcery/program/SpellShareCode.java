package dev.voicesorcery.program;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Strict schema-2 share code: {@code VS2-} followed by unpadded base64url of
 * the canonical SpellProgram JSON. Unknown schemas, malformed base64,
 * non-canonical documents, trailing bytes, and oversized inputs fail closed.
 */
public final class SpellShareCode {
	public static final String PREFIX = "VS2-";
	public static final int MAX_DOCUMENT_CHARS = 32768;
	public static final int MAX_CODE_CHARS = 44000;

	private SpellShareCode() {
	}

	public static String encode(SpellProgram program) {
		String canonical = SpellProgramCodec.encodeCanonical(program);
		if (canonical.length() > MAX_DOCUMENT_CHARS) {
			throw new IllegalArgumentException("Spell document exceeds share-code bound");
		}
		byte[] bytes = canonical.getBytes(StandardCharsets.UTF_8);
		String encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		if (encoded.length() + PREFIX.length() > MAX_CODE_CHARS) {
			throw new IllegalArgumentException("Spell share code exceeds bound");
		}
		return PREFIX + encoded;
	}

	public static SpellProgram decode(String code) {
		return decode(code, MAX_DOCUMENT_CHARS);
	}

	public static SpellProgram decode(String code, int maxDocumentChars) {
		if (code == null) {
			throw new IllegalArgumentException("Share code is missing");
		}
		String trimmed = code.trim();
		int bound = Math.max(512, Math.min(MAX_DOCUMENT_CHARS, maxDocumentChars));
		if (!trimmed.startsWith(PREFIX)) {
			throw new IllegalArgumentException("Share code must start with " + PREFIX);
		}
		if (trimmed.length() > MAX_CODE_CHARS) {
			throw new IllegalArgumentException("Share code exceeds size bound");
		}
		String payload = trimmed.substring(PREFIX.length());
		if (payload.isEmpty() || payload.indexOf('=') >= 0 || payload.indexOf('\n') >= 0
				|| payload.indexOf('\r') >= 0 || payload.indexOf(' ') >= 0) {
			throw new IllegalArgumentException("Share code payload is malformed");
		}
		byte[] bytes;
		try {
			bytes = Base64.getUrlDecoder().decode(payload);
		} catch (IllegalArgumentException exception) {
			throw new IllegalArgumentException("Share code payload is not valid base64url", exception);
		}
		String canonicalPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		if (!canonicalPayload.equals(payload)) {
			throw new IllegalArgumentException("Share code has trailing or non-canonical base64 bytes");
		}
		if (bytes.length == 0 || bytes.length > bound) {
			throw new IllegalArgumentException("Share code document exceeds size bound");
		}
		String json = new String(bytes, StandardCharsets.UTF_8);
		if (json.length() > bound) {
			throw new IllegalArgumentException("Share code document exceeds size bound");
		}
		SpellProgram decoded;
		try {
			decoded = SpellProgramCodec.decode(json);
		} catch (RuntimeException exception) {
			throw new IllegalArgumentException("Share code document is invalid: " + exception.getMessage(), exception);
		}
		SpellProgram canonical = ProgramCanonicalizer.canonicalize(decoded);
		String recanonical = SpellProgramCodec.encodeCanonical(canonical);
		if (!recanonical.equals(json)) {
			throw new IllegalArgumentException("Share code document is not canonical");
		}
		return canonical;
	}

	public static boolean looksLikeShareCode(String value) {
		return value != null && value.trim().startsWith(PREFIX);
	}
}
