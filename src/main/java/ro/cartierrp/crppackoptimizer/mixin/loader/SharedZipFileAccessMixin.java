package ro.cartierrp.crppackoptimizer.mixin.loader;

import ro.cartierrp.crppackoptimizer.PackForge;
import ro.cartierrp.crppackoptimizer.loader.PackArchiveState;
import ro.cartierrp.crppackoptimizer.internal.loader.SharedZipFileAccessBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.File;
import java.io.IOException;
import java.util.zip.ZipFile;

@Mixin(targets = "net.minecraft.server.packs.FilePackResources$SharedZipFileAccess")
public abstract class SharedZipFileAccessMixin implements SharedZipFileAccessBridge {
	@Unique
	private PackArchiveState crppackoptimizer$state;

	@Inject(method = "<init>(Ljava/io/File;)V", at = @At("RETURN"))
	private void crppackoptimizer$createState(File archiveFile, CallbackInfo ci) {
		this.crppackoptimizer$state = new PackArchiveState();
	}

	@Override
	@Unique
	public File crppackoptimizer$archiveFile() {
		return ((SharedZipFileAccessAccessor) (Object) this).crppackoptimizer$file();
	}

	@Override
	@Unique
	public ZipFile crppackoptimizer$getOrCreateZipFile() {
		return ((SharedZipFileAccessAccessor) (Object) this).crppackoptimizer$invokeGetOrCreateZipFile();
	}

	@Override
	@Unique
	public PackArchiveState crppackoptimizer$archiveState() {
		return this.crppackoptimizer$state;
	}

	@Inject(method = "close", at = @At("HEAD"))
	private void crppackoptimizer$closeStateBeforeVanilla(CallbackInfo ci) {
		try {
			this.crppackoptimizer$state.close();
		} catch (IOException exception) {
			PackForge.LOGGER.warn(
				"Failed to close CRPPackOptimizer ZIP state for {}; vanilla ZIP close will continue",
				this.crppackoptimizer$archiveFile(),
				exception
			);
		}
	}
}
