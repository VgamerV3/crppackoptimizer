package ro.cartierrp.crppackoptimizer.client.shader;

import ro.cartierrp.crppackoptimizer.PackForge;
import ro.cartierrp.crppackoptimizer.platform.PackForgeServices;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.zip.CRC32;

/**
 * Two-tier persistent disk shader cache:
 * <ul>
 *   <li>Tier 1: SHA-256 keyed SPIR-V binaries (preserving debug reflection names) and
 *       SPIRV-Cross decompiled GLSL sources.</li>
 *   <li>Tier 2: AES-256-GCM encrypted + CRC32-verified OpenGL program binaries
 *       ({@code GL_ARB_get_program_binary} / {@code GL41C}), gated by driver format count
 *       and a startup canary round-trip check.</li>
 * </ul>
 *
 * <p>No pack asset names or raw shader source files are stored in filenames or logs.</p>
 */
public final class ShaderDiskCache {
	public static final int SCHEMA_VERSION = 1;
	private static final int TIER2_MAGIC = 0x43525032; // "CRP2"
	private static final int GCM_IV_BYTES = 12;
	private static final int GCM_TAG_BITS = 128;
	private static final int MAX_BINARY_BYTES = 16 * 1024 * 1024;
	private static final HexFormat HEX = HexFormat.of();
	private static final SecureRandom RNG = new SecureRandom();

	private static volatile Path overrideRoot;
	private static volatile SecretKey tier2Key;
	private static volatile Boolean tier2CanaryPassed;

	public record ProgramBinaryEntry(int format, byte[] binary) {}

	private ShaderDiskCache() {}

	/** Test hook to isolate disk cache inside a temporary directory. */
	public static void setRootDirectoryForTesting(Path root) {
		overrideRoot = root;
		tier2Key = null;
	}

	public static Path cacheRoot() {
		Path custom = overrideRoot;
		if (custom != null) {
			return custom;
		}
		Path configDir = PackForgeServices.platform().configDirectory();
		Path gameDir = configDir.getParent() != null ? configDir.getParent() : configDir;
		return gameDir.resolve(".cache").resolve("crppackoptimizer").resolve("shaders");
	}

	public static String sha256Hex(String... parts) {
		MessageDigest md = sha256();
		for (String part : parts) {
			if (part != null) {
				md.update(part.getBytes(StandardCharsets.UTF_8));
			}
			md.update((byte) 0x1f);
		}
		return HEX.formatHex(md.digest());
	}

	public static String sha256Hex(byte[] bytes) {
		MessageDigest md = sha256();
		md.update(bytes);
		return HEX.formatHex(md.digest());
	}

	// ---- Tier 1: SPIR-V ----

	public static byte[] loadSpv(String keyHex) {
		return readRawFile(cacheRoot().resolve("spv").resolve(keyHex + ".spv"));
	}

	public static void saveSpv(String keyHex, byte[] spvBytes) {
		if (spvBytes == null || spvBytes.length == 0 || spvBytes.length > MAX_BINARY_BYTES) {
			return;
		}
		writeRawFile(cacheRoot().resolve("spv").resolve(keyHex + ".spv"), spvBytes);
	}

	// ---- Tier 1: SPIRV-Cross GLSL ----

	public static String loadDecompiledGlsl(String keyHex) {
		byte[] raw = readRawFile(cacheRoot().resolve("glsl").resolve(keyHex + ".bin"));
		return raw == null ? null : new String(raw, StandardCharsets.UTF_8);
	}

	public static void saveDecompiledGlsl(String keyHex, String glsl) {
		if (glsl == null || glsl.isEmpty()) {
			return;
		}
		writeRawFile(cacheRoot().resolve("glsl").resolve(keyHex + ".bin"), glsl.getBytes(StandardCharsets.UTF_8));
	}

	// ---- Tier 2: AES-256-GCM encrypted + CRC32 GL program binary ----

	public static boolean isTier2Ready() {
		return Boolean.TRUE.equals(tier2CanaryPassed);
	}

	public static void setTier2CanaryPassed(boolean passed) {
		tier2CanaryPassed = passed;
	}

	public static Boolean tier2CanaryStatus() {
		return tier2CanaryPassed;
	}

	public static ProgramBinaryEntry loadProgramBinary(String keyHex) {
		Path path = cacheRoot().resolve("prog").resolve(keyHex + ".pbin");
		byte[] encrypted = readRawFile(path);
		if (encrypted == null || encrypted.length <= GCM_IV_BYTES + 16) {
			return null;
		}
		try {
			SecretKey key = loadOrCreateKey();
			if (key == null) {
				return null;
			}
			byte[] iv = new byte[GCM_IV_BYTES];
			System.arraycopy(encrypted, 0, iv, 0, GCM_IV_BYTES);
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
			byte[] plain = cipher.doFinal(encrypted, GCM_IV_BYTES, encrypted.length - GCM_IV_BYTES);
			ProgramBinaryEntry parsed = unpackProgramBinary(plain);
			if (parsed == null) {
				deleteQuietly(path);
			}
			return parsed;
		} catch (Exception ignored) {
			deleteQuietly(path);
			return null;
		}
	}

