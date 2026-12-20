package ro.cartierrp.crppackoptimizer.loader;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/**
 * InputStream wrapper carrying the known byte length of a STORED ZIP entry.
 * Avoids stream-length guessing and repeated off-heap buffer reallocations
 * when reading stored media payloads (PNG/OGG) from hardened or normal packs.
 */
public final class KnownSizeInputStream extends FilterInputStream {
	private final int knownSize;
	private long remaining;
	private volatile boolean closed;

	public KnownSizeInputStream(InputStream delegate, int knownSize) {
		super(Objects.requireNonNull(delegate, "delegate"));
		if (knownSize < 0) {
			throw new IllegalArgumentException("knownSize must not be negative");
		}
		this.knownSize = knownSize;
		this.remaining = knownSize;
	}

	public int knownSize() {
		return knownSize;
	}

	@Override
	public int read() throws IOException {
		int value = super.read();
		if (value >= 0) {
			if (remaining > 0) remaining--;
		} else {
			remaining = 0;
		}
		return value;
	}

	@Override
	public int read(byte[] buffer, int off, int len) throws IOException {
		int read = super.read(buffer, off, len);
		if (read > 0) {
			remaining = Math.max(0L, remaining - read);
		} else if (read < 0) {
			remaining = 0;
		}
		return read;
	}

	@Override
	public long skip(long n) throws IOException {
		long skipped = super.skip(n);
		if (skipped > 0) {
			remaining = Math.max(0L, remaining - skipped);
		}
		return skipped;
	}

	@Override
	public int available() throws IOException {
		if (closed) return 0;
		int underlying = super.available();
		if (underlying > 0) return underlying;
		return (int) Math.min(Integer.MAX_VALUE, remaining);
	}

	@Override
	public void close() throws IOException {
		if (closed) return;
		closed = true;
		remaining = 0;
		super.close();
	}
}
