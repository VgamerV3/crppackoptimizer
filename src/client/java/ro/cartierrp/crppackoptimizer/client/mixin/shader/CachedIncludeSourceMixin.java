package ro.cartierrp.crppackoptimizer.client.mixin.shader;

import com.mojang.renderpearl.api.pipeline.ShaderSource;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.client.shader.IncludeSourceHashRegistry;

/**
 * Captures Java-side SHA-256 hashes for {@link ShaderSource.CachedIncludeSource}
 * entries upon creation and removes them before native memory is freed.
 */
@Mixin(ShaderSource.CachedIncludeSource.class)
public abstract class CachedIncludeSourceMixin {
	@Shadow @Final private long includeResultPtr;

	@Inject(method = "create", at = @At("RETURN"))
	private static void crppackoptimizer$recordIncludeHash(
		Identifier id,
		String content,
		CallbackInfoReturnable<ShaderSource.CachedIncludeSource> cir
	) {
		ShaderSource.CachedIncludeSource created = cir.getReturnValue();
		if (created != null) {
			IncludeSourceHashRegistry.register(created.includeResultPtr(), content);
		}
	}

	@Inject(method = "createError", at = @At("RETURN"))
	private static void crppackoptimizer$recordIncludeErrorHash(
		String message,
		CallbackInfoReturnable<ShaderSource.CachedIncludeSource> cir
	) {
		ShaderSource.CachedIncludeSource created = cir.getReturnValue();
		if (created != null) {
			IncludeSourceHashRegistry.register(created.includeResultPtr(), message);
		}
	}

	@Inject(method = "close", at = @At("HEAD"))
	private void crppackoptimizer$removeIncludeHash(CallbackInfo ci) {
		IncludeSourceHashRegistry.unregister(this.includeResultPtr);
	}
}
