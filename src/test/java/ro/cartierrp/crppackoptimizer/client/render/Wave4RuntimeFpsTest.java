package ro.cartierrp.crppackoptimizer.client.render;

import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ro.cartierrp.crppackoptimizer.chunk.EmptyNoOpMap;
import ro.cartierrp.crppackoptimizer.client.gl.DynamicMirrorRegistry;
import ro.cartierrp.crppackoptimizer.client.gl.GlStateShadow;
import ro.cartierrp.crppackoptimizer.config.PackForgeConfig;
import ro.cartierrp.crppackoptimizer.network.CrpClientCapsPayload;
import ro.cartierrp.crppackoptimizer.network.CrpHandshakeState;
import ro.cartierrp.crppackoptimizer.network.CrpPerfHintPayload;
import ro.cartierrp.crppackoptimizer.network.NettyFlushCoordinator;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Wave4RuntimeFpsTest {
	@BeforeEach
	void resetState() {
		WorldResolutionScaler.resetForTests();
		CrpHandshakeState.resetForTests();
		ChunkUploadBudgeter.resetForTests();
		DynamicMirrorRegistry.clearForTests();
		NettyFlushCoordinator.resetForTests();
		GlStateShadow.resetVolatileBindings();
	}

	@Test
	void resolutionScalerEnforcesCartierRpFloorsAndUiNativeSnap() {
		// 50% of 1920x1080 -> 960x540
		var scaled = WorldResolutionScaler.resolveTargetSize("0.5", 100L, List.of(), false, 1920, 1080);
		assertTrue(scaled.scaled());
		assertEquals(960, scaled.width());
		assertEquals(540, scaled.height());

		// Base floor: 256x272 when crprealism is inactive
		var baseFloor = WorldResolutionScaler.resolveTargetSize("0.5", 100L, List.of(), false, 400, 400);
		assertTrue(baseFloor.scaled());
		assertEquals(256, baseFloor.width());
		assertEquals(272, baseFloor.height());

		// Realism floor: width >= 544 when crprealism is active
		var realismFloor = WorldResolutionScaler.resolveTargetSize("0.5", 100L, List.of(), true, 900, 700);
		assertTrue(realismFloor.scaled());
		assertEquals(544, realismFloor.width());
		assertEquals(350, realismFloor.height());

		// Auto-snap to 1.0x native whenever gameTime < 0
		var negativeTime = WorldResolutionScaler.resolveTargetSize("0.5", -1L, List.of(), false, 1920, 1080);
		assertFalse(negativeTime.scaled());
		assertEquals(1920, negativeTime.width());
		assertEquals(1080, negativeTime.height());

		// Auto-snap to 1.0x native whenever requestedPostEffects contains crpuis:*
		var crpUiPass = WorldResolutionScaler.resolveTargetSize(
			"0.5",
			100L,
			List.of(Identifier.fromNamespaceAndPath("crpuis", "phone_blur")),
			false,
			1920,
			1080
		);
		assertFalse(crpUiPass.scaled());
		assertEquals(1920, crpUiPass.width());
		assertEquals(1080, crpUiPass.height());
	}

	@Test
	void dynamicAutoScalerStepsDownAndBackUpWithHysteresis() {
		assertEquals(1.0f, WorldResolutionScaler.currentAutoScale(), 1e-4f);
		// Feed sustained slow frames (60ms vs 33.3ms target for 30 FPS)
		for (int i = 0; i < 60; i++) {
			WorldResolutionScaler.updateAutoScaleWithFrameMs(60.0, 30);
		}
		float steppedDown = WorldResolutionScaler.currentAutoScale();
		assertTrue(steppedDown < 1.0f && steppedDown >= 0.50f, "Expected autoScale to drop, got " + steppedDown);

		// Feed sustained fast frames (10ms)
		for (int i = 0; i < 180; i++) {
			WorldResolutionScaler.updateAutoScaleWithFrameMs(10.0, 30);
		}
		assertTrue(WorldResolutionScaler.currentAutoScale() > steppedDown);
	}

	@Test
	void deadAnimationPostPassDetectionMatchesOnlyWhenRealismInactive() {
		Identifier animChain = Identifier.fromNamespaceAndPath("crpanimations", "main");
		assertTrue(WorldResolutionScaler.isDeadAnimationPostPass(animChain, "crpanimations:body_mark", false));
		assertFalse(WorldResolutionScaler.isDeadAnimationPostPass(animChain, "crpanimations:state_copy", false));
		assertFalse(WorldResolutionScaler.isDeadAnimationPostPass(animChain, "crpanimations:body_mark", true));
		assertFalse(WorldResolutionScaler.isDeadAnimationPostPass(animChain, "crpanimations:other_pass", false));
		assertFalse(WorldResolutionScaler.isDeadAnimationPostPass(
			Identifier.fromNamespaceAndPath("minecraft", "blur"), "body_mark", false));
	}

	@Test
	void crpEntitySafetyProtectsNamespacesAndMapIds() {
		assertTrue(CrpEntitySafety.isProtectedNamespace("crpuis"));
		assertTrue(CrpEntitySafety.isProtectedNamespace("crprealism"));
		assertTrue(CrpEntitySafety.isProtectedNamespace("crpanimations"));
		assertTrue(CrpEntitySafety.isProtectedNamespace("crpdroguri"));
		assertTrue(CrpEntitySafety.isProtectedNamespace("crp_render"));
		assertFalse(CrpEntitySafety.isProtectedNamespace("minecraft"));

		assertTrue(CrpEntitySafety.isProtectedMapId(2_000_000_000));
		assertTrue(CrpEntitySafety.isProtectedMapId(2_100_000_123));
		assertFalse(CrpEntitySafety.isProtectedMapId(1_999_999_999));
	}

	@Test
	void handshakePayloadsRoundTripExactWireSizes() {
		CrpClientCapsPayload caps = new CrpClientCapsPayload(1, CrpHandshakeState.TIER_LOW, 0, true, 1);
		byte[] capsBytes = caps.toBytes();
		assertEquals(16, capsBytes.length);
		assertEquals(caps, CrpClientCapsPayload.fromBytes(capsBytes));

		CrpPerfHintPayload hint = new CrpPerfHintPayload(1, CrpHandshakeState.TIER_LOW, false, 80);
		byte[] hintBytes = hint.toBytes();
		assertEquals(4, hintBytes.length);
		assertEquals(hint, CrpPerfHintPayload.fromBytes(hintBytes));

		CrpHandshakeState.applyPerfHint(hint);
		assertTrue(CrpHandshakeState.isServerHintReceived());
		assertTrue(CrpHandshakeState.isLowTier());
		assertTrue(CrpHandshakeState.isRealismExplicitlyInactive());
		assertEquals(80, CrpHandshakeState.remainingJoinSettleTicks());
		CrpHandshakeState.tickJoinSettle();
		assertEquals(79, CrpHandshakeState.remainingJoinSettleTicks());
	}

	@Test
	void chunkUploadBudgeterPacesJoinSettleBurstsWithGuaranteedForwardProgress() {
		CrpHandshakeState.onMultiplayerJoin();
		assertTrue(ChunkUploadBudgeter.isPacingActive());

		ChunkUploadBudgeter.beginFrame();
		// First large upload always allowed so progress never stalls.
		assertTrue(ChunkUploadBudgeter.canAcceptUpload(3L * 1024L * 1024L));
		ChunkUploadBudgeter.recordUpload(3L * 1024L * 1024L);
		// Subsequent upload in the same frame exceeds join-settle 2 MiB budget.
		assertFalse(ChunkUploadBudgeter.canAcceptUpload(1024L));

		ChunkUploadBudgeter.beginFrame();
		assertTrue(ChunkUploadBudgeter.canAcceptUpload(1024L));
	}

	@Test
	void glStateShadowSkipsDuplicatesNeverShadowsEboAndResetsOnPresent() {
		assertFalse(GlStateShadow.tryShadowUseProgram(7));
		assertTrue(GlStateShadow.tryShadowUseProgram(7));

		assertFalse(GlStateShadow.tryShadowBindVertexArray(3));
		assertTrue(GlStateShadow.tryShadowBindVertexArray(3));

		// GL_ARRAY_BUFFER is shadowed; GL_ELEMENT_ARRAY_BUFFER is never shadowed.
		assertFalse(GlStateShadow.tryShadowBindBuffer(GlStateShadow.GL_ARRAY_BUFFER, 12));
		assertTrue(GlStateShadow.tryShadowBindBuffer(GlStateShadow.GL_ARRAY_BUFFER, 12));
		assertFalse(GlStateShadow.tryShadowBindBuffer(GlStateShadow.GL_ELEMENT_ARRAY_BUFFER, 15));
		assertFalse(GlStateShadow.tryShadowBindBuffer(GlStateShadow.GL_ELEMENT_ARRAY_BUFFER, 15));

		// Deleting buffer invalidates shadow and bumps bufferGeneration.
		int genBefore = GlStateShadow.bufferGeneration();
		GlStateShadow.onBufferDeleted(12);
		assertTrue(GlStateShadow.bufferGeneration() > genBefore);
		assertFalse(GlStateShadow.tryShadowBindBuffer(GlStateShadow.GL_ARRAY_BUFFER, 12));

		// Present resets volatile shadows for overlay safety.
		GlStateShadow.resetVolatileBindings();
		assertFalse(GlStateShadow.tryShadowUseProgram(7));
		assertFalse(GlStateShadow.tryShadowBindVertexArray(3));
	}

	@Test
	void dynamicMirrorRegistryFlushesDirtyMirrorsOnce() {
		AtomicInteger flushes = new AtomicInteger();
		DynamicMirrorRegistry.markDirty(flushes::incrementAndGet);
		DynamicMirrorRegistry.flushAllDirty();
		DynamicMirrorRegistry.flushAllDirty();
		assertEquals(1, flushes.get());
	}

	@Test
	void nettyFlushCoordinatorAlwaysFlushesKeepAliveAndPongImmediately() {
		assertTrue(NettyFlushCoordinator.requiresImmediateFlush(new ServerboundKeepAlivePacket(42L)));
		assertTrue(NettyFlushCoordinator.requiresImmediateFlush(new ServerboundPongPacket(7)));
	}

	@Test
	void emptyNoOpMapSafelyIgnoresRemoveAndClear() {
		EmptyNoOpMap<String, String> map = EmptyNoOpMap.instance();
		assertTrue(map.isEmpty());
		assertEquals(0, map.size());
		assertNull(map.get("missing"));
		assertNull(map.remove("missing"));
		map.clear();
		assertTrue(map.isEmpty());
	}

	@Test
	void blockEntityFrustumDecisionTreatsInsideAndIntersectAsVisibleAndPlanesAsOutside() {
		assertFalse(BlockEntityCullingDecision.isOutsideFrustum(BlockEntityCullingDecision.INSIDE));
		assertFalse(BlockEntityCullingDecision.isOutsideFrustum(BlockEntityCullingDecision.INTERSECT));
		for (int plane = 0; plane < 6; plane++) {
			assertTrue(BlockEntityCullingDecision.isOutsideFrustum(plane), "Plane " + plane + " must cull");
		}
	}

	@Test
	void itemDisplayRenderCacheClearsCleanlyOnReload() {
		ItemDisplayRenderCache.clear();
		assertEquals(0, ItemDisplayRenderCache.size());
	}

	@Test
	void wave4ConfigDefaultsAreSafeAndCopiedCleanly() {
		PackForgeConfig.Cfg defaults = new PackForgeConfig.Cfg();
		assertEquals("1.0", defaults.worldResolutionScale);
		assertTrue(defaults.renderPearlGl4OptimizationsEnabled);
		assertFalse(defaults.hudFrameCacheEnabled);
		assertEquals(4, defaults.hudFrameCacheInterval);
		assertTrue(defaults.displayEntityCullingEnabled);
		assertEquals(512, defaults.lowTierParticleCap);
		assertEquals(32, defaults.audioChannelCap);
		assertTrue(defaults.nettyFlushCoalescingEnabled);
		assertTrue(defaults.crpHandshakeEnabled);

		defaults.worldResolutionScale = "auto";
		defaults.hudFrameCacheEnabled = true;
		PackForgeConfig.Cfg copy = PackForgeConfig.copyOf(defaults);
		assertEquals("auto", copy.worldResolutionScale);
		assertTrue(copy.hudFrameCacheEnabled);
	}
}
