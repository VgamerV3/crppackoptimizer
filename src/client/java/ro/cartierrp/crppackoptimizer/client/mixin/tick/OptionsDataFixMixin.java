package ro.cartierrp.crppackoptimizer.client.mixin.tick;

import net.minecraft.SharedConstants;
import net.minecraft.client.Options;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Pure-Java bypass for Options.dataFix when options.txt is already at the current
 * data version, avoiding eager DataFixerUpper schema loading on startup.
 */
@Mixin(Options.class)
public abstract class OptionsDataFixMixin {
	@Inject(method = "dataFix", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$bypassCurrentVersionDataFix(CompoundTag tag, CallbackInfoReturnable<CompoundTag> cir) {
		if (!FeatureFlags.clientTickOptimizationsEnabled() || tag == null) {
			return;
		}
		int currentVersion = SharedConstants.getCurrentVersion().dataVersion().version();
		int storedVersion = 0;
		try {
			storedVersion = tag.getString("version").map(Integer::parseInt).orElse(0);
		} catch (RuntimeException ignored) {
			return;
		}
		if (storedVersion == currentVersion) {
			cir.setReturnValue(tag);
		}
	}
}