	public static void saveProgramBinary(String keyHex, int format, byte[] binary) {
		if (binary == null || binary.length == 0 || binary.length > MAX_BINARY_BYTES) {
			return;
		}
		try {
			SecretKey key = loadOrCreateKey();
			if (key == null) {
				return;
			}
			byte[] plain = packProgramBinary(format, binary);
			byte[] iv = new byte[GCM_IV_BYTES];
			RNG.nextBytes(iv);
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
			byte[] cipherText = cipher.doFinal(plain);
			byte[] out = new byte[GCM_IV_BYTES + cipherText.length];
			System.arraycopy(iv, 0, out, 0, GCM_IV_BYTES);
			System.arraycopy(cipherText, 0, out, GCM_IV_BYTES, cipherText.length);
			writeRawFile(cacheRoot().resolve("prog").resolve(keyHex + ".pbin"), out);
		} catch (Exception ignored) {
			// Cache persistence failures are always non-fatal.
		}
	}

	public static void deleteProgramBinary(String keyHex) {
		deleteQuietly(cacheRoot().resolve("prog").resolve(keyHex + ".pbin"));
	}

	static byte[] packProgramBinary(int format, byte[] binary) {
		CRC32 crc = new CRC32();
		crc.update(binary);
		int checksum = (int) crc.getValue();
		ByteBuffer buf = ByteBuffer.allocate(16 + binary.length).order(ByteOrder.LITTLE_ENDIAN);
		buf.putInt(TIER2_MAGIC);
		buf.putInt(format);
		buf.putInt(checksum);
		buf.putInt(binary.length);
		buf.put(binary);
		return buf.array();
	}

	static ProgramBinaryEntry unpackProgramBinary(byte[] plain) {
		if (plain == null || plain.length < 16) {
			return null;
		}
		ByteBuffer buf = ByteBuffer.wrap(plain).order(ByteOrder.LITTLE_ENDIAN);
		int magic = buf.getInt();
		int format = buf.getInt();
		int expectedCrc = buf.getInt();
		int len = buf.getInt();
		if (magic != TIER2_MAGIC || len <= 0 || len > MAX_BINARY_BYTES || len != plain.length - 16) {
			return null;
		}
		byte[] binary = new byte[len];
		buf.get(binary);
		CRC32 crc = new CRC32();
		crc.update(binary);
		if ((int) crc.getValue() != expectedCrc) {
			return null;
		}
		return new ProgramBinaryEntry(format, binary);
	}

	private static synchronized SecretKey loadOrCreateKey() {
		if (tier2Key != null) {
			return tier2Key;
		}
		Path keyFile = cacheRoot().resolve(".bin.key");
		try {
			if (Files.isRegularFile(keyFile)) {
				byte[] bytes = Files.readAllBytes(keyFile);
				if (bytes.length == 32) {
					tier2Key = new SecretKeySpec(bytes, "AES");
					return tier2Key;
				}
			}
			Files.createDirectories(keyFile.getParent());
			byte[] raw = new byte[32];
			RNG.nextBytes(raw);
			writeRawFile(keyFile, raw);
			try {
				Set<PosixFilePermission> perms = EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
				Files.setPosixFilePermissions(keyFile, perms);
			} catch (UnsupportedOperationException | IOException ignored) {
				// Non-POSIX filesystem (e.g. Windows).
			}
			tier2Key = new SecretKeySpec(raw, "AES");
			return tier2Key;
		} catch (IOException e) {
			PackForge.LOGGER.debug("Shader binary cache key unavailable", e);
			return null;
		}
	}

	private static byte[] readRawFile(Path file) {
		try {
			if (!Files.isRegularFile(file)) {
				return null;
			}
			return Files.readAllBytes(file);
		} catch (IOException ignored) {
			return null;
		}
	}

	private static void writeRawFile(Path file, byte[] data) {
		Path tmp = null;
		try {
			Path parent = file.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			tmp = Files.createTempFile(parent, ".tmp-", ".cache");
			Files.write(tmp, data);
			try {
				Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			} catch (AtomicMoveNotSupportedException ignored) {
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException ignored) {
			if (tmp != null) {
				deleteQuietly(tmp);
			}
		}
	}

	private static void deleteQuietly(Path file) {
		try {
			Files.deleteIfExists(file);
		} catch (IOException ignored) {
		}
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 unavailable", e);
		}
	}
}
