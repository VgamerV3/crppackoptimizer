package ro.cartierrp.crppackoptimizer.client.shader;

import java.util.List;
import java.util.function.Function;

public final class OitPipelines {
	private OitPipelines() {}

	/** Vanilla 26.3 names every Improved Transparency pipeline `minecraft:pipeline/oit_*`. */
	public static <T> List<T> withoutOit(List<T> pipelines, Function<T, String> path) {
		return pipelines.stream().filter(p -> !path.apply(p).startsWith("pipeline/oit_")).toList();
	}
}
