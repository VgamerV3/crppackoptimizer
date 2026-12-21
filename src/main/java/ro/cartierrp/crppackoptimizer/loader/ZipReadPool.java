package ro.cartierrp.crppackoptimizer.loader;

import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import java.util.zip.ZipEntry;

/**
 * Lock-free concurrent ZIP reader backed by a single {@link FileChannel} using
 * positional {@code pread} reads and a thread-local raw {@link Inflater}.
 *
 * <p>Replaces multiple duplicate {@link java.util.zip.ZipFile} handles (which
 * duplicated central-directory metadata in heap/native memory) with one open
 * channel and a compact offset table. Any pool-specific failure permanently
 * falls back to the supplied vanilla reader.</p>
 */
public final class ZipReadPool implements AutoCloseable {
	public static final int DEFAULT_MAX_HANDLES = 1;
	public static final int MAX_HANDLES_LIMIT = 32;

	private static final int EOCD_SIG = 0x06054b50;
	private static final int CEN_SIG = 0x02014b50;
	private static final int LFH_SIG = 0x04034b50;
	private static final int ZIP64_EXTRA_ID = 0x0001;
	private static final int MAX_EOCD_SEARCH = 65_557;
	private static final int INFLATE_CHUNK_BYTES = 16 * 1024;
	private static final int MAX_STORED_KNOWN_SIZE = 32 * 1024 * 1024;

	private static final ThreadLocal<ReusableInflater> THREAD_INFLATER = ThreadLocal.withInitial(ReusableInflater::new);

	private final Object lock = new Object();
	private final File archiveFile;
	private final int maxHandles;
	private final FileStamp expectedStamp;
	private volatile FileChannel channel;
	private volatile Map<String, EntryLocation> locations;
	private Exception initializationFailure;
	private Exception failure;
	private boolean failureReported;
	private boolean closed;

	public ZipReadPool(File archiveFile, int maxHandles) {
		this.archiveFile = Objects.requireNonNull(archiveFile, "archiveFile");
		this.maxHandles = Math.max(1, Math.min(MAX_HANDLES_LIMIT, maxHandles));
		FileStamp stamp = null;
		try {
			stamp = FileStamp.read(archiveFile);
		} catch (IOException | RuntimeException exception) {
			this.initializationFailure = exception;
		}
		this.expectedStamp = stamp;
	}

	public File archiveFile() {
		return archiveFile;
	}

	public int maxHandles() {
		return maxHandles;
	}

	public boolean isClosed() {
		synchronized (lock) {
			return closed;
		}
	}

	public boolean isFailed() {
		synchronized (lock) {
			return failure != null || initializationFailure != null;
		}
	}

	/** Visible for diagnostics and focused lifecycle tests. Returns 1 when the single channel is open, 0 otherwise. */
	public int openHandleCount() {
		synchronized (lock) {
			return channel != null ? 1 : 0;
		}
	}

