package ro.cartierrp.crppackoptimizer.mixin.chunk;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import it.unimi.dsi.fastutil.shorts.ShortList;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.gameevent.GameEventListenerRegistry;
import net.minecraft.world.level.levelgen.blending.BlendingData;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.LevelChunkTicks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.chunk.EmptyNoOpMap;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Replaces 7 unused server-only allocations on client-side LevelChunks with
 * shared empty singletons to cut per-chunk heap overhead.
 */
@Mixin(LevelChunk.class)
public abstract class ClientLevelChunkSlimMixin {
	@Unique
	private static final LevelChunkTicks<Block> CRPPACKOPTIMIZER$EMPTY_BLOCK_TICKS = new LevelChunkTicks<>();
	@Unique
	private static final LevelChunkTicks<Fluid> CRPPACKOPTIMIZER$EMPTY_FLUID_TICKS = new LevelChunkTicks<>();
	@Unique
	private static final Int2ObjectMap<GameEventListenerRegistry> CRPPACKOPTIMIZER$EMPTY_GAME_EVENTS =
		Int2ObjectMaps.emptyMap();
	@Unique
	private static final ShortList[] CRPPACKOPTIMIZER$EMPTY_POST_PROCESSING = new ShortList[0];

	@Inject(
		method = "<init>(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/chunk/UpgradeData;Lnet/minecraft/world/ticks/LevelChunkTicks;Lnet/minecraft/world/ticks/LevelChunkTicks;J[Lnet/minecraft/world/level/chunk/LevelChunkSection;Lnet/minecraft/world/level/chunk/LevelChunk$PostLoadProcessor;Lnet/minecraft/world/level/levelgen/blending/BlendingData;)V",
		at = @At("TAIL")
	)
	private void crppackoptimizer$slimClientChunk(
		Level level,
		ChunkPos pos,
		UpgradeData upgradeData,
		LevelChunkTicks<Block> blockTicks,
		LevelChunkTicks<Fluid> fluidTicks,
		long inhabitedTime,
		LevelChunkSection[] sections,
		LevelChunk.PostLoadProcessor postLoad,
		BlendingData blendingData,
		CallbackInfo ci
	) {
		if (level == null || !level.isClientSide() || !FeatureFlags.clientChunkSlimmingEnabled()) {
			return;
		}
		LevelChunk self = (LevelChunk) (Object) this;
		self.blockTicks = CRPPACKOPTIMIZER$EMPTY_BLOCK_TICKS;
		self.fluidTicks = CRPPACKOPTIMIZER$EMPTY_FLUID_TICKS;
		self.gameEventListenerRegistrySections = CRPPACKOPTIMIZER$EMPTY_GAME_EVENTS;
		ChunkAccess access = self;
		access.structureStarts = EmptyNoOpMap.instance();
		access.structureReferences = EmptyNoOpMap.instance();
		access.pendingBlockEntities = EmptyNoOpMap.<BlockPos, CompoundTag>instance();
		access.postProcessing = CRPPACKOPTIMIZER$EMPTY_POST_PROCESSING;
	}
}
