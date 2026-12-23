package ro.cartierrp.crppackoptimizer.client.mixin.font;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.font.GlyphProvider;
import ro.cartierrp.crppackoptimizer.client.font.FontPreparedSelection;
import ro.cartierrp.crppackoptimizer.client.font.FontReloadDiagnostics;
import ro.cartierrp.crppackoptimizer.client.font.FontSelectionRegistry;
import ro.cartierrp.crppackoptimizer.client.font.PackForgeFontSetAccess;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.client.gui.font.FontOption;
import net.minecraft.client.gui.font.FontSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;
import java.util.Set;

@Mixin(FontSet.class)
public abstract class FontSetMixin implements PackForgeFontSetAccess {
	@Shadow @Mutable private List<GlyphProvider.Conditional> allProviders;
	@Shadow @Mutable private List<GlyphProvider> activeProviders;
	@Shadow @Final private Int2ObjectMap<IntList> glyphsByWidth;

	@Invoker("resetTextures")
	protected abstract void crppackoptimizer$resetTextures();

	@WrapMethod(method = "reload(Ljava/util/List;Ljava/util/Set;)V")
	private void crppackoptimizer$reloadPreselectedIfAvailable(List<GlyphProvider.Conditional> providers, Set<FontOption> options, Operation<Void> original) {
		long startNs = System.nanoTime();
		boolean optimized = false;
		try {
			FontPreparedSelection selection = FontSelectionRegistry.currentSelection(options);
			if (selection == null || !crppackoptimizer$matchesProviders(selection, providers)) {
				selection = FontSelectionRegistry.currentSelection(providers, options);
			}
			if (selection == null || !crppackoptimizer$matchesProviders(selection, providers)) {
				original.call(providers, options);
				return;
			}
			this.crppackoptimizer$reloadPreselected(providers, selection);
			optimized = true;
		} finally {
			FontReloadDiagnostics.recordFontSetCreate(System.nanoTime() - startNs, optimized);
		}
	}

	@Override
	public void crppackoptimizer$reloadPreselected(List<GlyphProvider.Conditional> providers, FontPreparedSelection selection) {
		this.allProviders = providers;
		this.activeProviders = List.of();
		this.crppackoptimizer$resetTextures();
		this.glyphsByWidth.putAll(selection.glyphsByWidth());
		this.activeProviders = selection.activeProviders();
	}

	@Unique
	private static boolean crppackoptimizer$matchesProviders(
		FontPreparedSelection selection,
		List<GlyphProvider.Conditional> providers
	) {
		List<GlyphProvider.Conditional> expected = selection.providers();
		if (expected.size() != providers.size()) {
			return false;
		}
		for (int i = 0; i < expected.size(); i++) {
			if (expected.get(i).provider() != providers.get(i).provider()
				|| expected.get(i).filter() != providers.get(i).filter()) {
				return false;
			}
		}
		return true;
	}
}
