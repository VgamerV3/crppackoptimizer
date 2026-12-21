package ro.cartierrp.crppackoptimizer.client.mixin.tick;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.text2speech.Narrator;
import net.minecraft.client.GameNarrator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.NarratorStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Lazily initializes the OS text-to-speech Narrator only when the user actually
 * enables narration, using Narrator.EMPTY during startup when narrator is OFF.
 */
@Mixin(GameNarrator.class)
public abstract class LazyGameNarratorMixin {
	@Shadow @Final private Minecraft minecraft;
	@Shadow @Final @Mutable private Narrator narrator;
	@Unique private boolean crppackoptimizer$deferredInit;

	@WrapOperation(
		method = "<init>",
		at = @At(value = "INVOKE", target = "Lcom/mojang/text2speech/Narrator;getNarrator()Lcom/mojang/text2speech/Narrator;")
	)
	private Narrator crppackoptimizer$lazyNarratorInit(Operation<Narrator> original) {
		if (!FeatureFlags.clientTickOptimizationsEnabled()) {
			return original.call();
		}
		this.crppackoptimizer$deferredInit = true;
		return Narrator.EMPTY;
	}

	@Inject(method = "<init>", at = @At("TAIL"))
	private void crppackoptimizer$enableIfConfigured(Minecraft mc, CallbackInfo ci) {
		if (this.crppackoptimizer$deferredInit && mc != null && mc.options != null && mc.options.narrator().get() != NarratorStatus.OFF) {
			this.crppackoptimizer$deferredInit = false;
			this.narrator = Narrator.getNarrator();
		}
	}

	@Inject(method = "updateNarratorStatus", at = @At("HEAD"))
	private void crppackoptimizer$initRealNarratorOnEnable(NarratorStatus status, CallbackInfo ci) {
		if (this.crppackoptimizer$deferredInit && status != NarratorStatus.OFF) {
			this.crppackoptimizer$deferredInit = false;
			this.narrator = Narrator.getNarrator();
		}
	}
}
