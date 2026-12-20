package ro.cartierrp.crppackoptimizer.client.atlas;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lwjgl.system.MemoryUtil;
import ro.cartierrp.crppackoptimizer.loader.KnownSizeInputStream;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ResourceByteBufferReaderTest {
	@TempDir Path tempDir;

	@Test
	void knownSizeStreamReadsExactBytesWithExactInitialAllocation() throws Exception {
		byte[] payload = new byte[40_000];
		for (int i = 0; i < payload.length; i++) payload[i] = (byte) (i * 31 + 7);
		KnownSizeInputStream stream = new KnownSizeInputStream(new ByteArrayInputStream(payload), payload.length);

		ByteBuffer buffer = ResourceByteBufferReader.readOrNull(stream);
		assertNotNull(buffer);
		try {
			assertEquals(payload.length, buffer.capacity(), "Exact initial allocation avoids memRealloc");
			assertEquals(payload.length, buffer.remaining());
			byte[] actual = new byte[buffer.remaining()];
			buffer.get(actual);
			assertArrayEquals(payload, actual);
		} finally {
			MemoryUtil.memFree(buffer);
		}
	}

	@Test
	void streamExceedingHintGrowsCleanlyWithoutTruncating() throws Exception {
		byte[] payload = new byte[20_000];
		for (int i = 0; i < payload.length; i++) payload[i] = (byte) (i ^ 0x5A);
		KnownSizeInputStream underHinted = new KnownSizeInputStream(new ByteArrayInputStream(payload), 128);

		ByteBuffer buffer = ResourceByteBufferReader.readOrNull(underHinted);
		assertNotNull(buffer);
		try {
			assertEquals(payload.length, buffer.remaining());
			byte[] actual = new byte[buffer.remaining()];
			buffer.get(actual);
			assertArrayEquals(payload, actual);
		} finally {
			MemoryUtil.memFree(buffer);
		}
	}

	@Test
	void ioErrorDuringReadPropagatesWithoutLeakingBuffer() {
		InputStream failing = new InputStream() {
			int count;
			@Override public int read() throws IOException {
				if (++count > 32) throw new IOException("simulated read error");
				return 0x42;
			}
		};
		assertThrows(IOException.class, () -> ResourceByteBufferReader.readOrNull(failing));
	}

	@Test
	void fileInputStreamDelegatesToVanilla() throws Exception {
		Path file = tempDir.resolve("sample.bin");
		Files.write(file, new byte[]{1, 2, 3, 4});
		try (FileInputStream fis = new FileInputStream(file.toFile())) {
			assertNull(ResourceByteBufferReader.readOrNull(fis));
		}
	}
}
