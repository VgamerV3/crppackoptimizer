package ro.cartierrp.crppackoptimizer.client.mixin.tick;

import net.minecraft.client.ClientRecipeBook;
import net.minecraft.client.gui.screens.recipebook.RecipeCollection;
import net.minecraft.world.item.crafting.ExtendedRecipeBookCategory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.util.List;

/**
 * Defers ClientRecipeBook.rebuildCollections() until recipe collections are
 * actually read, eliminating login-time recipe grouping spikes.
 */
@Mixin(ClientRecipeBook.class)
public abstract class LazyRecipeBookMixin {
	@Shadow public abstract void rebuildCollections();

	@Unique private boolean crppackoptimizer$dirty;
	@Unique private boolean crppackoptimizer$rebuilding;

	@Inject(method = "rebuildCollections", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$deferRebuild(CallbackInfo ci) {
		if (!FeatureFlags.clientTickOptimizationsEnabled() || this.crppackoptimizer$rebuilding) {
			return;
		}
		this.crppackoptimizer$dirty = true;
		ci.cancel();
	}

	@Inject(method = "getCollections", at = @At("HEAD"))
	private void crppackoptimizer$flushBeforeGetAll(CallbackInfoReturnable<List<RecipeCollection>> cir) {
		this.crppackoptimizer$ensureRebuilt();
	}

	@Inject(method = "getCollection", at = @At("HEAD"))
	private void crppackoptimizer$flushBeforeGetTab(
		ExtendedRecipeBookCategory category,
		CallbackInfoReturnable<List<RecipeCollection>> cir
	) {
		this.crppackoptimizer$ensureRebuilt();
	}

	@Unique
	private void crppackoptimizer$ensureRebuilt() {
		if (!this.crppackoptimizer$dirty || this.crppackoptimizer$rebuilding) {
			return;
		}
		this.crppackoptimizer$dirty = false;
		this.crppackoptimizer$rebuilding = true;
		try {
			this.rebuildCollections();
		} finally {
			this.crppackoptimizer$rebuilding = false;
		}
	}
}
