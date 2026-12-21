package ro.cartierrp.crppackoptimizer.internal.compat;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.lang.reflect.AccessFlag;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

class MixinPackageHygieneTest {
	private static final String MAIN_MIXIN_PKG = "ro/cartierrp/crppackoptimizer/mixin/";
	private static final String CLIENT_MIXIN_PKG = "ro/cartierrp/crppackoptimizer/client/mixin/";
	private static final String MIXIN_ANNOTATION_DESC = "Lorg/spongepowered/asm/mixin/Mixin;";
	private static final String ACCESSOR_ANNOTATION_DESC = "Lorg/spongepowered/asm/mixin/gen/Accessor;";
	private static final String INVOKER_ANNOTATION_DESC = "Lorg/spongepowered/asm/mixin/gen/Invoker;";
	private static final String PLUGIN_INTERNAL_NAME = "org/spongepowered/asm/mixin/extensibility/IMixinConfigPlugin";

	private record MixinConfig(String packageInternal, String pluginInternal, Set<String> declaredMixins) {}

	@Test
	void mixinPackagesContainOnlyDeclaredMixinsAndConfigPlugins() throws IOException {
		Path mainClasses = resolveClassesDir("main");
		Path clientClasses = resolveClassesDir("client");
		Map<String, ClassModel> allClasses = new HashMap<>();
		loadClasses(mainClasses, allClasses);
		loadClasses(clientClasses, allClasses);

		MixinConfig mainConfig = readConfig(Path.of("src/main/resources/crppackoptimizer.mixins.json"));
		MixinConfig clientConfig = readConfig(Path.of("src/client/resources/crppackoptimizer.client.mixins.json"));

		List<String> violations = new ArrayList<>();
		verifyMixinPackage(mainClasses, mainConfig, allClasses, violations);
		verifyMixinPackage(clientClasses, clientConfig, allClasses, violations);

		assertTrue(violations.isEmpty(), "Mixin package hygiene violations:\n" + String.join("\n", violations));
	}

	@Test
	void nonMixinClassesDoNotDirectlyReferenceMixinClassesOrHelpers() throws IOException {
		Path mainClasses = resolveClassesDir("main");
		Path clientClasses = resolveClassesDir("client");
		Map<String, ClassModel> allClasses = new HashMap<>();
		loadClasses(mainClasses, allClasses);
		loadClasses(clientClasses, allClasses);

		Set<String> allowedAccessorInterfaces = new HashSet<>();
		for (var entry : allClasses.entrySet()) {
			String name = entry.getKey();
			ClassModel model = entry.getValue();
			if (isInMixinPackage(name) && isMixinAccessorOrInvokerInterface(model)) {
				allowedAccessorInterfaces.add(name);
			}
		}

		List<String> violations = new ArrayList<>();
		for (var entry : allClasses.entrySet()) {
			String owner = entry.getKey();
			if (isInMixinPackage(owner)) {
				continue;
			}
			ClassModel model = entry.getValue();
			for (PoolEntry poolEntry : model.constantPool()) {
				if (poolEntry instanceof ClassEntry classEntry) {
					String target = classEntry.asInternalName();
					if (isInMixinPackage(target) && !allowedAccessorInterfaces.contains(target)) {
						violations.add(owner + " references mixin-package class " + target);
					}
				}
			}
		}

		assertTrue(violations.isEmpty(),
			"Non-mixin classes must not reference classes inside mixin packages:\n" + String.join("\n", violations));
	}

	@Test
	void mixinClassesDoNotImplementNonMixinInterfacesInMixinPackages() throws IOException {
		Path mainClasses = resolveClassesDir("main");
		Path clientClasses = resolveClassesDir("client");
		Map<String, ClassModel> allClasses = new HashMap<>();
		loadClasses(mainClasses, allClasses);
		loadClasses(clientClasses, allClasses);

		List<String> violations = new ArrayList<>();
		for (var entry : allClasses.entrySet()) {
			String name = entry.getKey();
			if (!isInMixinPackage(name) || name.contains("$")) {
				continue;
			}
			ClassModel model = entry.getValue();
			for (ClassEntry iface : model.interfaces()) {
				String ifaceName = iface.asInternalName();
				if (isInMixinPackage(ifaceName)) {
					ClassModel ifaceModel = allClasses.get(ifaceName);
					if (ifaceModel == null || !hasAnnotation(ifaceModel, MIXIN_ANNOTATION_DESC)) {
						violations.add(name + " implements non-mixin interface inside mixin package: " + ifaceName);
					}
				}
			}
		}

		assertTrue(violations.isEmpty(),
			"Mixins must not implement non-mixin interfaces in mixin packages:\n" + String.join("\n", violations));
	}

