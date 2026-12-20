package ro.cartierrp.crppackoptimizer.client.shader;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OitPipelinesTest {
	@Test
	void dropsOnlyOitPipelinesAndKeepsOrder() {
		List<String> in = List.of("pipeline/text", "pipeline/oit_accumulate_text", "pipeline/gui_text", "pipeline/oit_depth_bounds_item", "pipeline/foit");
		assertEquals(List.of("pipeline/text", "pipeline/gui_text", "pipeline/foit"), OitPipelines.withoutOit(in, Function.identity()));
	}
}
