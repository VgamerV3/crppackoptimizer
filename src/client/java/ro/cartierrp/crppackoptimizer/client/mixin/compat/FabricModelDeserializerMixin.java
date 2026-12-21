package ro.cartierrp.crppackoptimizer.client.mixin.compat;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.resources.model.UnbakedModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import ro.cartierrp.crppackoptimizer.client.model.FastCuboidModelParser;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.io.Reader;

/**
 * Integrates {@link FastCuboidModelParser} cleanly with Fabric's
 * {@code fabric-model-loading-api-v1} deserialization path so standard cuboid models
 * use streaming parsing and deferred geometry while custom {@code fabric:type} models
 * receive a fresh {@link Reader} over the exact original JSON.
 */
@Pseudo
@Mixin(targets = "net.fabricmc.fabric.impl.client.model.loading.UnbakedModelDeserializerRegistry", remap = false)
public abstract class FabricModelDeserializerMixin {
	@WrapMethod(
		method = "deserialize(Ljava/io/Reader;)Lnet/minecraft/client/resources/model/UnbakedModel;",
		require = 0
	)
	private static UnbakedModel crppackoptimizer$fastFabricDeserialize(
		Reader reader,
		Operation<UnbakedModel> original
	) {
		if (!FeatureFlags.reloadOptimizerEnabled()) {
			return original.call(reader);
		}
		return FastCuboidModelParser.parseOrDelegate(reader, original::call);
	}
}
