package ro.cartierrp.crppackoptimizer.mixin.network;

import com.google.common.hash.HashCode;
import com.google.common.hash.HashFunction;
import com.google.common.hash.Hasher;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.util.HttpUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import ro.cartierrp.crppackoptimizer.network.DownloadHashCache;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/**
 * Adds connect/read timeouts, large buffered streaming writes via atomic temp move,
 * and session-scoped SHA-1 caching for downloaded resource packs.
 */
@Mixin(HttpUtil.class)
public abstract class HttpUtilMixin {
	@Unique
	private static final int CRPPACKOPTIMIZER$CONNECT_TIMEOUT_MS = 15_000;
	@Unique
	private static final int CRPPACKOPTIMIZER$READ_TIMEOUT_MS = 30_000;
	@Unique
	private static final int CRPPACKOPTIMIZER$READ_BUFFER_BYTES = 64 * 1024;
	@Unique
	private static final int CRPPACKOPTIMIZER$WRITE_BUFFER_BYTES = 256 * 1024;

	@WrapOperation(
		method = "downloadFile",
		at = @At(
			value = "INVOKE",
			target = "Ljava/net/HttpURLConnection;setInstanceFollowRedirects(Z)V"
		)
	)
	private static void crppackoptimizer$configureTimeouts(
		HttpURLConnection connection,
		boolean followRedirects,
		Operation<Void> original
	) {
		connection.setConnectTimeout(CRPPACKOPTIMIZER$CONNECT_TIMEOUT_MS);
		connection.setReadTimeout(CRPPACKOPTIMIZER$READ_TIMEOUT_MS);
		original.call(connection, followRedirects);
	}

	@WrapMethod(method = "hashFile")
	private static HashCode crppackoptimizer$cachedHashFile(
		Path path,
		HashFunction hashFunction,
		Operation<HashCode> original
	) throws IOException {
		return DownloadHashCache.getOrCompute(path, hashFunction, () -> original.call(path, hashFunction));
	}

	@WrapMethod(method = "downloadAndHash")
	private static HashCode crppackoptimizer$bufferedDownloadAndHash(
		HashFunction hashFunction,
		int maxSize,
		HttpUtil.DownloadProgressListener listener,
		InputStream input,
		Path targetPath,
		Operation<HashCode> original
	) throws IOException {
		Path parent = targetPath.getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Path tempFile = parent != null
			? Files.createTempFile(parent, "crpdl-", ".tmp")
			: Files.createTempFile("crpdl-", ".tmp");
		boolean moved = false;
		try {
			Hasher hasher = hashFunction.newHasher();
			byte[] readBuffer = new byte[CRPPACKOPTIMIZER$READ_BUFFER_BYTES];
			long totalBytes = 0L;
			try (BufferedOutputStream out = new BufferedOutputStream(
				Files.newOutputStream(tempFile, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING),
				CRPPACKOPTIMIZER$WRITE_BUFFER_BYTES
			)) {
				int read;
				while ((read = input.read(readBuffer)) >= 0) {
					if (read == 0) {
						continue;
					}
					totalBytes += read;
					if (totalBytes > maxSize) {
						throw new IOException("Filesize was bigger than maximum allowed (got >= " + totalBytes + ", limit was " + maxSize + ")");
					}
					if (Thread.interrupted()) {
						throw new IOException("Download interrupted");
					}
					hasher.putBytes(readBuffer, 0, read);
					out.write(readBuffer, 0, read);
					listener.downloadedBytes(totalBytes);
				}
			}
			HashCode hash = hasher.hash();
			try {
				Files.move(tempFile, targetPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			} catch (AtomicMoveNotSupportedException ignored) {
				Files.move(tempFile, targetPath, StandardCopyOption.REPLACE_EXISTING);
			}
			moved = true;
			DownloadHashCache.record(targetPath, hashFunction, hash);
			return hash;
		} finally {
			if (!moved) {
				try {
					Files.deleteIfExists(tempFile);
				} catch (IOException ignored) {
					// Preserve primary failure.
				}
			}
		}
	}
}
