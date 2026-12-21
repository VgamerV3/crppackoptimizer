package ro.cartierrp.crppackoptimizer.client.gl;

import java.util.ArrayList;
import java.util.List;

/**
 * Tracks DynamicGpuDataStorageMapped instances with dirty CPU mirrors on
 * non-persistent-mapping GL 4.0 GPUs so they flush once right before drawing.
 */
public final class DynamicMirrorRegistry {
	public interface FlushableMirror {
		void crppackoptimizer$flushDirtyMirror();
	}

	private static final List<FlushableMirror> DIRTY = new ArrayList<>(16);

	public static void markDirty(FlushableMirror mirror) {
		if (mirror != null) {
			DIRTY.add(mirror);
		}
	}

	public static void flushAllDirty() {
		int size = DIRTY.size();
		if (size == 0) {
			return;
		}
		for (int i = 0; i < size; i++) {
			DIRTY.get(i).crppackoptimizer$flushDirtyMirror();
		}
		DIRTY.clear();
	}

	public static void clearForTests() {
		DIRTY.clear();
	}

	private DynamicMirrorRegistry() {}
}