	private static void verifyMixinPackage(
		Path classesRoot,
		MixinConfig config,
		Map<String, ClassModel> allClasses,
		List<String> violations
	) throws IOException {
		Path pkgDir = classesRoot.resolve(config.packageInternal());
		assertTrue(Files.isDirectory(pkgDir), "Missing compiled mixin package directory: " + pkgDir);

		Set<String> foundTopLevelMixins = new HashSet<>();
		try (Stream<Path> stream = Files.walk(pkgDir)) {
			for (Path path : stream.filter(p -> p.toString().endsWith(".class")).sorted().toList()) {
				String internalName = classesRoot.relativize(path).toString()
					.replace('\\', '/')
					.replaceAll("\\.class$", "");
				if (internalName.contains("$")) {
					continue;
				}
				ClassModel model = allClasses.get(internalName);
				if (model == null) {
					violations.add("Unloaded class model for " + internalName);
					continue;
				}
				boolean isMixin = hasAnnotation(model, MIXIN_ANNOTATION_DESC);
				boolean isPlugin = implementsPlugin(model, allClasses, new HashSet<>());
				boolean isDeclared = config.declaredMixins().contains(internalName);

				if (isPlugin) {
					if (!internalName.equals(config.pluginInternal())) {
						violations.add("IMixinConfigPlugin " + internalName + " does not match configured plugin " + config.pluginInternal());
					}
					if (isDeclared) {
						violations.add("IMixinConfigPlugin " + internalName + " must not be listed as a mixin in json");
					}
					continue;
				}
				if (!isMixin) {
					violations.add("Non-mixin, non-plugin top-level class in mixin package: " + internalName);
					continue;
				}
				foundTopLevelMixins.add(internalName);
				if (!isDeclared) {
					violations.add("@Mixin class is not declared in mixin json: " + internalName);
				}
			}
		}

		for (String declared : config.declaredMixins()) {
			if (!foundTopLevelMixins.contains(declared)) {
				violations.add("Mixin declared in json is missing compiled @Mixin class: " + declared);
			}
		}
	}

	private static boolean isInMixinPackage(String internalName) {
		return internalName.startsWith(MAIN_MIXIN_PKG) || internalName.startsWith(CLIENT_MIXIN_PKG);
	}

	private static boolean isMixinAccessorOrInvokerInterface(ClassModel model) {
		if (!model.flags().has(AccessFlag.INTERFACE) || !hasAnnotation(model, MIXIN_ANNOTATION_DESC)) {
			return false;
		}
		boolean sawAccessorOrInvoker = false;
		for (MethodModel method : model.methods()) {
			if (method.flags().has(AccessFlag.SYNTHETIC) || method.methodName().stringValue().equals("<clinit>")) {
				continue;
			}
			boolean isAccessor = hasAnnotation(method, ACCESSOR_ANNOTATION_DESC);
			boolean isInvoker = hasAnnotation(method, INVOKER_ANNOTATION_DESC);
			if (!isAccessor && !isInvoker) {
				return false;
			}
			sawAccessorOrInvoker = true;
		}
		return sawAccessorOrInvoker;
	}

	private static boolean implementsPlugin(ClassModel model, Map<String, ClassModel> allClasses, Set<String> visited) {
		String name = model.thisClass().asInternalName();
		if (!visited.add(name)) {
			return false;
		}
		for (ClassEntry iface : model.interfaces()) {
			String ifaceName = iface.asInternalName();
			if (PLUGIN_INTERNAL_NAME.equals(ifaceName)) {
				return true;
			}
			ClassModel ifaceModel = allClasses.get(ifaceName);
			if (ifaceModel != null && implementsPlugin(ifaceModel, allClasses, visited)) {
				return true;
			}
		}
		if (model.superclass().isPresent()) {
			String superName = model.superclass().get().asInternalName();
			if (PLUGIN_INTERNAL_NAME.equals(superName)) {
				return true;
			}
			ClassModel superModel = allClasses.get(superName);
			if (superModel != null && implementsPlugin(superModel, allClasses, visited)) {
				return true;
			}
		}
		return false;
	}

	private static boolean hasAnnotation(ClassModel model, String descriptor) {
		for (var attr : model.attributes()) {
			if (attr instanceof RuntimeVisibleAnnotationsAttribute visible
				&& visible.annotations().stream().anyMatch(a -> a.className().stringValue().equals(descriptor))) {
				return true;
			}
			if (attr instanceof RuntimeInvisibleAnnotationsAttribute invisible
				&& invisible.annotations().stream().anyMatch(a -> a.className().stringValue().equals(descriptor))) {
				return true;
			}
		}
		return false;
	}

	private static boolean hasAnnotation(MethodModel method, String descriptor) {
		for (var attr : method.attributes()) {
			if (attr instanceof RuntimeVisibleAnnotationsAttribute visible
				&& visible.annotations().stream().anyMatch(a -> a.className().stringValue().equals(descriptor))) {
				return true;
			}
			if (attr instanceof RuntimeInvisibleAnnotationsAttribute invisible
				&& invisible.annotations().stream().anyMatch(a -> a.className().stringValue().equals(descriptor))) {
				return true;
			}
		}
		return false;
	}

	private static MixinConfig readConfig(Path jsonPath) throws IOException {
		JsonObject obj = JsonParser.parseString(Files.readString(jsonPath)).getAsJsonObject();
		String pkgInternal = obj.get("package").getAsString().replace('.', '/') + "/";
		String pluginInternal = obj.has("plugin") ? obj.get("plugin").getAsString().replace('.', '/') : "";
		Set<String> declared = new HashSet<>();
		for (String key : List.of("mixins", "client", "server")) {
			if (obj.has(key)) {
				JsonArray arr = obj.getAsJsonArray(key);
				for (JsonElement el : arr) {
					declared.add(pkgInternal + el.getAsString().replace('.', '/'));
				}
			}
		}
		return new MixinConfig(pkgInternal, pluginInternal, declared);
	}

	private static Path resolveClassesDir(String sourceSet) {
		Path path = Path.of("build/classes/java", sourceSet).toAbsolutePath().normalize();
		assertTrue(Files.isDirectory(path), "Expected compiled classes directory at " + path);
		return path;
	}

	private static void loadClasses(Path root, Map<String, ClassModel> target) throws IOException {
		ClassFile cf = ClassFile.of();
		try (Stream<Path> stream = Files.walk(root)) {
			for (Path path : stream.filter(p -> p.toString().endsWith(".class")).toList()) {
				ClassModel model = cf.parse(path);
				target.put(model.thisClass().asInternalName(), model);
			}
		}
	}
}
