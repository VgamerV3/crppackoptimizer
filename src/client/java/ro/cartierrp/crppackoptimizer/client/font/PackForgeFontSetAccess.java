package ro.cartierrp.crppackoptimizer.client.font;

import com.mojang.blaze3d.font.GlyphProvider;

import java.util.List;

public interface PackForgeFontSetAccess {
	void crppackoptimizer$reloadPreselected(List<GlyphProvider.Conditional> providers, FontPreparedSelection selection);
}
