package ro.cartierrp.crppackoptimizer.client.atlas;

import org.lwjgl.system.MemoryUtil;
import ro.cartierrp.crppackoptimizer.loader.KnownSizeInputStream;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.SoftReference;
import java.nio.ByteBuffer;

/**
 * Reads resource streams into off-heap LWJGL buffers using a reusable thread-local
 * scratch array and exact initial allocation when the stream length is known.
 */
public final class ResourceByteBufferReader {
	static final int SCRATCH_SIZE = 16 * 1024;
	private static final int DEFAULT_INITIAL_CAPACITY = 8192;
	private static final int MAX_BUFFER_SIZE = Integer.MAX_VALUE - 8;
	private static final ThreadLocal<SoftReference<byte[]>> SCRATCH = new ThreadLocal<>();

	private ResourceByteBufferReader() {}

	/**
	 * Reads {@code input} into a flipped off-heap {@link ByteBuffer}, or returns {@code null}
	 * when the caller should delegate to vanilla (for example {@link FileInputStream}).
	 */
	public static ByteBuffer readOrNull(InputStream input) throws IOException {
		if (input == null || input instanceof FileInputStream) {
			return null;
		}
		int initialCapacity = initialCapacity(input);
		return readIntoNativeBuffer(input, initialCapacity);
	}

	static int initialCapacity(InputStream input) throws IOException {
		if (input instanceof KnownSizeInputStream sized) {
			int size = sized.knownSize();
			if (size > 0) return size;
		} else if (input instanceof ByteArrayInputStream) {
			int available = input.available();
			if (available > 0) return available;
		}
		return DEFAULT_INITIAL_CAPACITY;
	}

	static ByteBuffer readIntoNativeBuffer(InputStream input, int initialCapacity) throws IOException {
		int capacity = Math.max(1, Math.min(MAX_BUFFER_SIZE, initialCapacity));
		byte[] scratch = scratchBuffer();
		ByteBuffer buffer = MemoryUtil.memAlloc(capacity);
		try {
			while (true) {
				int read = input.read(scratch, 0, scratch.length);
				if (read < 0) break;
				if (read == 0) continue;
				if (buffer.remaining() < read) {
					int needed = buffer.position() + read;
					if (needed < 0 || needed > MAX_BUFFER_SIZE) {
						throw new IOException("Resource stream exceeds maximum native buffer size");
					}
					int grown = grownCapacity(buffer.capacity(), needed);
					buffer = MemoryUtil.memRealloc(buffer, grown);
				}
				buffer.put(scratch, 0, read);
			}
			buffer.flip();
			return buffer;
		} catch (Throwable failure) {
			MemoryUtil.memFree(buffer);
			throw failure;
		}
	}

	static int grownCapacity(int current, int needed) {
		long doubled = (long) current * 2L;
		long target = Math.max(doubled, needed);
		return (int) Math.min(MAX_BUFFER_SIZE, target);
	}

	private static byte[] scratchBuffer() {
		SoftReference<byte[]> ref = SCRATCH.get();
		byte[] buf = ref == null ? null : ref.get();
		if (buf == null) {
			buf = new byte[SCRATCH_SIZE];
			SCRATCH.set(new SoftReference<>(buf));
		}
		return buf;
	}
}
