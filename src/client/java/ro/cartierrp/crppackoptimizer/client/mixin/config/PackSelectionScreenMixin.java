package ro.cartierrp.crppackoptimizer.client.mixin.config;

import ro.cartierrp.crppackoptimizer.PackForge;
import ro.cartierrp.crppackoptimizer.client.compat.MinecraftGuiCompat;
import ro.cartierrp.crppackoptimizer.client.config.PackForgeConfigScreen;
import ro.cartierrp.crppackoptimizer.client.config.ResourcePackButtonLayout;
import ro.cartierrp.crppackoptimizer.client.config.ResourcePackButtonLayoutTracker;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Mixin(value = PackSelectionScreen.class, priority = 100)
public abstract class PackSelectionScreenMixin extends Screen {
	@Unique
	private static final Identifier PACKFORGE_CONFIG_COG =
		Identifier.fromNamespaceAndPath("crppackoptimizer", "config_cog");
	@Unique
	private static final Identifier PACKFORGE_CONFIG_COG_TEXTURE =
		Identifier.fromNamespaceAndPath("crppackoptimizer", "textures/gui/sprites/config_cog.png");
	@Shadow @Final private Path packDir;
	@Shadow private Button doneButton;
	@Unique private Button crppackoptimizer$configButton;
	@Unique private boolean crppackoptimizer$loggedNoSpace;
	@Unique private ResourcePackButtonLayoutTracker crppackoptimizer$layoutTracker;

	protected PackSelectionScreenMixin(Component title) {
		super(title);
	}

	@Inject(method = "init", at = @At("TAIL"))
	private void crppackoptimizer$addConfigButton(CallbackInfo callbackInfo) {
		if (this.minecraft == null || !this.packDir.equals(this.minecraft.getResourcePackDirectory())) {
			return;
		}
		Button configButton;
		if (this.minecraft.getResourceManager().getResource(PACKFORGE_CONFIG_COG_TEXTURE).isPresent()) {
			configButton = SpriteIconButton.builder(
				Component.translatable("crppackoptimizer.config.resource_pack_button"),
				pressed -> MinecraftGuiCompat.setScreen(this.minecraft, new PackForgeConfigScreen((Screen) (Object) this)),
				true
			).size(20, 20)
				.sprite(PACKFORGE_CONFIG_COG, 16, 16)
				.withTootip()
				.build();
		} else {
			configButton = Button.builder(
				Component.literal("PF"),
				pressed -> MinecraftGuiCompat.setScreen(this.minecraft, new PackForgeConfigScreen((Screen) (Object) this))
			).size(20, 20).build();
		}
		configButton.setTooltip(Tooltip.create(Component.translatable("crppackoptimizer.config.resource_pack_button")));
		configButton.setX(this.doneButton.getRight() + 8);
		configButton.setY(this.doneButton.getY());
		this.crppackoptimizer$configButton = this.addRenderableWidget(configButton);
		this.crppackoptimizer$configButton.visible = false;
		this.crppackoptimizer$layoutTracker = new ResourcePackButtonLayoutTracker();
	}

	@Inject(method = "repositionElements", at = @At("TAIL"))
	private void crppackoptimizer$repositionConfigButton(CallbackInfo callbackInfo) {
		crppackoptimizer$refreshConfigButtonPlacement();
	}

	@Inject(method = "tick", at = @At("TAIL"))
	private void crppackoptimizer$detectLateConfigButtons(CallbackInfo callbackInfo) {
		crppackoptimizer$refreshConfigButtonPlacement();
	}

	@Unique
	private void crppackoptimizer$refreshConfigButtonPlacement() {
		if (this.crppackoptimizer$configButton == null || this.crppackoptimizer$layoutTracker == null) {
			return;
		}
		long signature = ResourcePackButtonLayoutTracker.beginSignature(this.width, this.height);
		for (var child : this.children()) {
			if (child instanceof AbstractWidget widget && widget != this.crppackoptimizer$configButton) {
				signature = ResourcePackButtonLayoutTracker.includeWidget(
					signature,
					System.identityHashCode(widget),
					widget.getX(),
					widget.getY(),
					widget.getWidth(),
					widget.getHeight(),
					widget.visible
				);
			}
		}
		if (this.crppackoptimizer$layoutTracker.shouldReflow(signature, crppackoptimizer$buttonCollides())) {
			crppackoptimizer$placeConfigButton();
		}
	}

