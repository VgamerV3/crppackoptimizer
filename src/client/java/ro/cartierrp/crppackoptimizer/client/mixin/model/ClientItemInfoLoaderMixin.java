package ro.cartierrp.crppackoptimizer.client.mixin.model;

import com.google.gson.JsonElement;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import net.minecraft.client.renderer.item.ClientItem;
import net.minecraft.client.resources.model.ClientItemInfoLoader;
import net.minecraft.util.StrictJsonParser;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import ro.cartierrp.crppackoptimizer.client.model.FastClientItemParser;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;

/**
 * Intercepts {@code ClientItemInfoLoader} JSON parsing to run the streaming
 * {@link FastClientItemParser} before falling back to Gson DOM + DFU {@code ClientItem.CODEC}.
 */
@Mixin(ClientItemInfoLoader.class)
public abstract class ClientItemInfoLoaderMixin {
	@Unique
	private static final ThreadLocal<String> CRPPACKOPTIMIZER$PENDING_RAW = new ThreadLocal<>();

	@WrapOperation(
		method = "lambda$scheduleLoad$3",
		require = 0,
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/util/StrictJsonParser;parse(Ljava/io/Reader;)Lcom/google/gson/JsonElement;"
		)
	)
	private static JsonElement crppackoptimizer$captureRawItemJson(
		Reader reader,
		Operation<JsonElement> original
	) {
		if (!FeatureFlags.reloadOptimizerEnabled()) {
			return original.call(reader);
		}
		try {
			StringBuilder sb = new StringBuilder(512);
			char[] buf = new char[4096];
			int n;
			while ((n = reader.read(buf)) >= 0) {
				sb.append(buf, 0, n);
			}
			CRPPACKOPTIMIZER$PENDING_RAW.set(sb.toString());
			return com.google.gson.JsonNull.INSTANCE;
		} catch (IOException e) {
			CRPPACKOPTIMIZER$PENDING_RAW.remove();
			return original.call(reader);
		}
	}

	@WrapOperation(
		method = "lambda$scheduleLoad$3",
		require = 0,
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/serialization/Codec;parse(Lcom/mojang/serialization/DynamicOps;Ljava/lang/Object;)Lcom/mojang/serialization/DataResult;"
		)
	)
	@SuppressWarnings("unchecked")
	private static <A, T> DataResult<A> crppackoptimizer$fastParseClientItem(
		Codec<A> codec,
		DynamicOps<T> ops,
		T input,
		Operation<DataResult<A>> original
	) {
		String raw = CRPPACKOPTIMIZER$PENDING_RAW.get();
		if (raw == null) {
			return original.call(codec, ops, input);
		}
		CRPPACKOPTIMIZER$PENDING_RAW.remove();
		if (codec == ClientItem.CODEC) {
			ClientItem parsed = FastClientItemParser.parseOrFallback(raw, (DynamicOps<JsonElement>) ops);
			if (parsed != null) {
				return DataResult.success((A) parsed);
			}
		}
		JsonElement dom = StrictJsonParser.parse(new StringReader(raw));
		return original.call(codec, ops, (T) dom);
	}
}
