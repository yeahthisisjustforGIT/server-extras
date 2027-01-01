package com.extras;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Owner-only abilities. Everything runs on the server. */
public class Tuning {
    private enum Kind { RED, MAX_RED, BLUE_ORB, PURPLE }

    private static final class Orb {
        Kind kind;
        ServerLevel level;
        Vec3 pos;
        Vec3 direction;
        int life;
        int age;
        final Set<UUID> hit = new HashSet<>();
    }

    private static final class Flash {
        String kind;
        Vec3 pos;
        Vec3 direction;
        int age;
        int life;
    }

    private static final List<Flash> FLASHES = new ArrayList<>();
    private static final List<Orb> ORBS = new ArrayList<>();
    private static final Map<UUID, Projectile> HELD = new HashMap<>();
    private static float energy = 100;
    private static boolean infinity, destruction, wasSneaking;
    private static final List<Integer> taps = new ArrayList<>();
    private static int now, redReady, blueReady, purpleReady;

    private static final String OWNER = "Ender858589";

    private static boolean isOwner(Player player) {
        return player.getGameProfile().name().equalsIgnoreCase(OWNER);
    }

    public static void register() {
        UseItemCallback.EVENT.register((player, level, hand) -> cast(player, level.isClientSide(), hand));
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> cast(player, level.isClientSide(), hand));

        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (!infinity || !(entity instanceof ServerPlayer player) || !isOwner(player)) return true;
            Entity attacker = source.getEntity() != null ? source.getEntity() : source.getDirectEntity();
            if (attacker == null || attacker == player) return true;
            if (limited(player)) {
                if (energy < 3) return true;
                energy -= 3;
            }
            return false;
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            now = server.getTickCount();
            ServerPlayer owner = null;
            for (ServerPlayer p : server.getPlayerList().getPlayers()) if (isOwner(p)) owner = p;
            if (owner == null || !owner.isAlive() || owner.isSpectator()) {
                ORBS.clear();
                FLASHES.clear();
                release();
                if (owner != null) {
                    Fx.set(owner, Fx.EYES, "");
                    Fx.set(owner, Fx.SPELLS, "");
                }
                return;
            }
            gestures(owner);
            tickInfinity(owner);
            tickOrbs(owner);
            share(owner);
            if (!infinity || !limited(owner)) energy = Math.min(100, energy + 0.2f);
            if (now % 10 == 0 && limited(owner) && (energy < 99 || infinity)) {
                owner.sendOverlayMessage(Component.literal("\u00a79" + (int) energy
                        + (infinity ? " \u00a7b\u221e" : "") + (destruction ? " \u00a7c\u2739" : "")));
            }
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> release());
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            ORBS.clear();
            FLASHES.clear();
            taps.clear();
            energy = 100;
            infinity = destruction = false;
            redReady = blueReady = purpleReady = 0;
        });
    }

    /** Three quick sneaks: looking straight up toggles infinity, straight down toggles destruction. */
    private static void gestures(ServerPlayer player) {
        boolean sneaking = player.isShiftKeyDown();
        if (sneaking && !wasSneaking && Math.abs(player.getXRot()) > 75) {
            taps.removeIf(t -> now - t > 30);
            taps.add(now);
            if (taps.size() >= 3) {
                taps.clear();
                boolean up = player.getXRot() < 0;
                if (up) infinity = !infinity; else destruction = !destruction;
                if (up && !infinity) release();
                player.sendOverlayMessage(Component.literal(up
                        ? "Infinity " + (infinity ? "on" : "off")
                        : "Destruction " + (destruction ? "on" : "off")));
            }
        }
        wasSneaking = sneaking;
    }

    private static InteractionResult cast(Player user, boolean client, InteractionHand hand) {
        if (client || !(user instanceof ServerPlayer player) || !isOwner(player) || player.isSpectator()) {
            return InteractionResult.PASS;
        }
        var main = player.getMainHandItem();
        var off = player.getOffhandItem();
        boolean combo = (main.is(Items.REDSTONE_BLOCK) && off.is(Items.LAPIS_BLOCK))
                || (main.is(Items.LAPIS_BLOCK) && off.is(Items.REDSTONE_BLOCK));
        ServerLevel level = (ServerLevel) player.level();

        if (combo) {
            if (hand == InteractionHand.MAIN_HAND && ready(player, purpleReady, 90)) {
                purpleReady = now + 800;
                spawn(Kind.PURPLE, level, player, 40);
            }
            return InteractionResult.SUCCESS;
        }
        if (hand != InteractionHand.OFF_HAND) return InteractionResult.PASS;

        if (off.is(Items.REDSTONE) && ready(player, redReady, 20)) {
            redReady = now + 40;
            spawn(Kind.RED, level, player, 9);
        } else if (off.is(Items.REDSTONE_BLOCK) && ready(player, redReady, 45)) {
            redReady = now + 140;
            spawn(Kind.MAX_RED, level, player, 16);
        } else if (off.is(Items.LAPIS_LAZULI) && ready(player, blueReady, 20)) {
            blueReady = now + 40;
            pullToMe(level, player);
        } else if (off.is(Items.LAPIS_BLOCK) && ready(player, blueReady, 45)) {
            blueReady = now + 200;
            spawn(Kind.BLUE_ORB, level, player, 100);
        }
        boolean technique = off.is(Items.REDSTONE) || off.is(Items.REDSTONE_BLOCK)
                || off.is(Items.LAPIS_LAZULI) || off.is(Items.LAPIS_BLOCK);
        return technique ? InteractionResult.SUCCESS : InteractionResult.PASS;
    }

    /** A carved pumpkin on your head is the blindfold: energy only matters while it is on. */
    private static boolean limited(Player player) {
        return player.getItemBySlot(EquipmentSlot.HEAD).is(Items.CARVED_PUMPKIN);
    }

    private static void flash(String kind, Vec3 pos, Vec3 direction, int life) {
        Flash f = new Flash();
        f.kind = kind;
        f.pos = pos;
        f.direction = direction;
        f.life = life;
        FLASHES.add(f);
    }

    /** Tells every client what to draw for the owner. */
    private static void share(ServerPlayer owner) {
        boolean covered = limited(owner);
        Fx.set(owner, Fx.EYES, covered ? "" : Config.data.eyeHeight + "," + Config.data.eyeSpacing);
        StringBuilder out = new StringBuilder();
        for (Orb orb : ORBS) {
            Vec3 velocity = orb.kind == Kind.BLUE_ORB ? Vec3.ZERO
                    : orb.direction.scale(orb.kind == Kind.PURPLE ? 1.0 : 1.8);
            describe(out, orb.kind.name(), orb.pos, velocity, orb.age, orb.age + orb.life);
        }
        Iterator<Flash> it = FLASHES.iterator();
        while (it.hasNext()) {
            Flash f = it.next();
            describe(out, f.kind, f.pos, f.direction, f.age, f.life);
            if (++f.age >= f.life) it.remove();
        }
        Fx.set(owner, Fx.SPELLS, out.toString());
    }

    private static void describe(StringBuilder out, String kind, Vec3 p, Vec3 v, int age, int life) {
        out.append(kind).append(',').append(p.x).append(',').append(p.y).append(',').append(p.z)
                .append(',').append(v.x).append(',').append(v.y).append(',').append(v.z)
                .append(',').append(age).append(',').append(life).append(';');
    }

    /** Spends energy if the cooldown is over and there is enough. */
    private static boolean ready(ServerPlayer player, int readyAt, int cost) {
        if (now < readyAt) return false;
        if (limited(player)) {
            if (energy < cost) return false;
            energy -= cost;
        }
        return true;
    }

    private static void spawn(Kind kind, ServerLevel level, ServerPlayer player, int life) {
        Orb orb = new Orb();
        orb.kind = kind;
        orb.level = level;
        orb.direction = player.getLookAngle();
        orb.pos = player.getEyePosition().add(orb.direction.scale(kind == Kind.BLUE_ORB ? 6 : 1.5));
        orb.life = life;
        ORBS.add(orb);
    }

    private static List<LivingEntity> around(ServerLevel level, Vec3 center, double radius, ServerPlayer owner) {
        return level.getEntitiesOfClass(LivingEntity.class, new AABB(center, center).inflate(radius),
                e -> e != owner && e.isAlive() && !e.isSpectator()
                        && e.getBoundingBox().getCenter().distanceTo(center) <= radius);
    }

    private static void damage(ServerLevel level, ServerPlayer owner, LivingEntity target, float amount) {
        target.hurtServer(level, level.damageSources().playerAttack(owner), amount);
    }

    private static void shove(Entity entity, Vec3 velocity) {
        entity.setDeltaMovement(velocity);
        entity.syncVelocity = true;
    }

    private static void pullToMe(ServerLevel level, ServerPlayer owner) {
        Vec3 eye = owner.getEyePosition();
        Vec3 look = owner.getLookAngle();
        flash("PULL", eye, look, 12);
        for (LivingEntity target : around(level, eye, 16, owner)) {
            Vec3 to = target.getBoundingBox().getCenter().subtract(eye);
            if (to.normalize().dot(look) < 0.8) continue;
            shove(target, to.normalize().scale(-Math.min(3.2, 0.7 + to.length() * 0.17)).add(0, 0.3, 0));
        }
    }

    private static void destroy(ServerLevel level, Vec3 center, int radius) {
        if (!destruction) return;
        BlockPos middle = BlockPos.containing(center);
        for (BlockPos pos : BlockPos.betweenClosed(middle.offset(-radius, -radius, -radius),
                middle.offset(radius, radius, radius))) {
            if (pos.distSqr(middle) > radius * radius) continue;
            BlockState state = level.getBlockState(pos);
            float hardness = state.getDestroySpeed(level, pos);
            // Keeps bedrock, obsidian, chests and other containers safe.
            if (state.isAir() || hardness < 0 || hardness >= 50 || level.getBlockEntity(pos) != null) continue;
            level.destroyBlock(pos.immutable(), false);
        }
    }

    private static void tickOrbs(ServerPlayer owner) {
        Iterator<Orb> it = ORBS.iterator();
        while (it.hasNext()) {
            Orb orb = it.next();
            orb.age++;
            ServerLevel level = orb.level;
            boolean done = --orb.life <= 0 || level != owner.level();
            if (!done && orb.kind == Kind.BLUE_ORB) {
                // Steer by looking: the orb chases a point 10 blocks along your view.
                Vec3 goal = owner.getEyePosition().add(owner.getLookAngle().scale(10));
                Vec3 step = goal.subtract(orb.pos);
                orb.pos = orb.pos.add(step.length() > 0.6 ? step.normalize().scale(0.6) : step);
                for (Entity e : level.getEntities(owner, new AABB(orb.pos, orb.pos).inflate(9))) {
                    Vec3 to = orb.pos.subtract(e.getBoundingBox().getCenter());
                    if (to.length() > 0.3) shove(e, e.getDeltaMovement().scale(0.4).add(to.normalize().scale(0.75)));
                }
                if (orb.life % 10 == 0) {
                    destroy(level, orb.pos, 2);
                }
            } else if (!done) {
                boolean purple = orb.kind == Kind.PURPLE;
                double speed = purple ? 1.0 : 1.8;
                Vec3 next = orb.pos.add(orb.direction.scale(speed));
                if (purple) {
                    destroy(level, next, 3);
                    for (LivingEntity t : around(level, next, 3.0, owner)) {
                        if (orb.hit.add(t.getUUID())) damage(level, owner, t, 26);
                    }
                } else {
                    boolean max = orb.kind == Kind.MAX_RED;
                    boolean wall = level.clip(new ClipContext(orb.pos, next, ClipContext.Block.COLLIDER,
                            ClipContext.Fluid.NONE, owner)).getType() != HitResult.Type.MISS;
                    if (wall || !around(level, next, 1.5, owner).isEmpty()) {
                        Vec3 at = wall ? orb.pos : next;
                        for (LivingEntity t : around(level, at, max ? 5 : 2.5, owner)) {
                            damage(level, owner, t, max ? 14 : 8);
                            Vec3 away = orb.direction.scale(max ? 2.5 : 1.4);
                            shove(t, new Vec3(away.x, Math.max(0.4, away.y), away.z));
                        }
                        flash(max ? "BURST_MAX" : "BURST_RED", at, orb.direction, max ? 14 : 10);
                        destroy(level, next, max ? 4 : 2);
                        done = true;
                    }
                }
                orb.pos = next;
            }
            if (done) it.remove();
        }
    }

    /** Things get slower the closer they come, and stop before touching you. */
    private static void tickInfinity(ServerPlayer owner) {
        if (!infinity) return;
        if (limited(owner)) energy = Math.max(0, energy - 0.2f);
        if (limited(owner) && energy <= 0) {
            infinity = false;
            release();
            owner.sendOverlayMessage(Component.literal("Infinity off"));
            return;
        }
        ServerLevel level = (ServerLevel) owner.level();
        Vec3 me = owner.getBoundingBox().getCenter();
        AABB area = new AABB(me, me).inflate(5);
        Set<UUID> near = new HashSet<>();

        for (Projectile p : level.getEntitiesOfClass(Projectile.class, area, p -> p.getOwner() != owner)) {
            Vec3 to = me.subtract(p.getBoundingBox().getCenter());
            Vec3 velocity = p.getDeltaMovement();
            boolean held = HELD.containsKey(p.getUUID());
            if (!held && (velocity.dot(to) <= 0 || p.isNoGravity())) continue;
            near.add(p.getUUID());
            HELD.put(p.getUUID(), p);
            p.setNoGravity(true);
            double limit = Math.max(0, (to.length() - 1.6) * 0.12);
            if (velocity.length() > limit) shove(p, velocity.normalize().scale(limit));
        }
        for (LivingEntity e : around(level, me, 3.0, owner)) {
            Vec3 to = me.subtract(e.getBoundingBox().getCenter());
            e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 10, 5, false, false));
            Vec3 velocity = e.getDeltaMovement();
            if (to.length() < 1.75) {
                Vec3 away = to.normalize().scale(-0.15);
                shove(e, new Vec3(away.x, velocity.y, away.z));
            } else if (velocity.dot(to) > 0) {
                shove(e, new Vec3(velocity.x * 0.3, velocity.y, velocity.z * 0.3));
            }
        }
        HELD.entrySet().removeIf(entry -> {
            if (near.contains(entry.getKey())) return false;
            entry.getValue().setNoGravity(false);
            return true;
        });
    }

    private static void release() {
        HELD.values().forEach(p -> p.setNoGravity(false));
        HELD.clear();
    }
}