	@Unique
	private boolean crppackoptimizer$buttonCollides() {
		if (!this.crppackoptimizer$configButton.visible) {
			return false;
		}
		for (var child : this.children()) {
			if (child instanceof AbstractWidget widget
				&& widget != this.crppackoptimizer$configButton
				&& widget.visible
				&& crppackoptimizer$overlaps(this.crppackoptimizer$configButton, widget)) {
				return true;
			}
		}
		return false;
	}

	@Unique
	private void crppackoptimizer$placeConfigButton() {
		if (this.crppackoptimizer$configButton == null || this.doneButton == null) {
			return;
		}
		ResourcePackButtonLayout.Rectangle done = crppackoptimizer$rectangle(this.doneButton);
		ResourcePackButtonLayout.Rectangle openFolder = this.children().stream()
			.filter(AbstractWidget.class::isInstance)
			.map(AbstractWidget.class::cast)
			.filter(widget -> widget != this.crppackoptimizer$configButton && widget != this.doneButton)
			.filter(widget -> widget.visible)
			.filter(widget -> crppackoptimizer$overlapsVertically(widget, this.doneButton))
			.filter(widget -> widget.getX() < this.doneButton.getX())
			.max(Comparator.comparingInt(AbstractWidget::getWidth))
			.map(this::crppackoptimizer$rectangle)
			.orElseGet(() -> new ResourcePackButtonLayout.Rectangle(
				Math.max(4, this.width - this.doneButton.getRight()),
				this.doneButton.getY(),
				this.doneButton.getWidth(),
				this.doneButton.getHeight()
			));
		List<ResourcePackButtonLayout.Rectangle> occupied = new ArrayList<>();
		for (var child : this.children()) {
			if (child instanceof AbstractWidget widget
				&& widget != this.crppackoptimizer$configButton
				&& widget.visible) {
				occupied.add(crppackoptimizer$rectangle(widget));
			}
		}
		ResourcePackButtonLayout.findPlacement(
			new ResourcePackButtonLayout.Rectangle(4, 4, Math.max(0, this.width - 8), Math.max(0, this.height - 8)),
			new ResourcePackButtonLayout.ActionButtonAnchors(openFolder, done),
			this.crppackoptimizer$configButton.getWidth(),
			this.crppackoptimizer$configButton.getHeight(),
			8,
			4,
			occupied
		).ifPresentOrElse(position -> {
			this.crppackoptimizer$configButton.setX(position.x());
			this.crppackoptimizer$configButton.setY(position.y());
			this.crppackoptimizer$configButton.visible = true;
		}, () -> {
			this.crppackoptimizer$configButton.visible = false;
			if (!this.crppackoptimizer$loggedNoSpace) {
				this.crppackoptimizer$loggedNoSpace = true;
				PackForge.LOGGER.debug("CRPPackOptimizer config button hidden because the resource-pack screen has no free action slot");
			}
		});
	}

	@Unique
	private boolean crppackoptimizer$overlapsVertically(AbstractWidget first, AbstractWidget second) {
		return first.getY() < second.getY() + second.getHeight()
			&& first.getY() + first.getHeight() > second.getY();
	}

	@Unique
	private boolean crppackoptimizer$overlaps(AbstractWidget first, AbstractWidget second) {
		return first.getX() < second.getX() + second.getWidth()
			&& first.getX() + first.getWidth() > second.getX()
			&& crppackoptimizer$overlapsVertically(first, second);
	}

	@Unique
	private ResourcePackButtonLayout.Rectangle crppackoptimizer$rectangle(AbstractWidget widget) {
		return new ResourcePackButtonLayout.Rectangle(widget.getX(), widget.getY(), widget.getWidth(), widget.getHeight());
	}
}
