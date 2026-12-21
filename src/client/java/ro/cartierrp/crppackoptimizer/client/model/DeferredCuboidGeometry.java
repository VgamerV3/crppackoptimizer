package ro.cartierrp.crppackoptimizer.client.model;

import net.minecraft.client.renderer.block.dispatch.ModelState;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelDebugName;
import net.minecraft.client.resources.model.cuboid.CuboidModelElement;
import net.minecraft.client.resources.model.cuboid.UnbakedCuboidGeometry;
import net.minecraft.client.resources.model.geometry.QuadCollection;
import net.minecraft.client.resources.model.geometry.UnbakedGeometry;
import net.minecraft.client.resources.model.sprite.TextureSlots;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Header-only {@link UnbakedGeometry} that retains only the compact UTF-8 bytes
 * of a model's {@code "elements"} array until {@link #bake} is actually invoked.
 *
 * <p>Reference-counts deferred item model wrappers so parent geometry shared across
 * multiple skins or item variants is only released after the last deferred wrapper
 * finishes baking.</p>
 */
public final class DeferredCuboidGeometry implements UnbakedGeometry {
	private volatile byte[] elementsJsonUtf8;
	private volatile List<CuboidModelElement> parsedElements;
	private final AtomicInteger pendingDeferredUsers = new AtomicInteger();

	public DeferredCuboidGeometry(byte[] elementsJsonUtf8) {
		this.elementsJsonUtf8 = elementsJsonUtf8;
	}

	/** Registers a deferred item model wrapper that will eventually bake this geometry. */
	public void retainDeferredUser() {
		this.pendingDeferredUsers.incrementAndGet();
	}

	/**
	 * Releases one deferred item model wrapper reference; frees the raw UTF-8
	 * element bytes only once the final deferred user has baked.
	 */
	public void releaseDeferredUser() {
		if (this.pendingDeferredUsers.decrementAndGet() <= 0) {
			this.pendingDeferredUsers.set(0);
			this.releaseRawBytes();
		}
	}

	public int pendingDeferredUsers() {
		return this.pendingDeferredUsers.get();
	}

	@Override
	public QuadCollection bake(
		TextureSlots textureSlots,
		ModelBaker baker,
		ModelState state,
		ModelDebugName debugName
	) {
		List<CuboidModelElement> elements = this.parsedElements;
		if (elements == null) {
			byte[] raw = this.elementsJsonUtf8;
			if (raw == null) {
				return QuadCollection.EMPTY;
			}
			elements = FastCuboidModelParser.parseElementsJson(new String(raw, StandardCharsets.UTF_8));
			if (elements.isEmpty()) {
				return QuadCollection.EMPTY;
			}
		}
		return UnbakedCuboidGeometry.bake(elements, textureSlots, baker, state, debugName);
	}

	/** Releases the raw UTF-8 element bytes immediately. */
	public void releaseRawBytes() {
		this.elementsJsonUtf8 = null;
		this.parsedElements = null;
	}

	public int rawByteLength() {
		byte[] raw = this.elementsJsonUtf8;
		return raw == null ? 0 : raw.length;
	}
}
