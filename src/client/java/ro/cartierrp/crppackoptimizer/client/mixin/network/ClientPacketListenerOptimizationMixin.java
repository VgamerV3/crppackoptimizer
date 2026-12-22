package ro.cartierrp.crppackoptimizer.client.mixin.network;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.CommonListenerCookie;
import net.minecraft.core.SectionPos;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.client.render.GuiCacheFbo;
import ro.cartierrp.crppackoptimizer.client.render.ItemDisplayRenderCache;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.network.CrpHandshakeState;
import ro.cartierrp.crppackoptimizer.network.CrpPerfHintPayload;
import ro.cartierrp.crppackoptimizer.network.CrpUiState;
import ro.cartierrp.crppackoptimizer.network.CrpUiStatePayload;

import java.util.BitSet;
import java.util.Iterator;

/**
 * Handles ClientPacketListener runtime optimizations and optional CRP handshake:
 * - Skips redundant byte[2048].clone() in readSectionList on multiplayer TCP connections.
 * - Sends coarse 16-byte crp:client_caps on multiplayer join.
 * - Handles optional 4-byte crp:perf_hint payloads from the server.
 * - Resets handshake and HUD cache state on disconnect.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerOptimizationMixin extends ClientCommonPacketListenerImpl {
	@Shadow private ClientLevel level;

	protected ClientPacketListenerOptimizationMixin(Minecraft mc, Connection conn, CommonListenerCookie cookie) {
		super(mc, conn, cookie);
	}

	@Inject(method = "readSectionList", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$skipLightCloneOnMultiplayerTcp(
		int chunkX,
		int chunkZ,
		LevelLightEngine lightEngine,
		LightLayer layer,
		BitSet skyYMask,
		BitSet emptySkyYMask,
		Iterator<byte[]> updates,
		boolean updateSections,
		CallbackInfo ci
	) {
		if (!FeatureFlags.clientTickOptimizationsEnabled() || this.connection == null || this.connection.isMemoryConnection()) {
			return;
		}
		int sectionCount = lightEngine.getLightSectionCount();
		int minSection = lightEngine.getMinLightSection();
		for (int i = 0; i < sectionCount; i++) {
			int sectionY = minSection + i;
			boolean hasData = skyYMask.get(i);
			boolean isEmpty = emptySkyYMask.get(i);
			if (hasData || isEmpty) {
				lightEngine.queueSectionData(
					layer,
					SectionPos.of(chunkX, sectionY, chunkZ),
					hasData ? new DataLayer(updates.next()) : new DataLayer()
				);
				if (updateSections && this.level != null) {
					this.level.setSectionDirtyWithNeighbors(chunkX, sectionY, chunkZ);
				}
			}
		}
		ci.cancel();
	}

	@Inject(method = "handleLogin", at = @At("TAIL"))
	private void crppackoptimizer$sendClientCapsOnJoin(ClientboundLoginPacket packet, CallbackInfo ci) {
		GuiCacheFbo.invalidate();
		if (this.connection == null || this.connection.isMemoryConnection()) {
			return;
		}
		CrpHandshakeState.onMultiplayerJoin();
		if (FeatureFlags.crpHandshakeEnabled()) {
			this.connection.send(new ServerboundCustomPayloadPacket(CrpHandshakeState.buildClientCaps()));
		}
	}

	@Inject(method = "handleCustomPayload", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$handlePerfHintPayload(CustomPacketPayload payload, CallbackInfo ci) {
		if (payload instanceof CrpPerfHintPayload hint && FeatureFlags.crpHandshakeEnabled()) {
			CrpHandshakeState.applyPerfHint(hint);
			ci.cancel();
			return;
		}
		if (payload instanceof CrpUiStatePayload uiState && FeatureFlags.crpHandshakeEnabled()) {
			CrpUiState.applyState(uiState);
			ci.cancel();
		}
	}

	@Inject(method = "close", at = @At("HEAD"))
	private void crppackoptimizer$resetHandshakeOnClose(CallbackInfo ci) {
		CrpHandshakeState.onDisconnect();
		CrpUiState.onDisconnect();
		GuiCacheFbo.invalidate();
		ItemDisplayRenderCache.clear();
	}
}
