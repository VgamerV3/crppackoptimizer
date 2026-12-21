package ro.cartierrp.crppackoptimizer.client.mixin.tick;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Scales ClientLevel.animateTick probe count by ParticleStatus (ALL=667, DECREASED=192, MINIMAL=48)
 * and caches EnvironmentAttributeSystem ambient particle lookups per section within each tick.
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelAnimateTickMixin {
	@Shadow @Final private Minecraft minecraft;

	@Unique
	private final Long2ObjectOpenHashMap<Object> crppackoptimizer$ambientAttrCache = new Long2ObjectOpenHashMap<>(32);

	@Inject(method = "animateTick", at = @At("HEAD"))
	private void crppackoptimizer$clearAmbientCacheStart(int x, int y, int z, CallbackInfo ci) {
		if (!this.crppackoptimizer$ambientAttrCache.isEmpty()) {
			this.crppackoptimizer$ambientAttrCache.clear();
		}
	}

	@Inject(method = "animateTick", at = @At("RETURN"))
	private void crppackoptimizer$clearAmbientCacheEnd(int x, int y, int z, CallbackInfo ci) {
		if (!this.crppackoptimizer$ambientAttrCache.isEmpty()) {
			this.crppackoptimizer$ambientAttrCache.clear();
		}
	}

	@ModifyConstant(method = "animateTick", constant = @Constant(intValue = 667))
	private int crppackoptimizer$scaleAnimateTickProbes(int originalProbes) {
		if (!FeatureFlags.clientTickOptimizationsEnabled() || this.minecraft == null || this.minecraft.options == null) {
			return originalProbes;
		}
		ParticleStatus status = this.minecraft.options.particles().get();
		if (status == ParticleStatus.MINIMAL) {
			return 48;
		}
		if (status == ParticleStatus.DECREASED) {
			return 192;
		}
		return originalProbes;
	}

	@WrapOperation(
		method = "doAnimateTick",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/world/attribute/EnvironmentAttributeSystem;getValue(Lnet/minecraft/world/attribute/EnvironmentAttribute;Lnet/minecraft/core/BlockPos;)Ljava/lang/Object;"
		)
	)
	private Object crppackoptimizer$cacheAmbientAttributePerTick(
		EnvironmentAttributeSystem system,
		EnvironmentAttribute<?> attribute,
		BlockPos pos,
		Operation<Object> original
	) {
		if (!FeatureFlags.clientTickOptimizationsEnabled()) {
			return original.call(system, attribute, pos);
		}
		long sectionKey = SectionPos.asLong(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
		Object cached = this.crppackoptimizer$ambientAttrCache.get(sectionKey);
		if (cached != null) {
			return cached;
		}
		Object value = original.call(system, attribute, pos);
		if (value != null) {
			this.crppackoptimizer$ambientAttrCache.put(sectionKey, value);
		}
		return value;
	}
}
