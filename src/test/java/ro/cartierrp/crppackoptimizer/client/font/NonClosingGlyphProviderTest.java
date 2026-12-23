package ro.cartierrp.crppackoptimizer.client.font;

import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.blaze3d.font.SpaceProvider;
import com.mojang.blaze3d.font.UnbakedGlyph;
import it.unimi.dsi.fastutil.ints.IntSet;
import net.minecraft.client.gui.font.FontOption;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class NonClosingGlyphProviderTest {
	@Test
	void closeIsNoOpAndDelegatesGlyphQueries() {
		AtomicInteger closes = new AtomicInteger();
		GlyphProvider backing = new GlyphProvider() {
			@Override public UnbakedGlyph getGlyph(int codePoint) { return null; }
			@Override public IntSet getSupportedGlyphs() { return IntSet.of(65, 66); }
			@Override public void close() { closes.incrementAndGet(); }
		};

		GlyphProvider wrapped = NonClosingGlyphProvider.wrap(backing);
		assertSame(wrapped, NonClosingGlyphProvider.wrap(wrapped), "wrap must not double-wrap");
		assertEquals(IntSet.of(65, 66), wrapped.getSupportedGlyphs());

		wrapped.close();
		assertEquals(0, closes.get(), "Closing the delegate must not close the shared cached provider");
		assertSame(backing, NonClosingGlyphProvider.unwrap(wrapped));
	}

	@Test
	void fontPreparationCoordinatorRecognizesAndCountsUnwrappedProviders() {
		SpaceProvider space = new SpaceProvider(Map.of(32, 4f, 65, 6f));
		GlyphProvider wrapped = NonClosingGlyphProvider.wrap(space);

		assertTrue(FontPreparationCoordinator.known(List.of(
			new GlyphProvider.Conditional(wrapped, FontOption.Filter.ALWAYS_PASS)
		)));
		assertEquals(2, FontPreparationCoordinator.supportedCountWithoutAllocation(wrapped));
	}
}
