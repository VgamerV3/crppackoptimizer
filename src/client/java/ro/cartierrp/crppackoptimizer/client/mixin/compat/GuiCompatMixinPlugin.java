package ro.cartierrp.crppackoptimizer.client.mixin.compat;

import ro.cartierrp.crppackoptimizer.mixin.compat.OptimizationMixinPlugin;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.service.MixinService;

import java.io.IOException;

/** Selects the GUI owner without loading Minecraft classes or using reflection. */
public final class GuiCompatMixinPlugin extends OptimizationMixinPlugin {
	private static final String MINECRAFT_MIXIN = "ro.cartierrp.crppackoptimizer.client.mixin.compat.MinecraftGui26_1Mixin";
	private static final String GUI_MIXIN = "ro.cartierrp.crppackoptimizer.client.mixin.compat.Gui26_2Mixin";
	private static final String FABRIC_MODEL_DESERIALIZER_MIXIN =
		"ro.cartierrp.crppackoptimizer.client.mixin.compat.FabricModelDeserializerMixin";
	private static final String SET_SCREEN_DESCRIPTOR = "(Lnet/minecraft/client/gui/screens/Screen;)V";

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		if (!super.shouldApplyMixin(targetClassName, mixinClassName)) return false;
		if (FABRIC_MODEL_DESERIALIZER_MIXIN.equals(mixinClassName)) {
			return hasClass(targetClassName);
		}
		if (MINECRAFT_MIXIN.equals(mixinClassName) || GUI_MIXIN.equals(mixinClassName)) {
			return hasMethod(targetClassName, "setScreen", SET_SCREEN_DESCRIPTOR);
		}
		return true;
	}

	private static boolean hasClass(String targetClassName) {
		try {
			MixinService.getService().getBytecodeProvider().getClassNode(targetClassName);
			return true;
		} catch (ClassNotFoundException | IOException ignored) {
			return false;
		}
	}

	private static boolean hasMethod(String targetClassName, String name, String descriptor) {
		try {
			ClassNode target = MixinService.getService().getBytecodeProvider().getClassNode(targetClassName);
			return target.methods.stream().anyMatch(method -> name.equals(method.name) && descriptor.equals(method.desc));
		} catch (ClassNotFoundException | IOException exception) {
			throw new IllegalStateException("Could not inspect CRPPackOptimizer GUI mixin target " + targetClassName, exception);
		}
	}
}
