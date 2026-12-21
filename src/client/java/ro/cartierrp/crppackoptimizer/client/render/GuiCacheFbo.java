package ro.cartierrp.crppackoptimizer.client.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.joml.Vector4f;

/**
 * Optional 12-15 Hz HUD framebuffer cache. Renders the static in-game HUD
 * into an offscreen target every N frames (or immediately when HUD state
 * changes) and composites it with a single fullscreen blended blit on other frames.
 */
public final class GuiCacheFbo {
	private static final Vector4f TRANSPARENT_CLEAR = new Vector4f(0.0f, 0.0f, 0.0f, 0.0f);

	private static TextureTarget cacheTarget;
	private static boolean dirty = true;
	private static boolean hasValidContent = false;
	private static int framesSinceRefresh = 0;

	private static int lastWidth = -1;
	private static int lastHeight = -1;
	private static int lastSelectedSlot = -1;
	private static float lastHealth = -1.0f;
	private static int lastFood = -1;
	private static int lastAir = -1;
	private static int lastExpLevel = -1;
	private static float lastExpProgress = -1.0f;
	private static int lastHurtTime = -1;
	private static int lastInventoryChanges = -1;

	public static void markDirty() {
		dirty = true;
	}

	public static boolean isCacheEligible(Minecraft mc) {
		if (mc == null || mc.level == null || mc.player == null || mc.gui == null) {
			return false;
		}
		if (mc.gui.screen() != null || mc.gui.overlay() != null) {
			return false;
		}
		if (mc.getDebugOverlay() != null && mc.getDebugOverlay().showDebugScreen()) {
			return false;
		}
		return true;
	}

	public static boolean needsRefresh(Minecraft mc, int width, int height, int intervalFrames) {
		if (cacheTarget == null || !hasValidContent || dirty || width != lastWidth || height != lastHeight) {
			return true;
		}
		LocalPlayer player = mc.player;
		if (player != null) {
			int slot = player.getInventory().getSelectedSlot();
			float health = player.getHealth();
			int food = player.getFoodData().getFoodLevel();
			int air = player.getAirSupply();
			int expLvl = player.experienceLevel;
			float expProg = player.experienceProgress;
			int hurt = player.hurtTime;
			int invChanges = player.getInventory().getTimesChanged();
			if (slot != lastSelectedSlot || health != lastHealth || food != lastFood
				|| air != lastAir || expLvl != lastExpLevel || expProg != lastExpProgress
				|| hurt != lastHurtTime || hurt > 0 || invChanges != lastInventoryChanges) {
				return true;
			}
		}
		return framesSinceRefresh >= Math.max(2, intervalFrames);
	}

	public static RenderTarget prepareForRefresh(Minecraft mc, int width, int height) {
		if (cacheTarget == null || cacheTarget.width != width || cacheTarget.height != height) {
			destroy();
			cacheTarget = new TextureTarget("CRP HUD Cache", width, height, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
		}
		RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(
			cacheTarget.getColorTexture(),
			TRANSPARENT_CLEAR,
			cacheTarget.getDepthTexture(),
			0.0
		);
		snapshotState(mc, width, height);
		dirty = false;
		framesSinceRefresh = 0;
		hasValidContent = true;
		return cacheTarget;
	}

	public static void recordCachedFrame() {
		framesSinceRefresh++;
	}

	public static void compositeTo(RenderTarget target) {
		if (cacheTarget == null || !hasValidContent || target == null) {
			return;
		}
		cacheTarget.blitAndBlendToTexture(target.getColorTextureView(), target.getDepthTextureView());
	}

	public static void invalidate() {
		dirty = true;
		hasValidContent = false;
		framesSinceRefresh = 0;
	}

	public static void destroy() {
		if (cacheTarget != null) {
			cacheTarget.destroyBuffers();
			cacheTarget = null;
		}
		invalidate();
	}

	private static void snapshotState(Minecraft mc, int width, int height) {
		lastWidth = width;
		lastHeight = height;
		LocalPlayer player = mc != null ? mc.player : null;
		if (player != null) {
			lastSelectedSlot = player.getInventory().getSelectedSlot();
			lastHealth = player.getHealth();
			lastFood = player.getFoodData().getFoodLevel();
			lastAir = player.getAirSupply();
			lastExpLevel = player.experienceLevel;
			lastExpProgress = player.experienceProgress;
			lastHurtTime = player.hurtTime;
			lastInventoryChanges = player.getInventory().getTimesChanged();
		}
	}

	private GuiCacheFbo() {}
}
