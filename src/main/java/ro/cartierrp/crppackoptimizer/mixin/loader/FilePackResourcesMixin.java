package ro.cartierrp.crppackoptimizer.mixin.loader;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ro.cartierrp.crppackoptimizer.PackForge;
import ro.cartierrp.crppackoptimizer.internal.loader.SharedZipFileAccessBridge;
import ro.cartierrp.crppackoptimizer.loader.InputStreamSupplier;
import ro.cartierrp.crppackoptimizer.loader.LoaderTimings;
import ro.cartierrp.crppackoptimizer.loader.PackArchiveState;
import ro.cartierrp.crppackoptimizer.loader.PackIndex;
import ro.cartierrp.crppackoptimizer.loader.ReloadExecutionContext;
import ro.cartierrp.crppackoptimizer.loader.ZipReadPool;
import ro.cartierrp.crppackoptimizer.loader.ZipResourceReadReuse;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.IoSupplier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.InputStream;
import java.util.Enumeration;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

@Mixin(FilePackResources.class)
public abstract class FilePackResourcesMixin {
	@Shadow @Final private String prefix;

	@Unique
	private SharedZipFileAccessBridge crppackoptimizer$archive;

	@Inject(
		method = "<init>(Lnet/minecraft/server/packs/PackLocationInfo;Lnet/minecraft/server/packs/FilePackResources$SharedZipFileAccess;Ljava/lang/String;)V",
		at = @At("RETURN")
	)
	private void crppackoptimizer$captureArchive(
		PackLocationInfo location,
		@Coerce Object zipFileAccess,
		String prefix,
		CallbackInfo ci
	) {
		if (zipFileAccess instanceof SharedZipFileAccessBridge bridge) {
			this.crppackoptimizer$archive = bridge;
		}
	}

	@Unique
	private String crppackoptimizer$addPrefix(String path) {
		return this.prefix.isEmpty() ? path : this.prefix + "/" + path;
	}

	/** Replaces String.format(Locale.ROOT, "%s/%s/%s", ...) with direct concatenation. */
	@WrapMethod(method = "getPathFromLocation(Lnet/minecraft/server/packs/PackType;Lnet/minecraft/resources/Identifier;)Ljava/lang/String;")
	private static String crppackoptimizer$fastPathFromLocation(
		PackType type,
		Identifier location,
		Operation<String> original
	) {
		return type.getDirectory() + "/" + location.getNamespace() + "/" + location.getPath();
	}

	@Unique
	private boolean crppackoptimizer$loaderZipPoolEnabled(ReloadExecutionContext context) {
		return context != null
			&& (context.features().loaderZipPoolEnabled()
				|| (context.features().reloadOptimizerEnabled() && context.features().loaderIndexEnabled()));
	}

	/**
	 * Resolves a {@link PackIndex} only while an active reload is running.
	 * Outside reloads (e.g. {@code pack.mcmeta} metadata probing), returns {@code null}
	 * so lookups fall straight through to {@link ZipFile#getEntry(String)}.
	 */
	@Unique
	private PackIndex crppackoptimizer$index(ZipFile expectedZip) {
		ReloadExecutionContext context = ReloadExecutionContext.current();
		if (context == null || !context.features().loaderIndexEnabled()) {
			return null;
		}
		SharedZipFileAccessBridge archive = this.crppackoptimizer$archive;
		if (archive == null) {
			return null;
		}
		PackArchiveState state = archive.crppackoptimizer$archiveState();
		if (state == null || state.isClosed()) {
			return null;
		}
		try {
			if (archive.crppackoptimizer$getOrCreateZipFile() != expectedZip) {
				return null;
			}
			PackIndex index = state.index(
				expectedZip,
				archive.crppackoptimizer$archiveFile().toString(),
				failure -> PackForge.LOGGER.warn(
					"PackIndex build failed for {}; using vanilla until reopen",
					failure.archiveName(),
					failure.cause()
				)
			);
			if (index == null || state.isClosed() || index.zipFile() != expectedZip) {
				return null;
			}
			ZipResourceReadReuse.register(context, index);
			return index;
		} catch (RuntimeException ignored) {
			return null;
		}
	}

