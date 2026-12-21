package ro.cartierrp.crppackoptimizer.loader;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ro.cartierrp.crppackoptimizer.config.OptimizationPlan;
import ro.cartierrp.crppackoptimizer.config.PackForgeConfig;
import ro.cartierrp.crppackoptimizer.config.ReloadFeatureSnapshot;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class Wave3LoaderTest {
	@TempDir
	Path tempDir;

	private ReloadExecutionContext context;

	@AfterEach
	void cleanup() {
		ReloadExecutionContext.finish(context);
	}

	@Test
	void packIndexMcmetaFilterAndDirectoryBucketsMatchFullScan() throws Exception {
		Path zipPath = tempDir.resolve("buckets.zip");
		try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zipPath))) {
			writeEntry(out, "pack.mcmeta", "{}");
			writeEntry(out, "assets/crp/textures/car.png", "png");
			writeEntry(out, "assets/crp/textures/car.png.mcmeta", "{\"animation\":{}}");
			writeEntry(out, "assets/crp/textures/sub/wheel.png", "wheel");
			writeEntry(out, "assets/crp/models/item/car.json", "{}");
			writeEntry(out, "overlay/assets/crp/models/item/car.json", "{\"overlay\":true}");
			writeEntry(out, "assets/minecraft/textures/block/stone.png", "stone");
		}
		try (ZipFile zip = new ZipFile(zipPath.toFile())) {
			PackIndex index = PackIndex.build(zip);
			assertTrue(index.bucketCount() >= 3);
			assertTrue(index.mayContainMcmeta("assets/crp/textures/car.png.mcmeta"));
			assertNotNull(index.entryFor("assets/crp/textures/car.png.mcmeta"));
			assertNull(index.entryFor("assets/crp/textures/sub/wheel.png.mcmeta"));
			assertNull(index.entryFor("assets/minecraft/textures/block/stone.png.mcmeta"));

			List<String> crpTex = new ArrayList<>();
			index.forEachFileWithPrefix("assets/crp/textures/", e -> crpTex.add(e.path()));
			assertEquals(List.of(
				"assets/crp/textures/car.png",
				"assets/crp/textures/car.png.mcmeta",
				"assets/crp/textures/sub/wheel.png"
			), crpTex);

			List<String> subTex = new ArrayList<>();
			index.forEachFileWithPrefix("assets/crp/textures/sub/", e -> subTex.add(e.path()));
			assertEquals(List.of("assets/crp/textures/sub/wheel.png"), subTex);

			List<String> missingDir = new ArrayList<>();
			index.forEachFileWithPrefix("assets/crp/sounds/", e -> missingDir.add(e.path()));
			assertTrue(missingDir.isEmpty());

			assertTrue(index.prefixCacheSize() > 0);
			index.clearTransientCaches();
			assertEquals(0, index.prefixCacheSize());
			assertTrue(index.cachesEnabled(), "clearTransientCaches must keep index usable for subsequent reloads");
		}
	}

	@Test
	void zipReadPoolSingleChannelHandlesStoredDeflatedAndHardenedZeroCenSize() throws Exception {
		Path zipPath = tempDir.resolve("hardened-channel.zip");
		byte[] pngBytes = new byte[8192];
		for (int i = 0; i < pngBytes.length; i++) pngBytes[i] = (byte) (i * 31 + 7);
		byte[] jsonBytes = ("{\"model\":\"sedan\",\"pad\":\"" + "x".repeat(400) + "\"}").getBytes(StandardCharsets.UTF_8);

		try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zipPath))) {
			ZipEntry stored = new ZipEntry("assets/crp/textures/sedan.png");
			stored.setMethod(ZipEntry.STORED);
			stored.setSize(pngBytes.length);
			stored.setCompressedSize(pngBytes.length);
			CRC32 crc = new CRC32();
			crc.update(pngBytes);
			stored.setCrc(crc.getValue());
			out.putNextEntry(stored);
			out.write(pngBytes);
			out.closeEntry();

			ZipEntry deflated = new ZipEntry("assets/crp/models/sedan.json");
			out.putNextEntry(deflated);
			out.write(jsonBytes);
			out.closeEntry();
		}

		// Zero CEN uncompressed sizes as HardenedZip does.
		zeroCenUncompressedSizes(zipPath);

		try (ZipReadPool pool = new ZipReadPool(zipPath.toFile(), 8)) {
			ExecutorService exec = Executors.newFixedThreadPool(8);
			try {
				List<Callable<Void>> tasks = new ArrayList<>();
				for (int i = 0; i < 40; i++) {
					final int idx = i;
					tasks.add(() -> {
						if ((idx & 1) == 0) {
							try (InputStream is = pool.open("assets/crp/textures/sedan.png",
								() -> new ByteArrayInputStream(new byte[0]), f -> fail(f.cause()))) {
								assertInstanceOf(KnownSizeInputStream.class, is);
								assertEquals(pngBytes.length, ((KnownSizeInputStream) is).knownSize());
								assertArrayEquals(pngBytes, is.readAllBytes());
							}
						} else {
							try (InputStream is = pool.open("assets/crp/models/sedan.json",
								() -> new ByteArrayInputStream(new byte[0]), f -> fail(f.cause()))) {
								assertArrayEquals(jsonBytes, is.readAllBytes());
							}
						}
						return null;
					});
				}
				for (Future<Void> f : exec.invokeAll(tasks)) {
					f.get();
				}
				assertEquals(1, pool.openHandleCount(), "Lock-free FileChannel pool must hold only 1 handle");
			} finally {
				exec.shutdownNow();
			}
		}
	}

	@Test
	void preparationExecutorDoesNotDoubleWrapBoundContext() {
		ReloadFeatureSnapshot snap = new ReloadFeatureSnapshot(
			true, false, true, false, false, false, false, false, false, false,
			false, false, false, 1, false, false, false, false, false, false,
			false, false, 1, false, 1, false, 1, Set.of(), false, 1,
			false, false, false, false, false, false, false, 0, Thread.NORM_PRIORITY,
			false, false, false, false, false, 1, false, 64, OptimizationPlan.capture(PackForgeConfig.get())
		);
		context = ReloadExecutionContext.startForTesting(snap);
		Executor raw = Runnable::run;
		Executor bound = ReloadExecutionContext.bindPreparationExecutor(context, raw);
		assertSame(bound, ReloadExecutionContext.bindPreparationExecutor(context, bound));
		Executor listenerExec = ReloadListenerTelemetry.prepareExecutor(context, "ModelManager", bound);
		assertSame(bound, listenerExec, "When telemetry/status are off and outer executor is bound, avoid double wrapping");
	}

	@Test
	void frameBudgetedApplyExecutorPumpsEventsAfterBudget() throws Exception {
		AtomicInteger pumps = new AtomicInteger();
		AtomicInteger ran = new AtomicInteger();
		FrameBudgetedApplyExecutor exec = new FrameBudgetedApplyExecutor(Runnable::run, 5_000_000L, pumps::incrementAndGet);
		exec.execute(() -> {
			ran.incrementAndGet();
			try { Thread.sleep(10); } catch (InterruptedException ignored) {}
		});
		exec.execute(ran::incrementAndGet);
		assertEquals(2, ran.get());
		assertTrue(pumps.get() >= 1);
	}

	private static void writeEntry(ZipOutputStream out, String name, String content) throws IOException {
		out.putNextEntry(new ZipEntry(name));
		out.write(content.getBytes(StandardCharsets.UTF_8));
		out.closeEntry();
	}

	private static void zeroCenUncompressedSizes(Path path) throws IOException {
		byte[] raw = Files.readAllBytes(path);
		int eocd = -1;
		for (int i = raw.length - 22; i >= 0; i--) {
			if (raw[i] == 0x50 && raw[i + 1] == 0x4b && raw[i + 2] == 0x05 && raw[i + 3] == 0x06) {
				eocd = i;
				break;
			}
		}
		assertTrue(eocd >= 0);
		int cenOff = ByteBuffer.wrap(raw, eocd + 16, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
		int pos = cenOff;
		while (pos < eocd && raw[pos] == 0x50 && raw[pos + 1] == 0x4b && raw[pos + 2] == 0x01 && raw[pos + 3] == 0x02) {
			raw[pos + 24] = 0;
			raw[pos + 25] = 0;
			raw[pos + 26] = 0;
			raw[pos + 27] = 0;
			int nLen = ByteBuffer.wrap(raw, pos + 28, 2).order(ByteOrder.LITTLE_ENDIAN).getShort() & 0xffff;
			int xLen = ByteBuffer.wrap(raw, pos + 30, 2).order(ByteOrder.LITTLE_ENDIAN).getShort() & 0xffff;
			int cLen = ByteBuffer.wrap(raw, pos + 32, 2).order(ByteOrder.LITTLE_ENDIAN).getShort() & 0xffff;
			pos += 46 + nLen + xLen + cLen;
		}
		Files.write(path, raw);
	}
}
