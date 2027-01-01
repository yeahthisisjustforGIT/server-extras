package com.extras;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

public class QoL {
    private static final String MOB_KEY = "extras_mob";
    private static final ResourceKey<Enchantment> BEHEADING =
            ResourceKey.create(Registries.ENCHANTMENT, Extras.id("beheading"));

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 10 != 0) return;
            for (ServerPlayer player : server.getPlayerList().getPlayers()) convertSticks(player);
        });

        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, be) -> {
            if (!(level instanceof ServerLevel server) || !(be instanceof SpawnerBlockEntity)) return true;
            ItemStack tool = player.getMainHandItem();
            if (player.getAbilities().instabuild || !tool.isCorrectToolForDrops(state)
                    || enchantLevel(server, Enchantments.SILK_TOUCH, tool) == 0) return true;

            String mob = be.saveWithoutMetadata(server.registryAccess())
                    .getCompoundOrEmpty("SpawnData").getCompoundOrEmpty("entity").getStringOr("id", "");
            ItemStack drop = new ItemStack(Items.SPAWNER);
            if (!mob.isEmpty()) {
                CompoundTag tag = new CompoundTag();
                tag.putString(MOB_KEY, mob);
                drop.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
                drop.set(DataComponents.ITEM_NAME,
                        Component.literal("Spawner (" + mob.substring(mob.indexOf(':') + 1).replace('_', ' ') + ")"));
            }
            server.removeBlock(pos, false);
            Block.popResource(server, pos, drop);
            tool.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
            return false;
        });

        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(level instanceof ServerLevel server) || player.isSpectator()
                    || !player.getAbilities().mayBuild) return InteractionResult.PASS;
            ItemStack stack = player.getItemInHand(hand);
            BlockPos clicked = hit.getBlockPos();

            // Survival debug stick: only harmless rotations. Creative operators keep vanilla behaviour.
            if (stack.is(Items.DEBUG_STICK) && !player.canUseGameMasterBlocks()) {
                BlockState state = server.getBlockState(clicked);
                for (Property<?> property : state.getProperties()) {
                    String name = property.getName();
                    boolean safe = name.equals("axis") || name.equals("rotation")
                            || (name.equals("facing") && state.getBlock() instanceof StairBlock);
                    if (safe) {
                        server.setBlockAndUpdate(clicked, state.cycle(property));
                        return InteractionResult.SUCCESS;
                    }
                }
                return InteractionResult.PASS;
            }

            CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
            if (!stack.is(Items.SPAWNER) || custom == null) return InteractionResult.PASS;
            String mob = custom.copyTag().getStringOr(MOB_KEY, "");
            Identifier mobId = Identifier.tryParse(mob);
            if (mob.isEmpty() || mobId == null) return InteractionResult.PASS;
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(mobId).orElse(null);
            if (type == null) return InteractionResult.PASS;
            if (!player.isShiftKeyDown() && server.getBlockEntity(clicked) != null) return InteractionResult.PASS;

            BlockPlaceContext context = new BlockPlaceContext(player, hand, stack, hit);
            if (!context.canPlace()) return InteractionResult.FAIL;
            BlockPos pos = context.getClickedPos();
            server.setBlockAndUpdate(pos, Blocks.SPAWNER.defaultBlockState());
            BlockEntity placed = server.getBlockEntity(pos);
            if (placed instanceof SpawnerBlockEntity spawner) {
                spawner.setEntityId(type, server.getRandom());
                spawner.setChanged();
                server.sendBlockUpdated(pos, spawner.getBlockState(), spawner.getBlockState(), 3);
            }
            if (!player.getAbilities().instabuild) stack.shrink(1);
            return InteractionResult.SUCCESS;
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((victim, source) -> {
            if (!(victim.level() instanceof ServerLevel level)
                    || !(source.getEntity() instanceof ServerPlayer killer) || killer == victim) return;
            if (victim instanceof ServerPlayer dead) {
                ItemStack head = new ItemStack(Items.PLAYER_HEAD);
                head.set(DataComponents.PROFILE, ResolvableProfile.createResolved(dead.getGameProfile()));
                Block.popResource(level, victim.blockPosition(), head);
                return;
            }
            int beheading = enchantLevel(level, BEHEADING, killer.getMainHandItem());
            if (beheading == 0 || level.getRandom().nextFloat() >= 0.10f * beheading) return;
            Item head = headFor(victim);
            if (head != null) Block.popResource(level, victim.blockPosition(), new ItemStack(head));
        });
    }

    private static Item headFor(LivingEntity mob) {
        return switch (BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString()) {
            case "minecraft:skeleton" -> Items.SKELETON_SKULL;
            case "minecraft:wither_skeleton" -> Items.WITHER_SKELETON_SKULL;
            case "minecraft:zombie" -> Items.ZOMBIE_HEAD;
            case "minecraft:creeper" -> Items.CREEPER_HEAD;
            case "minecraft:piglin" -> Items.PIGLIN_HEAD;
            case "minecraft:ender_dragon" -> Items.DRAGON_HEAD;
            default -> null;
        };
    }

    private static int enchantLevel(ServerLevel level, ResourceKey<Enchantment> key, ItemStack stack) {
        Holder<Enchantment> holder = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key);
        return EnchantmentHelper.getItemEnchantmentLevel(holder, stack);
    }

    /** A stick renamed "Debug Stick" (in an anvil) becomes a debug stick. */
    private static void convertSticks(ServerPlayer player) {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            Component name = stack.getCustomName();
            if (!stack.is(Items.STICK) || name == null || !name.getString().equalsIgnoreCase("Debug Stick")) continue;
            int extra = stack.getCount() - 1;
            inventory.setItem(i, new ItemStack(Items.DEBUG_STICK));
            if (extra > 0) {
                ItemStack rest = new ItemStack(Items.STICK, extra);
                if (!inventory.add(rest)) Block.popResource((ServerLevel) player.level(), player.blockPosition(), rest);
            }
        }
    }
}