	@Unique
	private IoSupplier<InputStream> crppackoptimizer$poolIfSafe(
		ZipFile zipFile,
		ZipEntry entry,
		IoSupplier<InputStream> vanilla
	) {
		ReloadExecutionContext context = ReloadExecutionContext.current();
		if (!this.crppackoptimizer$loaderZipPoolEnabled(context)) {
			return vanilla;
		}
		PackIndex index = this.crppackoptimizer$index(zipFile);
		if (index == null || index.hasDuplicatePath(entry.getName())) {
			return vanilla;
		}
		SharedZipFileAccessBridge archive = this.crppackoptimizer$archive;
		if (archive == null) {
			return vanilla;
		}
		InputStreamSupplier pooled = archive.crppackoptimizer$archiveState().pooledSupplier(
			archive.crppackoptimizer$archiveFile(),
			ZipReadPool.DEFAULT_MAX_HANDLES,
			entry.getName(),
			vanilla::get,
			failure -> PackForge.LOGGER.warn(
				"CRPPackOptimizer ZIP read pool failed for {}; using vanilla reads until reopen",
				failure.archiveFile(),
				failure.cause()
			)
		);
		return pooled::get;
	}

	/** Overlay namespace short-circuit for single-resource lookups. */
	@WrapMethod(method = "getResource(Lnet/minecraft/server/packs/PackType;Lnet/minecraft/resources/Identifier;)Lnet/minecraft/server/packs/resources/IoSupplier;")
	private IoSupplier<InputStream> crppackoptimizer$shortCircuitNamespaceGet(
		PackType type,
		Identifier location,
		Operation<IoSupplier<InputStream>> original
	) {
		if (!this.prefix.isEmpty() && ReloadExecutionContext.current() != null && this.crppackoptimizer$archive != null) {
			ZipFile zip = this.crppackoptimizer$archive.crppackoptimizer$getOrCreateZipFile();
			if (zip != null) {
				PackIndex index = this.crppackoptimizer$index(zip);
				if (index != null) {
					Set<String> namespaces = index.namespacesFor(this.crppackoptimizer$addPrefix(type.getDirectory() + "/"));
					if (!namespaces.contains(location.getNamespace())) {
						return null;
					}
				}
			}
		}
		return original.call(type, location);
	}

	@WrapOperation(
		method = "getResource(Ljava/lang/String;)Lnet/minecraft/server/packs/resources/IoSupplier;",
		at = @At(
			value = "INVOKE",
			target = "Ljava/util/zip/ZipFile;getEntry(Ljava/lang/String;)Ljava/util/zip/ZipEntry;"
		)
	)
	private ZipEntry crppackoptimizer$lookupEntry(
		ZipFile zipFile,
		String path,
		Operation<ZipEntry> original
	) {
		// Never build PackIndex on root metadata probes such as pack.mcmeta.
		if (path == null || path.indexOf('/') < 0 || "pack.mcmeta".equals(path)) {
			return original.call(zipFile, path);
		}
		PackIndex index = this.crppackoptimizer$index(zipFile);
		if (index == null) {
			return original.call(zipFile, path);
		}
		LoaderTimings.recordGetResource();
		return index.entryFor(path);
	}

