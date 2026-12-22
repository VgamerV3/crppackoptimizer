package ro.cartierrp.crppackoptimizer.client.shader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ro.cartierrp.crppackoptimizer.network.CrpHandshakeState;
import ro.cartierrp.crppackoptimizer.network.CrpUiEscPayload;
import ro.cartierrp.crppackoptimizer.network.CrpUiState;
import ro.cartierrp.crppackoptimizer.network.CrpUiStatePayload;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Wave5VulkanAndUiStateTest {
	private static byte[] makeFakeVkPipelineCache(byte fill) {
		byte[] bytes = new byte[64];
		for (int i = 0; i < bytes.length; i++) {
			bytes[i] = fill;
		}
		ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
		buf.putInt(0, 32); // headerSize
		buf.putInt(4, 1);  // VK_PIPELINE_CACHE_HEADER_VERSION_ONE
		return bytes;
	}

	@Test
	void vulkanPipelineCachePersistsEncryptedAndInvalidatesOnChange(@TempDir Path tmpDir) throws Exception {
		ShaderDiskCache.setRootDirectoryForTesting(tmpDir);
		try {
			byte[] uuidA = new byte[16];
			uuidA[0] = 0x11;
			byte[] uuidB = new byte[16];
			uuidB[0] = 0x22;

			String hwGtx = VulkanPipelineCacheManager.buildHardwareFingerprint("26.3", 0x10DE, 0x1F99, 550, uuidA, "550.0");
			String hwDriverChanged = VulkanPipelineCacheManager.buildHardwareFingerprint("26.3", 0x10DE, 0x1F99, 560, uuidA, "560.0");
			String hwMcChanged = VulkanPipelineCacheManager.buildHardwareFingerprint("26.4", 0x10DE, 0x1F99, 550, uuidA, "550.0");
			String hwGpuChanged = VulkanPipelineCacheManager.buildHardwareFingerprint("26.3", 0x10DE, 0x25A2, 550, uuidB, "550.0");

			assertNotEquals(hwGtx, hwDriverChanged);
			assertNotEquals(hwGtx, hwMcChanged);
			assertNotEquals(hwGtx, hwGpuChanged);

			byte[] payload = makeFakeVkPipelineCache((byte) 0x5A);
			assertTrue(VulkanPipelineCacheManager.isValidVkPipelineCacheHeader(payload));
			assertFalse(VulkanPipelineCacheManager.isValidVkPipelineCacheHeader(new byte[16]));

			assertTrue(VulkanPipelineCacheManager.saveCachedData(hwGtx, "pack-hash-aaa", payload));
			Path cacheFile = VulkanPipelineCacheManager.cacheFileForHwKey(hwGtx);
			assertTrue(Files.isRegularFile(cacheFile));

			// Ensure on-disk bytes are encrypted (not plaintext payload).
			byte[] onDisk = Files.readAllBytes(cacheFile);
			assertNotEquals(payload.length, onDisk.length);

			byte[] loaded = VulkanPipelineCacheManager.loadCachedData(hwGtx, "pack-hash-aaa");
			assertNotNull(loaded);
			assertArrayEquals(payload, loaded);

			// Pack hash mismatch must invalidate and delete stale file.
			assertNull(VulkanPipelineCacheManager.loadCachedData(hwGtx, "pack-hash-bbb"));
			assertFalse(Files.exists(cacheFile));

			// Corrupt file must be rejected safely.
			Files.createDirectories(cacheFile.getParent());
			Files.write(cacheFile, new byte[] {1, 2, 3, 4, 5});
			assertNull(VulkanPipelineCacheManager.loadCachedData(hwGtx, "pack-hash-aaa"));
		} finally {
			ShaderDiskCache.setRootDirectoryForTesting(null);
		}
	}

	@Test
	void gtx1650And4GbDiscreteGpusSelectTierMedium() {
		CrpHandshakeState.resetForTests();
		assertTrue(CrpHandshakeState.isEntry4GbDiscreteGpu("NVIDIA GeForce GTX 1650", 4096));
		assertTrue(CrpHandshakeState.isEntry4GbDiscreteGpu("NVIDIA GeForce GTX 1650 Ti", -1));
		assertTrue(CrpHandshakeState.isEntry4GbDiscreteGpu("NVIDIA GeForce RTX 3050 Laptop GPU", 4096));
		assertFalse(CrpHandshakeState.isEntry4GbDiscreteGpu("NVIDIA GeForce RTX 4070", 12288));

		assertEquals(
			CrpHandshakeState.TIER_MEDIUM,
			CrpHandshakeState.computeAutoTier(12, 6144L * 1024L * 1024L, 32768, false, true, true)
		);
		assertEquals(
			CrpHandshakeState.TIER_HIGH,
			CrpHandshakeState.computeAutoTier(12, 6144L * 1024L * 1024L, 32768, false, true, false)
		);
		CrpHandshakeState.resetForTests();
	}

	@Test
	void uiStateEscFlowUsesTwoTickDebounceAndNoPauseFlash() {
		CrpUiState.resetForTests();
		assertEquals(CrpUiState.EscDecision.PASS_THROUGH, CrpUiState.onEscPressed());

		byte[] stateWire = new CrpUiStatePayload(1, true, true, 42).toBytes();
		assertEquals(4, stateWire.length);
		CrpUiStatePayload decodedState = CrpUiStatePayload.fromBytes(stateWire);
		assertTrue(decodedState.uiOpen());
		assertTrue(decodedState.typing());
		assertEquals(42, decodedState.sequence());

		CrpUiState.applyState(decodedState);
		assertEquals(CrpUiState.EscDecision.EXIT_TYPING, CrpUiState.onEscPressed());
		assertTrue(CrpUiState.isUiOpen());
		assertFalse(CrpUiState.isTyping());
		assertEquals(2, CrpUiState.remainingDebounceTicks());

		// During 2-tick debounce, ESC is swallowed so PauseScreen never flashes.
		assertEquals(CrpUiState.EscDecision.SWALLOW_DEBOUNCE, CrpUiState.onEscPressed());
		CrpUiState.tick();
		assertEquals(CrpUiState.EscDecision.SWALLOW_DEBOUNCE, CrpUiState.onEscPressed());
		CrpUiState.tick();
		assertEquals(0, CrpUiState.remainingDebounceTicks());

		// 2nd ESC after debounce closes the UI cleanly.
		assertEquals(CrpUiState.EscDecision.CLOSE_UI, CrpUiState.onEscPressed());
		assertFalse(CrpUiState.isUiOpen());
		assertEquals(CrpUiState.EscDecision.PASS_THROUGH, CrpUiState.onEscPressed());

		byte[] escWire = new CrpUiEscPayload(1, CrpUiEscPayload.ACTION_CLOSE_UI, 42).toBytes();
		assertEquals(4, escWire.length);
		CrpUiEscPayload decodedEsc = CrpUiEscPayload.fromBytes(escWire);
		assertEquals(1, decodedEsc.version());
		assertEquals(CrpUiEscPayload.ACTION_CLOSE_UI, decodedEsc.action());
		assertEquals(42, decodedEsc.sequence());
	}
}
