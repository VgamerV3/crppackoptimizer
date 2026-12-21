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

/**
 * Header-only {@link UnbakedGeometry} that retains only the compact UTF-8 bytes
 * of a model's {@code "elements"} array until {@link #bake} is actually invoked.
 *
 * <p>For 3D item models baked lazily on demand, this avoids retaining hundreds of
 * megabytes of parsed {@link CuboidModelElement} AST objects during resource reloads.
 * Once baked, the raw byte buffer can be released when single-use.</p>
 */
public final class DeferredCuboidGeometry implements UnbakedGeometry {
	private byte[] elementsJsonUtf8;
	private volatile List<CuboidModelElement> parsedElements;

	public DeferredCuboidGeometry(byte[] elementsJsonUtf8) {
		this.elementsJsonUtf8 = elementsJsonUtf8;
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
			// Do not retain parsed AST permanently if only baked once for an item; keep lightweight reference only while raw exists.
			if (elements.isEmpty()) {
				return QuadCollection.EMPTY;
			}
		}
		return UnbakedCuboidGeometry.bake(elements, textureSlots, baker, state, debugName);
	}

	/** Releases the raw UTF-8 element bytes after baking is complete. */
	public void releaseRawBytes() {
		this.elementsJsonUtf8 = null;
		this.parsedElements = null;
	}

	public int rawByteLength() {
		byte[] raw = this.elementsJsonUtf8;
		return raw == null ? 0 : raw.length;
	}
}