	@WrapOperation(
		method = "getResource(Ljava/lang/String;)Lnet/minecraft/server/packs/resources/IoSupplier;",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/server/packs/resources/IoSupplier;create(Ljava/util/zip/ZipFile;Ljava/util/zip/ZipEntry;)Lnet/minecraft/server/packs/resources/IoSupplier;"
		)
	)
	private IoSupplier<InputStream> crppackoptimizer$resourceSupplier(
		ZipFile zipFile,
		ZipEntry entry,
		Operation<IoSupplier<InputStream>> original
	) {
		IoSupplier<InputStream> vanilla = original.call(zipFile, entry);
		return this.crppackoptimizer$poolIfSafe(zipFile, entry, vanilla);
	}

	/** O(1) cached namespace lookup via PackIndex instead of scanning every ZIP entry. */
	@WrapMethod(method = "getNamespaces(Lnet/minecraft/server/packs/PackType;)Ljava/util/Set;")
	private Set<String> crppackoptimizer$fastNamespaces(PackType type, Operation<Set<String>> original) {
		SharedZipFileAccessBridge archive = this.crppackoptimizer$archive;
		if (archive != null && ReloadExecutionContext.current() != null) {
			ZipFile zipFile = archive.crppackoptimizer$getOrCreateZipFile();
			if (zipFile != null) {
				PackIndex index = this.crppackoptimizer$index(zipFile);
				if (index != null) {
					LoaderTimings.recordGetNamespaces();
					return index.namespacesFor(this.crppackoptimizer$addPrefix(type.getDirectory() + "/"));
				}
			}
		}
		return original.call(type);
	}

	/** Overlay namespace short-circuit for directory listings. */
	@WrapMethod(method = "listResources(Lnet/minecraft/server/packs/PackType;Ljava/lang/String;Ljava/lang/String;Lnet/minecraft/server/packs/PackResources$ResourceOutput;)V")
	private void crppackoptimizer$shortCircuitNamespaceList(
		PackType type,
		String namespace,
		String directory,
		PackResources.ResourceOutput output,
		Operation<Void> original
	) {
		if (!this.prefix.isEmpty() && ReloadExecutionContext.current() != null && this.crppackoptimizer$archive != null) {
			ZipFile zip = this.crppackoptimizer$archive.crppackoptimizer$getOrCreateZipFile();
			if (zip != null) {
				PackIndex index = this.crppackoptimizer$index(zip);
				if (index != null) {
					Set<String> namespaces = index.namespacesFor(this.crppackoptimizer$addPrefix(type.getDirectory() + "/"));
					if (!namespaces.contains(namespace)) {
						return;
					}
				}
			}
		}
		original.call(type, namespace, directory, output);
	}

	@WrapOperation(
		method = "listResources(Lnet/minecraft/server/packs/PackType;Ljava/lang/String;Ljava/lang/String;Lnet/minecraft/server/packs/PackResources$ResourceOutput;)V",
		at = @At(
			value = "INVOKE",
			target = "Ljava/util/zip/ZipFile;entries()Ljava/util/Enumeration;"
		)
	)
	private Enumeration<? extends ZipEntry> crppackoptimizer$listEntries(
		ZipFile zipFile,
		Operation<Enumeration<? extends ZipEntry>> original,
		@Local(argsOnly = true) PackType type,
		@Local(argsOnly = true, ordinal = 0) String namespace,
		@Local(argsOnly = true, ordinal = 1) String directory
	) {
		PackIndex index = this.crppackoptimizer$index(zipFile);
		if (index == null) {
			return original.call(zipFile);
		}
		String root = this.crppackoptimizer$addPrefix(type.getDirectory() + "/" + namespace + "/");
		LoaderTimings.recordListResources();
		return index.entriesWithPrefix(root + directory + "/");
	}

	@WrapOperation(
		method = "listResources(Lnet/minecraft/server/packs/PackType;Ljava/lang/String;Ljava/lang/String;Lnet/minecraft/server/packs/PackResources$ResourceOutput;)V",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/server/packs/resources/IoSupplier;create(Ljava/util/zip/ZipFile;Ljava/util/zip/ZipEntry;)Lnet/minecraft/server/packs/resources/IoSupplier;"
		)
	)
	private IoSupplier<InputStream> crppackoptimizer$listSupplier(
		ZipFile zipFile,
		ZipEntry entry,
		Operation<IoSupplier<InputStream>> original
	) {
		IoSupplier<InputStream> vanilla = original.call(zipFile, entry);
		return this.crppackoptimizer$poolIfSafe(zipFile, entry, vanilla);
	}
}