	public InputStream open(
		String path,
		InputStreamSupplier fallback,
		Consumer<Failure> onFirstFailure
	) throws IOException {
		Objects.requireNonNull(path, "path");
		Objects.requireNonNull(fallback, "fallback");
		Objects.requireNonNull(onFirstFailure, "onFirstFailure");

		FileChannel activeChannel = this.channel;
		Map<String, EntryLocation> activeLocations = this.locations;
		if (activeChannel == null || activeLocations == null) {
			Failure report = null;
			synchronized (lock) {
				if (closed || failure != null) {
					activeChannel = null;
					activeLocations = null;
				} else if (initializationFailure != null) {
					report = failLocked(initializationFailure);
					initializationFailure = null;
					activeChannel = null;
					activeLocations = null;
				} else if (this.channel == null) {
					try {
						FileStamp currentStamp = FileStamp.read(archiveFile);
						if (!expectedStamp.equals(currentStamp)) {
							throw new IOException("ZIP resource pack changed while it was open: " + archiveFile);
						}
						FileChannel opened = FileChannel.open(archiveFile.toPath(), StandardOpenOption.READ);
						try {
							Map<String, EntryLocation> parsed = parseCentralDirectory(opened, currentStamp.size());
							this.channel = opened;
							this.locations = parsed;
							activeChannel = opened;
							activeLocations = parsed;
						} catch (IOException | RuntimeException parseFailure) {
							try {
								opened.close();
							} catch (IOException closeErr) {
								parseFailure.addSuppressed(closeErr);
							}
							throw parseFailure;
						}
					} catch (IOException | RuntimeException exception) {
						report = failLocked(exception);
						activeChannel = null;
						activeLocations = null;
					}
				} else {
					activeChannel = this.channel;
					activeLocations = this.locations;
				}
			}
			if (report != null) {
				onFirstFailure.accept(report);
			}
		}

		if (activeChannel == null || activeLocations == null) {
			return fallback.get();
		}

		try {
			EntryLocation loc = activeLocations.get(path);
			if (loc == null) {
				IOException exception = new IOException("Missing pooled ZIP entry: " + path);
				reportFailure(exception, onFirstFailure);
				return fallback.get();
			}
			long dataOffset = loc.dataOffset;
			if (dataOffset < 0) {
				dataOffset = resolveDataOffset(activeChannel, loc.localHeaderOffset);
				loc.dataOffset = dataOffset;
			}
			if (loc.method == ZipEntry.STORED) {
				long length = loc.compressedSize >= 0 ? loc.compressedSize : loc.uncompressedSize;
				InputStream raw = new ChannelSliceInputStream(activeChannel, dataOffset, length);
				if (length > 0 && length <= MAX_STORED_KNOWN_SIZE) {
					return new KnownSizeInputStream(raw, (int) length);
				}
				return raw;
			}
			if (loc.method == ZipEntry.DEFLATED) {
				return new ChannelInflaterInputStream(activeChannel, dataOffset, loc.compressedSize);
			}
			return fallback.get();
		} catch (IOException | RuntimeException exception) {
			if (isClosed()) {
				return fallback.get();
			}
			reportFailure(exception, onFirstFailure);
			return fallback.get();
		}
	}

