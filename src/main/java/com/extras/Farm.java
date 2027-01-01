package com.extras;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * Keeps 3x3 chunks around each active loader working. The game stops plant growth and mob
 * spawning when no player is within 128 blocks, so the loader does both itself in that case.
 */
public class Farm {
    private static final int MOB_CAP = 25;
    private static final List<String> MOBS = List.of("zombie", "skeleton", "creeper");

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(Farm::tick);
    }

    private static String key(ServerLevel level, BlockPos pos) {
        return level.dimension().toString() + "|" + pos.asLong();
    }

    public static void set(ServerLevel level, BlockPos pos, boolean on) {
        String key = key(level, pos);
        Config.data.loaders.remove(key);
        if (on) Config.data.loaders.add(key);
        Config.save();

        int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
        for (int x = cx - 1; x <= cx + 1; x++) {
            for (int z = cz - 1; z <= cz + 1; z++) {
                level.setChunkForced(x, z, on || covered(level, x, z));
            }
        }
    }

    /** True if another active loader still needs this chunk. */
    private static boolean covered(ServerLevel level, int x, int z) {
        String prefix = level.dimension().toString() + "|";
        for (String key : Config.data.loaders) {
            if (!key.startsWith(prefix)) continue;
            BlockPos other = BlockPos.of(Long.parseLong(key.substring(prefix.length())));
            if (Math.abs((other.getX() >> 4) - x) <= 1 && Math.abs((other.getZ() >> 4) - z) <= 1) return true;
        }
        return false;
    }

    private static void tick(MinecraftServer server) {
        if (Config.data.loaders.isEmpty()) return;
        for (ServerLevel level : server.getAllLevels()) {
            String prefix = level.dimension().toString() + "|";
            for (String key : List.copyOf(Config.data.loaders)) {
                if (!key.startsWith(prefix)) continue;
                BlockPos pos = BlockPos.of(Long.parseLong(key.substring(prefix.length())));
                if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) continue;
                grow(level, pos);
                if (server.getTickCount() % 20 == 0) spawn(level, pos);
            }
        }
    }

    private static boolean playerNear(ServerLevel level, int chunkX, int chunkZ) {
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) continue;
            double dx = player.getX() - (chunkX * 16 + 8), dz = player.getZ() - (chunkZ * 16 + 8);
            if (dx * dx + dz * dz < 128 * 128) return true;
        }
        return false;
    }

    private static void grow(ServerLevel level, BlockPos loader) {
        RandomSource random = level.getRandom();
        for (int cx = (loader.getX() >> 4) - 1; cx <= (loader.getX() >> 4) + 1; cx++) {
            for (int cz = (loader.getZ() >> 4) - 1; cz <= (loader.getZ() >> 4) + 1; cz++) {
                if (!level.hasChunk(cx, cz) || playerNear(level, cx, cz)) continue;
                LevelChunk chunk = level.getChunk(cx, cz);
                LevelChunkSection[] sections = chunk.getSections();
                for (int i = 0; i < sections.length; i++) {
                    if (!sections[i].isRandomlyTicking()) continue;
                    int baseY = chunk.getSectionYFromSectionIndex(i) * 16;
                    for (int n = 0; n < 3; n++) {
                        int x = random.nextInt(16), y = random.nextInt(16), z = random.nextInt(16);
                        BlockState state = sections[i].getBlockState(x, y, z);
                        if (state.isRandomlyTicking()) {
                            state.randomTick(level, new BlockPos(cx * 16 + x, baseY + y, cz * 16 + z), random);
                        }
                    }
                }
            }
        }
    }

    /** Overworld zombies, skeletons and creepers, on dark solid floors. */
    private static void spawn(ServerLevel level, BlockPos loader) {
        int cx = loader.getX() >> 4, cz = loader.getZ() >> 4;
        if (level.dimension() != Level.OVERWORLD || level.getDifficulty() == Difficulty.PEACEFUL
                || playerNear(level, cx, cz)) return;
        AABB area = new AABB(loader.getX() - 24, loader.getY() - 32, loader.getZ() - 24,
                loader.getX() + 24, loader.getY() + 32, loader.getZ() + 24);
        int count = level.getEntitiesOfClass(Mob.class, area,
                mob -> mob.getType().getCategory() == MobCategory.MONSTER).size();
        RandomSource random = level.getRandom();
        int spawned = 0;
        for (int attempt = 0; attempt < 600 && spawned < 4 && count + spawned < MOB_CAP; attempt++) {
            BlockPos pos = new BlockPos((cx - 1) * 16 + random.nextInt(48),
                    loader.getY() - 24 + random.nextInt(49), (cz - 1) * 16 + random.nextInt(48));
            if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) continue;
            BlockPos floor = pos.below();
            if (!level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)
                    || !open(level, pos) || !open(level, pos.above())
                    || level.getBrightness(LightLayer.BLOCK, pos) > 0
                    || level.getMaxLocalRawBrightness(pos) > 7) continue;
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(
                    Identifier.withDefaultNamespace(MOBS.get(random.nextInt(MOBS.size()))));
            if (type.spawn(level, pos, EntitySpawnReason.NATURAL) instanceof Mob mob) {
                mob.setPersistenceRequired(); // otherwise it despawns instantly with no player near
                spawned++;
            }
        }
    }

    private static boolean open(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getCollisionShape(level, pos).isEmpty() && state.getFluidState().isEmpty();
    }
}
