package ro.cartierrp.crppackoptimizer.client.atlas;

import org.lwjgl.system.MemoryUtil;
import ro.cartierrp.crppackoptimizer.loader.KnownSizeInputStream;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.SoftReference;
import java.nio.ByteBuffer;
import java.util.Iterator;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Reads resource streams into off-heap LWJGL buffers using a reusable thread-local
 * scratch array and either an exact-sized allocation or a pooled thread-local native
 * {@link ByteBuffer} to eliminate per-PNG {@code memAlloc}/{@code memFree} churn.
 */
public final class ResourceByteBufferReader {
	static final int SCRATCH_SIZE = 16 * 1024;
	private static final int DEFAULT_INITIAL_CAPACITY = 8192;
	private static final int MAX_BUFFER_SIZE = Integer.MAX_VALUE - 8;
	private static final int MAX_RETAINED_NATIVE_CAPACITY = 4 * 1024 * 1024; // 4 MiB per worker thread
	private static final ThreadLocal<SoftReference<byte[]>> SCRATCH = new ThreadLocal<>();
	private static final ThreadLocal<PooledSlot> NATIVE_SLOT = ThreadLocal.withInitial(PooledSlot::new);
	private static final ConcurrentLinkedQueue<PooledSlot> ALL_SLOTS = new ConcurrentLinkedQueue<>();

	@FunctionalInterface
	public interface NativeBufferConsumer<T> {
		T accept(ByteBuffer buffer) throws IOException;
	}

	private ResourceByteBufferReader() {}

	/**
	 * Reads {@code input} into a flipped off-heap {@link ByteBuffer}, or returns {@code null}
	 * when the caller should delegate to vanilla (for example {@link FileInputStream}).
	 * The caller owns the returned buffer and must release it with {@link MemoryUtil#memFree}.
	 */
	public static ByteBuffer readOrNull(InputStream input) throws IOException {
		if (input == null || input instanceof FileInputStream) {
			return null;
		}
		int initialCapacity = initialCapacity(input);
		return readIntoNativeBuffer(input, initialCapacity);
	}

	/**
	 * Reads {@code input} into a thread-local reusable off-heap {@link ByteBuffer} and passes
	 * it to {@code consumer} without allocating/freeing on every PNG decode. Oversized buffers
	 * (> 4 MiB) are freed immediately after use.
	 */
	public static <T> T withPooledNativeBuffer(InputStream input, NativeBufferConsumer<T> consumer) throws IOException {
		int initialCapacity = initialCapacity(input);
		PooledSlot slot = NATIVE_SLOT.get();
		if (slot.inUse) {
			ByteBuffer temp = readIntoNativeBuffer(input, initialCapacity);
			try {
				return consumer.accept(temp);
			} finally {
				MemoryUtil.memFree(temp);
			}
		}
		slot.inUse = true;
		ByteBuffer buffer = slot.take(initialCapacity);
		boolean freed = false;
		try {
			byte[] scratch = scratchBuffer();
			buffer.clear();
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
			return consumer.accept(buffer);
		} catch (Throwable failure) {
			if (buffer.capacity() > MAX_RETAINED_NATIVE_CAPACITY) {
				MemoryUtil.memFree(buffer);
				freed = true;
			}
			throw failure;
		} finally {
			if (!freed) {
				if (buffer.capacity() > MAX_RETAINED_NATIVE_CAPACITY) {
					MemoryUtil.memFree(buffer);
				} else {
					slot.putBack(buffer);
				}
			}
			slot.inUse = false;
		}
	}

	/** Frees idle thread-local native decode buffers after a resource reload finishes. */
	public static void releasePooledBuffers() {
		Iterator<PooledSlot> it = ALL_SLOTS.iterator();
		while (it.hasNext()) {
			PooledSlot slot = it.next();
			slot.releaseIfIdle();
		}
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

	private static final class PooledSlot {
		private ByteBuffer buffer;
		private boolean registered;
		boolean inUse;

		synchronized ByteBuffer take(int minCapacity) {
			if (!registered) {
				registered = true;
				ALL_SLOTS.add(this);
			}
			int target = Math.max(1, Math.min(MAX_BUFFER_SIZE, minCapacity));
			ByteBuffer buf = this.buffer;
			this.buffer = null;
			if (buf == null) {
				return MemoryUtil.memAlloc(target);
			}
			if (buf.capacity() < target) {
				return MemoryUtil.memRealloc(buf, target);
			}
			return buf;
		}

		synchronized void putBack(ByteBuffer buf) {
			if (this.buffer != null) {
				MemoryUtil.memFree(this.buffer);
			}
			this.buffer = buf;
		}

		synchronized void releaseIfIdle() {
			if (this.buffer != null) {
				MemoryUtil.memFree(this.buffer);
				this.buffer = null;
			}
		}
	}
}
