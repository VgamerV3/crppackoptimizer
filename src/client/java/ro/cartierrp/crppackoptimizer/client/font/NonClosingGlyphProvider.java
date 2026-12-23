package ro.cartierrp.crppackoptimizer.client.font;

import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.blaze3d.font.UnbakedGlyph;
import it.unimi.dsi.fastutil.ints.IntSet;

import java.util.Objects;

/**
 * Non-closing delegate around a shared cached {@link GlyphProvider}.
 *
 * <p>{@code FontManager.apply()} closes every provider in {@code providersToClose}
 * on each resource reload. Wrapping cached immutable providers (such as vanilla
 * {@code UnihexProvider}) prevents reload cleanup or wrapper {@code close()} calls
 * from invalidating the shared cache entry.</p>
 */
public final class NonClosingGlyphProvider implements GlyphProvider {
	private final GlyphProvider delegate;

	private NonClosingGlyphProvider(GlyphProvider delegate) {
		this.delegate = Objects.requireNonNull(delegate, "delegate");
	}

	public static GlyphProvider wrap(GlyphProvider provider) {
		if (provider == null || provider instanceof NonClosingGlyphProvider) {
			return provider;
		}
		return new NonClosingGlyphProvider(provider);
	}

	public static GlyphProvider unwrap(GlyphProvider provider) {
		GlyphProvider current = provider;
		while (current instanceof NonClosingGlyphProvider wrapper) {
			current = wrapper.delegate;
		}
		return current;
	}

	public GlyphProvider delegate() {
		return this.delegate;
	}

	@Override
	public UnbakedGlyph getGlyph(int codePoint) {
		return this.delegate.getGlyph(codePoint);
	}

	@Override
	public IntSet getSupportedGlyphs() {
		return this.delegate.getSupportedGlyphs();
	}

	@Override
	public void close() {
		// Intentionally a no-op: the wrapped provider is shared across resource reloads.
	}
}
