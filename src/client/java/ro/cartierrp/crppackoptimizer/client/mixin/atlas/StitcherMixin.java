package ro.cartierrp.crppackoptimizer.client.mixin.atlas;

import com.google.common.collect.ImmutableList;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.TextureFilteringMethod;
import net.minecraft.client.renderer.texture.Stitcher;
import net.minecraft.client.renderer.texture.StitcherException;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.client.atlas.AtlasLoadInvocation;
import ro.cartierrp.crppackoptimizer.client.atlas.SkylineAtlasPacker;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Replaces power-of-two doubling with a 64px-aligned Skyline-BL NPOT packer,
 * rounds {@code minecraft:textures/atlas/items.png} up to power-of-two storage
 * dimensions for exact float32 UV division, and drops unnecessary sprite padding
 * when {@code mipLevel == 0} and texture filtering is
 * {@link TextureFilteringMethod#NONE}.
 */
@Mixin(Stitcher.class)
public abstract class StitcherMixin<T extends Stitcher.Entry> {
	@Unique
	private static final Logger CRPPACKOPTIMIZER$LOGGER = LogUtils.getLogger();

	@Shadow @Final private static Comparator<Stitcher.Holder<?>> HOLDER_COMPARATOR;
	@Shadow @Final private int mipLevel;
	@Shadow @Final private List<Stitcher.Holder<T>> texturesToBeStitched;
	@Shadow private int storageX;
	@Shadow private int storageY;
	@Shadow @Final private int maxWidth;
	@Shadow @Final private int maxHeight;
	@Shadow @Final @Mutable private int padding;

	@Unique
	private List<PlacedHolder<T>> crppackoptimizer$placements;

	@Inject(method = "<init>(IIII)V", at = @At("TAIL"))
	private void crppackoptimizer$zeroPaddingWhenUnfiltered(
		int maxWidth,
		int maxHeight,
		int mipLevel,
		int extraPadding,
		CallbackInfo ci
	) {
		if (!FeatureFlags.reloadOptimizerEnabled()) {
			return;
		}
		if (mipLevel == 0 && extraPadding == 0) {
			Minecraft mc = Minecraft.getInstance();
			if (mc == null || mc.options == null
				|| mc.options.textureFiltering().get() == TextureFilteringMethod.NONE) {
				this.padding = 0;
			}
		}
	}

	@WrapMethod(method = "stitch")
	private void crppackoptimizer$skylineStitch(Operation<Void> original) {
		if (!FeatureFlags.reloadOptimizerEnabled() || this.texturesToBeStitched.isEmpty()) {
			this.crppackoptimizer$placements = null;
			original.call();
			return;
		}

		List<Stitcher.Holder<T>> sorted = new ArrayList<>(this.texturesToBeStitched);
		sorted.sort(HOLDER_COMPARATOR);

		List<SkylineAtlasPacker.Rect> rects = new ArrayList<>(sorted.size());
		for (int i = 0; i < sorted.size(); i++) {
			Stitcher.Holder<T> holder = sorted.get(i);
			rects.add(new SkylineAtlasPacker.Rect(i, holder.width(), holder.height()));
		}

		int alignment = SkylineAtlasPacker.alignmentForMip(this.mipLevel);
		Identifier currentAtlas = AtlasLoadInvocation.currentStitchAtlas();
		boolean roundToPowerOfTwo = currentAtlas != null && SkylineAtlasPacker.requiresPowerOfTwo(currentAtlas.toString());
		SkylineAtlasPacker.Result result = SkylineAtlasPacker.pack(rects, this.maxWidth, this.maxHeight, alignment);
		if (!result.success()) {
			int failIdx = result.failingId();
			Stitcher.Holder<T> failing = failIdx >= 0 && failIdx < sorted.size() ? sorted.get(failIdx) : sorted.get(0);
			ImmutableList<Stitcher.Entry> allEntries = sorted.stream()
				.map(Stitcher.Holder::entry)
				.collect(ImmutableList.toImmutableList());
			throw new StitcherException(failing.entry(), allEntries);
		}

		List<PlacedHolder<T>> placed = new ArrayList<>(result.placements().size());
		for (SkylineAtlasPacker.Placement p : result.placements()) {
			placed.add(new PlacedHolder<>(sorted.get(p.id()).entry(), p.x(), p.y()));
		}
		int finalWidth = result.width();
		int finalHeight = result.height();
		if (roundToPowerOfTwo) {
			finalWidth = Math.min(this.maxWidth, SkylineAtlasPacker.smallestEncompassingPowerOfTwo(finalWidth));
			finalHeight = Math.min(this.maxHeight, SkylineAtlasPacker.smallestEncompassingPowerOfTwo(finalHeight));
			if (finalWidth != result.width() || finalHeight != result.height()) {
				CRPPACKOPTIMIZER$LOGGER.info(
					"CRPPackOptimizer rounded {} atlas {}x{} -> {}x{} (PoT for exact float32 UV precision)",
					currentAtlas, result.width(), result.height(), finalWidth, finalHeight
				);
			}
		}
		this.crppackoptimizer$placements = placed;
		this.storageX = finalWidth;
		this.storageY = finalHeight;
	}

	@WrapMethod(method = "gatherSprites")
	private void crppackoptimizer$gatherSkylineSprites(
		Stitcher.SpriteLoader<T> output,
		Operation<Void> original
	) {
		List<PlacedHolder<T>> placed = this.crppackoptimizer$placements;
		if (placed == null) {
			original.call(output);
			return;
		}
		int pad = this.padding;
		for (PlacedHolder<T> entry : placed) {
			output.load(entry.entry(), entry.x(), entry.y(), pad);
		}
	}

	@Unique
	private record PlacedHolder<E extends Stitcher.Entry>(E entry, int x, int y) {}
}
