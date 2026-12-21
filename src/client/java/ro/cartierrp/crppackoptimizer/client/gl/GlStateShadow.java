package ro.cartierrp.crppackoptimizer.client.gl;

import org.lwjgl.opengl.GL33C;
import ro.cartierrp.crppackoptimizer.platform.PackForgePlatform;
import ro.cartierrp.crppackoptimizer.platform.PackForgeServices;

import java.util.Arrays;

/**
 * Lightweight render-thread GL state shadow for programs, VAOs, non-EBO buffers,
 * polygon mode, scissor box, UBO binding ranges, and sampler units.
 * Volatile bindings are reset on GlSurface.present() for overlay safety.
 */
public final class GlStateShadow {
	public static final int GL_ARRAY_BUFFER = 34962;
	public static final int GL_ELEMENT_ARRAY_BUFFER = 34963;
	public static final int GL_PIXEL_PACK_BUFFER = 35051;
	public static final int GL_PIXEL_UNPACK_BUFFER = 35052;
	public static final int GL_UNIFORM_BUFFER = 35345;
	public static final int GL_COPY_READ_BUFFER = 36662;
	public static final int GL_COPY_WRITE_BUFFER = 36663;
	public static final int GL_DRAW_INDIRECT_BUFFER = 36671;

	private static final int BUFFER_SLOT_COUNT = 7;
	private static final int MAX_UBO_SLOTS = 64;
	private static final int MAX_SAMPLER_UNITS = 32;

	private static int currentProgram = -1;
	private static int currentVao = -1;
	private static int polygonFace = -1;
	private static int polygonMode = -1;
	private static int scissorX = Integer.MIN_VALUE;
	private static int scissorY = Integer.MIN_VALUE;
	private static int scissorW = -1;
	private static int scissorH = -1;

	private static final int[] BUFFER_BINDINGS = new int[BUFFER_SLOT_COUNT];
	private static final int[] UBO_HANDLE = new int[MAX_UBO_SLOTS];
	private static final long[] UBO_OFFSET = new long[MAX_UBO_SLOTS];
	private static final long[] UBO_LENGTH = new long[MAX_UBO_SLOTS];
	private static final int[] SAMPLER_ID = new int[MAX_SAMPLER_UNITS];

	private static int bufferGeneration = 1;
	private static int stateResetGeneration = 1;
	private static volatile Boolean externalGlWriterDetected;

	static {
		resetVolatileBindings();
	}

	/**
	 * Sodium, Iris, and ImmediatelyFast issue raw LWJGL calls directly without
	 * going through GlStateManager, so draw-state shadowing must stay bypassed
	 * when any of them is loaded.
	 */
	public static boolean shadowingAllowed() {
		Boolean cached = externalGlWriterDetected;
		if (cached != null) {
			return !cached;
		}
		if (!PackForgeServices.isInitialized()) {
			return true;
		}
		PackForgePlatform platform = PackForgeServices.platform();
		boolean present = platform.isModLoaded("sodium")
			|| platform.isModLoaded("iris")
			|| platform.isModLoaded("immediatelyfast");
		externalGlWriterDetected = present;
		return !present;
	}

	public static int bufferGeneration() {
		return bufferGeneration;
	}

	public static int stateResetGeneration() {
		return stateResetGeneration;
	}

	public static boolean tryShadowUseProgram(int program) {
		if (currentProgram == program) {
			return true;
		}
		currentProgram = program;
		return false;
	}

	public static boolean tryShadowBindVertexArray(int vao) {
		if (currentVao == vao) {
			return true;
		}
		currentVao = vao;
		return false;
	}

	public static boolean tryShadowBindBuffer(int target, int buffer) {
		// Never shadow GL_ELEMENT_ARRAY_BUFFER (it is VAO state).
		if (target == GL_ELEMENT_ARRAY_BUFFER) {
			return false;
		}
		int slot = bufferSlot(target);
		if (slot < 0) {
			return false;
		}
		if (BUFFER_BINDINGS[slot] == buffer) {
			return true;
		}
		BUFFER_BINDINGS[slot] = buffer;
		return false;
	}