	private static long resolveDataOffset(FileChannel ch, long localHeaderOffset) throws IOException {
		ByteBuffer header = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN);
		readFullyAt(ch, header, localHeaderOffset);
		header.flip();
		int sig = header.getInt(0);
		if (sig != LFH_SIG) {
			throw new IOException("Invalid ZIP local file header signature at offset " + localHeaderOffset);
		}
		int nameLen = header.getShort(26) & 0xffff;
		int extraLen = header.getShort(28) & 0xffff;
		return localHeaderOffset + 30L + nameLen + extraLen;
	}

	private static Map<String, EntryLocation> parseCentralDirectory(FileChannel ch, long fileSize) throws IOException {
		if (fileSize < 22) {
			throw new IOException("Archive too small to be a ZIP file");
		}
		int tailLen = (int) Math.min(fileSize, MAX_EOCD_SEARCH);
		long tailStart = fileSize - tailLen;
		ByteBuffer tail = ByteBuffer.allocate(tailLen).order(ByteOrder.LITTLE_ENDIAN);
		readFullyAt(ch, tail, tailStart);
		tail.flip();

		int eocdPos = -1;
		for (int i = tailLen - 22; i >= 0; i--) {
			if (tail.getInt(i) == EOCD_SIG) {
				int commentLen = tail.getShort(i + 20) & 0xffff;
				if (i + 22 + commentLen == tailLen) {
					eocdPos = i;
					break;
				}
			}
		}
		if (eocdPos < 0) {
			throw new IOException("Could not locate ZIP End of Central Directory");
		}

		int entryCount = tail.getShort(eocdPos + 10) & 0xffff;
		long cdSize = tail.getInt(eocdPos + 12) & 0xffffffffL;
		long cdOffset = tail.getInt(eocdPos + 16) & 0xffffffffL;

		if (entryCount == 0xffff || cdSize == 0xffffffffL || cdOffset == 0xffffffffL) {
			throw new IOException("ZIP64 central directory deferred to vanilla ZipFile");
		}
		if (cdOffset + cdSize > fileSize || cdSize > Integer.MAX_VALUE - 8) {
			throw new IOException("Invalid ZIP central directory bounds");
		}

		ByteBuffer cd = ByteBuffer.allocate((int) cdSize).order(ByteOrder.LITTLE_ENDIAN);
		readFullyAt(ch, cd, cdOffset);
		cd.flip();

		int capacity = Math.max(16, (int) (entryCount / 0.75f) + 1);
		Map<String, EntryLocation> map = new HashMap<>(capacity);
		byte[] cdBytes = cd.array();
		int pos = 0;
		int limit = (int) cdSize;
		while (pos + 46 <= limit) {
			if (cd.getInt(pos) != CEN_SIG) {
				throw new IOException("Invalid ZIP central directory entry signature at " + pos);
			}
			int method = cd.getShort(pos + 10) & 0xffff;
			long csize = cd.getInt(pos + 20) & 0xffffffffL;
			long usize = cd.getInt(pos + 24) & 0xffffffffL;
			int nameLen = cd.getShort(pos + 28) & 0xffff;
			int extraLen = cd.getShort(pos + 30) & 0xffff;
			int commentLen = cd.getShort(pos + 32) & 0xffff;
			long lfhOffset = cd.getInt(pos + 42) & 0xffffffffL;

			int nameStart = pos + 46;
			int extraStart = nameStart + nameLen;
			int nextPos = extraStart + extraLen + commentLen;
			if (nextPos > limit) {
				throw new IOException("Truncated ZIP central directory entry");
			}

			if (csize == 0xffffffffL || usize == 0xffffffffL || lfhOffset == 0xffffffffL) {
				int ePos = extraStart;
				int eEnd = extraStart + extraLen;
				while (ePos + 4 <= eEnd) {
					int headerId = cd.getShort(ePos) & 0xffff;
					int dataSize = cd.getShort(ePos + 2) & 0xffff;
					ePos += 4;
					if (headerId == ZIP64_EXTRA_ID && ePos + dataSize <= eEnd) {
						int cursor = ePos;
						if (usize == 0xffffffffL && cursor + 8 <= ePos + dataSize) {
							usize = cd.getLong(cursor);
							cursor += 8;
						}
						if (csize == 0xffffffffL && cursor + 8 <= ePos + dataSize) {
							csize = cd.getLong(cursor);
							cursor += 8;
						}
						if (lfhOffset == 0xffffffffL && cursor + 8 <= ePos + dataSize) {
							lfhOffset = cd.getLong(cursor);
						}
						break;
					}
					ePos += dataSize;
				}
			}

			String name = new String(cdBytes, nameStart, nameLen, StandardCharsets.UTF_8);
			map.put(name, new EntryLocation(lfhOffset, csize, usize, method));
			pos = nextPos;
		}
		return map;
	}

	private static void readFullyAt(FileChannel ch, ByteBuffer dst, long position) throws IOException {
		long offset = position;
		while (dst.hasRemaining()) {
			int n = ch.read(dst, offset);
			if (n < 0) {
				throw new EOFException("Unexpected EOF reading ZIP channel at offset " + offset);
			}
			offset += n;
		}
	}

	private void reportFailure(Exception exception, Consumer<Failure> onFirstFailure) {
		Failure report;
		synchronized (lock) {
			report = failLocked(exception);
		}
		if (report != null) {
			onFirstFailure.accept(report);
		}
	}

	private Failure failLocked(Exception exception) {
		if (failure != null) {
			return null;
		}
		failure = exception;
		IOException closeFailure = closeChannelLocked();
		if (closeFailure != null) {
			exception.addSuppressed(closeFailure);
		}
		if (failureReported) {
			return null;
		}
		failureReported = true;
		return new Failure(archiveFile, exception);
	}

	@Override
	public void close() throws IOException {
		IOException closeFailure;
		synchronized (lock) {
			if (closed) {
				return;
			}
			closed = true;
			closeFailure = closeChannelLocked();
		}
		if (closeFailure != null) {
			throw closeFailure;
		}
	}

	private IOException closeChannelLocked() {
		FileChannel active = this.channel;
		this.channel = null;
		this.locations = null;
		if (active == null) {
			return null;
		}
		try {
			active.close();
			return null;
		} catch (IOException exception) {
			return exception;
		}
	}

	public record Failure(File archiveFile, Exception cause) {
		public Failure {
			Objects.requireNonNull(archiveFile, "archiveFile");
			Objects.requireNonNull(cause, "cause");
		}
	}

	private record FileStamp(long size, long lastModifiedMillis) {
		static FileStamp read(File file) throws IOException {
			BasicFileAttributes attributes = Files.readAttributes(file.toPath(), BasicFileAttributes.class);
			return new FileStamp(attributes.size(), attributes.lastModifiedTime().toMillis());
		}
	}

	private static final class EntryLocation {
		final long localHeaderOffset;
		final long compressedSize;
		final long uncompressedSize;
		final int method;
		volatile long dataOffset = -1L;

		EntryLocation(long localHeaderOffset, long compressedSize, long uncompressedSize, int method) {
			this.localHeaderOffset = localHeaderOffset;
			this.compressedSize = compressedSize;
			this.uncompressedSize = uncompressedSize;
			this.method = method;
		}
	}

	/** Lock-free positional reader over a fixed byte slice of a shared {@link FileChannel}. */
	private static final class ChannelSliceInputStream extends InputStream {
		private final FileChannel channel;
		private long position;
		private long remaining;
		private byte[] singleByte;

		ChannelSliceInputStream(FileChannel channel, long startOffset, long length) {
			this.channel = channel;
			this.position = startOffset;
			this.remaining = Math.max(0L, length);
		}

		@Override
		public int read() throws IOException {
			if (remaining <= 0) {
				return -1;
			}
			if (singleByte == null) {
				singleByte = new byte[1];
			}
			int n = read(singleByte, 0, 1);
			return n < 0 ? -1 : (singleByte[0] & 0xff);
		}

		@Override
		public int read(byte[] b, int off, int len) throws IOException {
			Objects.checkFromIndexSize(off, len, b.length);
			if (len == 0) {
				return 0;
			}
			if (remaining <= 0) {
				return -1;
			}
			int toRead = (int) Math.min(len, remaining);
			ByteBuffer buf = ByteBuffer.wrap(b, off, toRead);
			int n = channel.read(buf, position);
			if (n <= 0) {
				return -1;
			}
			position += n;
			remaining -= n;
			return n;
		}

		@Override
		public int available() {
			return (int) Math.min(Integer.MAX_VALUE, remaining);
		}
	}

	private static final class ReusableInflater {
		final Inflater inflater = new Inflater(true);
		final byte[] inputBuffer = new byte[INFLATE_CHUNK_BYTES];
		boolean inUse;
	}

	/** Inflating stream over a {@link FileChannel} slice using a borrowed thread-local raw {@link Inflater}. */
	private static final class ChannelInflaterInputStream extends InputStream {
		private final FileChannel channel;
		private final ReusableInflater borrowed;
		private final Inflater inflater;
		private final byte[] inBuf;
		private long position;
		private long remaining;
		private boolean closed;
		private boolean eof;
		private byte[] singleByte;

		ChannelInflaterInputStream(FileChannel channel, long startOffset, long compressedLength) {
			this.channel = channel;
			this.position = startOffset;
			this.remaining = Math.max(0L, compressedLength);
			ReusableInflater tl = THREAD_INFLATER.get();
			if (!tl.inUse) {
				tl.inUse = true;
				tl.inflater.reset();
				this.borrowed = tl;
				this.inflater = tl.inflater;
				this.inBuf = tl.inputBuffer;
			} else {
				this.borrowed = null;
				this.inflater = new Inflater(true);
				this.inBuf = new byte[INFLATE_CHUNK_BYTES];
			}
		}

		@Override
		public int read() throws IOException {
			if (singleByte == null) {
				singleByte = new byte[1];
			}
			int n = read(singleByte, 0, 1);
			return n < 0 ? -1 : (singleByte[0] & 0xff);
		}

		@Override
		public int read(byte[] b, int off, int len) throws IOException {
			Objects.checkFromIndexSize(off, len, b.length);
			if (closed) {
				throw new IOException("Stream closed");
			}
			if (len == 0) {
				return 0;
			}
			if (eof) {
				return -1;
			}
			try {
				while (true) {
					int n = inflater.inflate(b, off, len);
					if (n > 0) {
						return n;
					}
					if (inflater.finished() || inflater.needsDictionary()) {
						eof = true;
						return -1;
					}
					if (inflater.needsInput()) {
						if (!fill()) {
							eof = true;
							return -1;
						}
					}
				}
			} catch (DataFormatException e) {
				throw new IOException("Corrupt deflated ZIP entry", e);
			}
		}

		private boolean fill() throws IOException {
			if (remaining <= 0) {
				// Raw deflate requires one dummy byte at EOF in some Java Inflater paths.
				inBuf[0] = 0;
				inflater.setInput(inBuf, 0, 1);
				return false;
			}
			int toRead = (int) Math.min(inBuf.length, remaining);
			ByteBuffer buf = ByteBuffer.wrap(inBuf, 0, toRead);
			int n = channel.read(buf, position);
			if (n <= 0) {
				return false;
			}
			position += n;
			remaining -= n;
			inflater.setInput(inBuf, 0, n);
			return true;
		}

		@Override
		public void close() {
			if (closed) {
				return;
			}
			closed = true;
			if (borrowed != null) {
				borrowed.inflater.reset();
				borrowed.inUse = false;
			} else {
				inflater.end();
			}
		}
	}
}
