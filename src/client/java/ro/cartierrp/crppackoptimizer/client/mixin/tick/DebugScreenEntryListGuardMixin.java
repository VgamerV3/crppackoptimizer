package ro.cartierrp.crppackoptimizer.client.mixin.tick;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.datafixers.DataFixer;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.components.debug.DebugScreenEntryList;
import net.minecraft.util.datafix.DataFixTypes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Guards DebugScreenEntryList loading against invoking DataFixerUpper when the
 * serialized debug profile is already at the current data version.
 */
@Mixin(DebugScreenEntryList.class)
public abstract class DebugScreenEntryListGuardMixin {
	@WrapOperation(
		method = "<init>",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/util/datafix/DataFixTypes;wrapCodec(Lcom/mojang/serialization/Codec;Lcom/mojang/datafixers/DataFixer;I)Lcom/mojang/serialization/Codec;"
		)
	)
	private <A> Codec<A> crppackoptimizer$guardDebugProfileCodec(
		DataFixTypes type,
		Codec<A> baseCodec,
		DataFixer fixer,
		int defaultVersion,
		Operation<Codec<A>> original
	) {
		if (!FeatureFlags.clientTickOptimizationsEnabled()) {
			return original.call(type, baseCodec, fixer, defaultVersion);
		}
		Codec<A> wrapped = original.call(type, baseCodec, fixer, defaultVersion);
		int currentVersion = SharedConstants.getCurrentVersion().dataVersion().version();
		return Codec.of(
			wrapped,
			new com.mojang.serialization.Decoder<A>() {
				@Override
				public <T> DataResult<com.mojang.datafixers.util.Pair<A, T>> decode(
					com.mojang.serialization.DynamicOps<T> ops,
					T input
				) {
					if (input instanceof JsonObject obj && obj.has("DataVersion")) {
						JsonElement verEl = obj.get("DataVersion");
						if (verEl.isJsonPrimitive() && verEl.getAsJsonPrimitive().isNumber()
							&& verEl.getAsInt() == currentVersion) {
							return baseCodec.decode(ops, input);
						}
					}
					return wrapped.decode(ops, input);
				}
			}
		);
	}
}