	public static boolean tryShadowPolygonMode(int face, int mode) {
		if (polygonFace == face && polygonMode == mode) {
			return true;
		}
		polygonFace = face;
		polygonMode = mode;
		return false;
	}

	public static boolean tryShadowScissorBox(int x, int y, int w, int h) {
		if (scissorX == x && scissorY == y && scissorW == w && scissorH == h) {
			return true;
		}
		scissorX = x;
		scissorY = y;
		scissorW = w;
		scissorH = h;
		return false;
	}

	public static void bindUboRange(int target, int index, int buffer, long offset, long size) {
		if (target == GL_UNIFORM_BUFFER && index >= 0 && index < MAX_UBO_SLOTS) {
			if (UBO_HANDLE[index] == buffer && UBO_OFFSET[index] == offset && UBO_LENGTH[index] == size) {
				return;
			}
			UBO_HANDLE[index] = buffer;
			UBO_OFFSET[index] = offset;
			UBO_LENGTH[index] = size;
			// glBindBufferRange also binds the generic GL_UNIFORM_BUFFER target.
			BUFFER_BINDINGS[slotForUniformBuffer()] = buffer;
		}
		GL33C.glBindBufferRange(target, index, buffer, offset, size);
	}

	public static void bindSampler(int unit, int sampler) {
		if (unit >= 0 && unit < MAX_SAMPLER_UNITS) {
			if (SAMPLER_ID[unit] == sampler) {
				return;
			}
			SAMPLER_ID[unit] = sampler;
		}
		GL33C.glBindSampler(unit, sampler);
	}

	public static void onBufferDeleted(int buffer) {
		if (buffer <= 0) {
			return;
		}
		bufferGeneration++;
		for (int i = 0; i < BUFFER_BINDINGS.length; i++) {
			if (BUFFER_BINDINGS[i] == buffer) {
				BUFFER_BINDINGS[i] = -1;
			}
		}
		for (int i = 0; i < MAX_UBO_SLOTS; i++) {
			if (UBO_HANDLE[i] == buffer) {
				UBO_HANDLE[i] = -1;
				UBO_OFFSET[i] = -1L;
				UBO_LENGTH[i] = -1L;
			}
		}
	}

	public static void onProgramDeleted(int program) {
		if (currentProgram == program) {
			currentProgram = -1;
		}
	}

	public static void onVaoDeleted(int vao) {
		if (currentVao == vao) {
			currentVao = -1;
		}
	}

	public static void resetVolatileBindings() {
		currentProgram = -1;
		currentVao = -1;
		polygonFace = -1;
		polygonMode = -1;
		scissorX = Integer.MIN_VALUE;
		scissorY = Integer.MIN_VALUE;
		scissorW = -1;
		scissorH = -1;
		Arrays.fill(BUFFER_BINDINGS, -1);
		Arrays.fill(UBO_HANDLE, -1);
		Arrays.fill(UBO_OFFSET, -1L);
		Arrays.fill(UBO_LENGTH, -1L);
		Arrays.fill(SAMPLER_ID, -1);
		stateResetGeneration++;
	}

	private static int slotForUniformBuffer() {
		return 3;
	}

	private static int bufferSlot(int target) {
		return switch (target) {
			case GL_ARRAY_BUFFER -> 0;
			case GL_PIXEL_PACK_BUFFER -> 1;
			case GL_PIXEL_UNPACK_BUFFER -> 2;
			case GL_UNIFORM_BUFFER -> 3;
			case GL_COPY_READ_BUFFER -> 4;
			case GL_COPY_WRITE_BUFFER -> 5;
			case GL_DRAW_INDIRECT_BUFFER -> 6;
			default -> -1;
		};
	}

	private GlStateShadow() {}
}
