package com.extras;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Draws auras, eyes and abilities as glowing shapes. */
public class Visuals implements ClientModInitializer {
    private record Quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int from, int to) { }

    private static final Vec3 X = new Vec3(1, 0, 0), Y = new Vec3(0, 1, 0), Z = new Vec3(0, 0, 1);

    private final List<Quad> solid = new ArrayList<>();
    private final List<Quad> glow = new ArrayList<>();

    @Override
    public void onInitializeClient() {
        LevelRenderEvents.COLLECT_SUBMITS.register(this::render);
    }

    private void render(LevelRenderContext context) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        double time = (mc.level.getGameTime() % 24000) + partial;
        solid.clear();
        glow.clear();

        for (Player p : mc.level.players()) {
            if (p.isSpectator()) continue;
            boolean self = p == mc.player && mc.options.getCameraType().isFirstPerson();
            if (!p.isInvisible()) {
                String aura = p.getAttached(Fx.AURA);
                if (aura != null) aura(p, aura, partial, time, self);
                String eyes = p.getAttached(Fx.EYES);
                if (eyes != null && !eyes.isEmpty() && !self) eyes(p, eyes, partial, time);
            }
            String spells = p.getAttached(Fx.SPELLS);
            if (spells != null && !spells.isEmpty()) {
                for (String spell : spells.split(";")) spell(spell.split(","), partial, time);
            }
        }

        Vec3 camera = context.levelState().cameraRenderState.pos;
        // Only the owner's eyes are ever "open", and a pumpkin closes them.
        String mine = mc.player.getAttached(Fx.EYES);
        if (mine != null && !mine.isEmpty()) hearts(mc, camera, partial);
        submit(context, List.copyOf(solid), camera, false);
        submit(context, List.copyOf(glow), camera, true);
    }

    private void submit(LevelRenderContext context, List<Quad> quads, Vec3 camera, boolean additive) {
        if (quads.isEmpty()) return;
        context.submitNodeCollector().submitCustomGeometry(context.poseStack(),
                additive ? RenderTypes.lightning() : RenderTypes.debugFilledBox(), (pose, buffer) -> {
                    for (Quad q : quads) {
                        Vec3[] corners = {q.a, q.b, q.c, q.d};
                        int[] colors = {q.from, q.from, q.to, q.to};
                        // Both windings, so shapes show from either side.
                        for (int i : new int[]{0, 1, 2, 3, 3, 2, 1, 0}) {
                            Vec3 v = corners[i].subtract(camera);
                            buffer.addVertex(pose, (float) v.x, (float) v.y, (float) v.z).setColor(colors[i]);
                        }
                    }
                });
    }

    // ---------- health ----------

    private static final String[] HEART = {".XX.XX.", "XXXXXXX", "XXXXXXX", ".XXXXX.", "..XXX..", "...X..."};
    private static final double PIXEL = 0.018;

    private void hearts(Minecraft mc, Vec3 camera, float partial) {
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof LivingEntity living) || e instanceof ArmorStand || e == mc.player
                    || !living.isAlive() || living.isInvisible() || mc.player.distanceTo(living) > 24) continue;
            Vec3 above = living.getPosition(partial)
                    .add(0, living.getBbHeight() + (living instanceof Player ? 0.8 : 0.35), 0);
            Vec3 forward = unit(above.subtract(camera), Z);
            Vec3 right = unit(forward.cross(Y), X);
            Vec3 up = right.cross(forward);

            // Up to 20 hearts are shown as they are; tougher mobs are scaled to fit 20.
            double max = living.getMaxHealth();
            int total = (int) Math.min(20, Math.ceil(max / 2));
            double filled = max > 40 ? living.getHealth() / max * 20 : living.getHealth() / 2;
            for (int i = 0; i < total; i++) {
                int row = i / 10;
                int inRow = Math.min(10, total - row * 10);
                Vec3 corner = above.add(right.scale((i % 10 - inRow / 2.0) * 8 * PIXEL))
                        .add(up.scale(row * 7 * PIXEL));
                double amount = filled - i;
                int width = amount >= 0.75 ? 7 : amount > 0 ? 4 : 0;
                heart(corner, right, up, forward, width);
            }
        }
    }

    /** A pixel heart: dark outline and back, with the left "width" columns filled red. */
    private void heart(Vec3 corner, Vec3 right, Vec3 up, Vec3 forward, int width) {
        for (int row = 0; row < HEART.length; row++) {
            int from = HEART[row].indexOf('X');
            int to = HEART[row].lastIndexOf('X') + 1;
            double y = HEART.length - row;
            pixels(corner, right, up, from - 0.5, to + 0.5, y - 0.5, y + 1.5, argb(0.85, 0x100000));
            Vec3 front = corner.subtract(forward.scale(0.004));
            pixels(front, right, up, from, to, y, y + 1, argb(1.0, 0x4A1010));
            if (width > from) {
                pixels(corner.subtract(forward.scale(0.008)), right, up, from, Math.min(to, width), y, y + 1,
                        argb(1.0, row == 1 ? 0xFF6060 : 0xE01818));
            }
        }
    }

    private void pixels(Vec3 corner, Vec3 right, Vec3 up, double x0, double x1, double y0, double y1, int color) {
        Vec3 left = corner.add(right.scale(x0 * PIXEL));
        Vec3 end = corner.add(right.scale(x1 * PIXEL));
        solid.add(new Quad(left.add(up.scale(y0 * PIXEL)), end.add(up.scale(y0 * PIXEL)),
                end.add(up.scale(y1 * PIXEL)), left.add(up.scale(y1 * PIXEL)), color, color));
    }

    // ---------- shapes ----------

    private static int argb(double alpha, int rgb) {
        int a = (int) (Math.max(0, Math.min(1, alpha)) * 255);
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    private static Vec3 unit(Vec3 v, Vec3 fallback) {
        return v.lengthSqr() < 1.0e-6 ? fallback : v.normalize();
    }

    private void sphere(List<Quad> list, Vec3 c, double r, int color) {
        int lat = 10, lon = 16;
        for (int i = 0; i < lat; i++) {
            double a0 = Math.PI * i / lat, a1 = Math.PI * (i + 1) / lat;
            for (int j = 0; j < lon; j++) {
                double b0 = Math.PI * 2 * j / lon, b1 = Math.PI * 2 * (j + 1) / lon;
                list.add(new Quad(point(c, r, a0, b0), point(c, r, a0, b1), point(c, r, a1, b1), point(c, r, a1, b0),
                        color, color));
            }
        }
    }

    private static Vec3 point(Vec3 c, double r, double a, double b) {
        return c.add(Math.sin(a) * Math.cos(b) * r, Math.cos(a) * r, Math.sin(a) * Math.sin(b) * r);
    }

    /** A flat ring in the plane of u and v. */
    private void ring(List<Quad> list, Vec3 c, Vec3 u, Vec3 v, double r, double width, int color) {
        int steps = 32;
        for (int i = 0; i < steps; i++) {
            double a0 = Math.PI * 2 * i / steps, a1 = Math.PI * 2 * (i + 1) / steps;
            Vec3 d0 = u.scale(Math.cos(a0)).add(v.scale(Math.sin(a0)));
            Vec3 d1 = u.scale(Math.cos(a1)).add(v.scale(Math.sin(a1)));
            list.add(new Quad(c.add(d0.scale(r)), c.add(d1.scale(r)),
                    c.add(d1.scale(r + width)), c.add(d0.scale(r + width)), color, color & 0x00FFFFFF));
        }
    }

    /** A strip that narrows to a point and fades out. */
    private void streak(List<Quad> list, Vec3 base, Vec3 tip, Vec3 side, double width, int color) {
        Vec3 half = side.scale(width / 2);
        list.add(new Quad(base.subtract(half), base.add(half),
                tip.add(half.scale(0.05)), tip.subtract(half.scale(0.05)), color, color & 0x00FFFFFF));
    }

    /** A jagged bolt that changes shape a few times a second. */
    private void bolt(Vec3 from, Vec3 to, double jitter, double time, int seed, int color) {
        Vec3 last = from;
        int frame = (int) (time / 2);
        for (int i = 1; i <= 5; i++) {
            Vec3 next = from.lerp(to, i / 5.0);
            if (i < 5) {
                next = next.add(noise(seed, frame, i) * jitter, noise(seed + 7, frame, i) * jitter,
                        noise(seed + 13, frame, i) * jitter);
            }
            Vec3 side = unit(next.subtract(last).cross(Y), X).scale(0.018);
            glow.add(new Quad(last.subtract(side), last.add(side), next.add(side), next.subtract(side), color, color));
            last = next;
        }
    }

    private static double noise(int a, int b, int c) {
        double n = Math.sin(a * 12.9898 + b * 78.233 + c * 37.719) * 43758.5453;
        return (n - Math.floor(n)) * 2 - 1;
    }

    // ---------- auras ----------

    private static int pick(String hex, int fallback) {
        return hex.equals("-") ? fallback : Integer.parseInt(hex, 16);
    }

    private void aura(Player p, String settings, float partial, double time, boolean self) {
        String[] s = settings.split(",");
        if (s.length < 7 || s[0].equals("off")) return;
        String style = s[0];
        int[] base = switch (style) {
            case "saiyan" -> new int[]{0xFFC400, 0xFFF6B0};
            case "kaioken" -> new int[]{0xD0100A, 0xFF7A50};
            case "blue" -> new int[]{0x1560FF, 0x90E0FF};
            case "cursed" -> new int[]{0x30C8FF, 0xC8F4FF};
            case "shadow" -> new int[]{0x12001C, 0x7A20C0};
            case "sakura" -> new int[]{0xFF8FBC, 0xFFE0EC};
            case "lightning" -> new int[]{0x50A0FF, 0xF0FAFF};
            case "frost" -> new int[]{0x80D8FF, 0xFFFFFF};
            case "galaxy" -> new int[]{0x6A30D0, 0xFFE8A0};
            case "water" -> new int[]{0x1880E0, 0xA0F0FF};
            case "halo" -> new int[]{0xFFD860, 0xFFFFF0};
            case "wings" -> new int[]{0xE02020, 0xFFA040};
            default -> new int[]{0x9B30FF, 0xF4E4FF};
        };
        int main = pick(s[1], base[0]);
        int accent = pick(s[2], base[1]);
        double size = Double.parseDouble(s[3]);
        if (self) size = Math.min(1, size);
        double t = time * Double.parseDouble(s[4]);
        Vec3 feet = p.getPosition(partial);
        List<Part> body = body(p, partial, self);
        // Flames stream backwards when you move.
        Vec3 drag = new Vec3(p.getX() - p.xo, p.getY() - p.yo, p.getZ() - p.zo).scale(-2.5);
        if (drag.length() > 1.2) drag = drag.normalize().scale(1.2);
        boolean upright = p.getPose() == Pose.STANDING || p.getPose() == Pose.CROUCHING;
        int solidStart = solid.size(), glowStart = glow.size();

        if (upright) {
            switch (style) {
                case "saiyan", "kaioken", "blue" ->
                        flames(feet, main, accent, style.equals("kaioken") ? 2.8 : 2.5, t, self, drag);
                case "cursed" -> cursed(p, feet, partial, t, main, accent);
                case "shadow" -> shadow(feet, t, self, main, accent);
                case "sakura" -> sakura(feet, t, self, main, accent);
                case "cubes" -> cubes(feet, t, self, main, accent);
                default -> { }
            }
            if (size != 1) {
                resize(solid, solidStart, feet, size);
                resize(glow, glowStart, feet, size);
            }
        }

        // The part that sticks to the model, so it turns and tilts with you.
        switch (style) {
            case "saiyan", "kaioken", "blue" -> { shell(body, main, 0.08, size); wisps(glow, body, main, accent, 0.26, size, t * 1.3, 6); }
            case "cursed" -> { shell(body, main, 0.06, size); wisps(glow, body, main, accent, 0.18, size, t, 3); }
            case "shadow" -> { shell(body, accent, 0.05, size); wisps(solid, body, main, main, 0.3, size, t * 0.7, 5); }
            case "sakura" -> { shell(body, main, 0.05, size); petals(body, t, main, accent, size); }
            case "cubes" -> { shell(body, main, 0.05, size); cubes(body, t, main, accent, size); }
            case "lightning" -> { shell(body, main, 0.08, size); arcs(body, t, main, accent, size); }
            case "frost" -> { shell(body, accent, 0.06, size); frost(body, feet, t, main, accent, size); }
            case "galaxy" -> { shell(body, main, 0.1, size); galaxy(feet, t, main, accent, size, self); }
            case "water" -> { shell(body, main, 0.08, size); water(feet, t, main, accent, size, self); }
            case "halo" -> { shell(body, main, 0.04, size); halo(t, main, accent, size); }
            case "wings" -> { shell(body, main, 0.05, size); wings(t, main, accent, size); }
            default -> { }
        }
        if (s[6].equals("on")) {
            ring(glow, feet.add(0, 0.05, 0), X, Z, (0.75 + 0.08 * Math.sin(t * 0.4)) * size, 0.3, argb(0.5, main));
            double wave = (t * 0.035) % 1.0;
            ring(glow, feet.add(0, 0.04, 0), X, Z, (0.4 + wave * 1.3) * size, 0.12, argb(0.6 * (1 - wave), accent));
        }
        if (s[5].equals("on")) sparks(feet, accent, t, self);
    }

    private void resize(List<Quad> list, int start, Vec3 origin, double size) {
        for (int i = start; i < list.size(); i++) {
            Quad q = list.get(i);
            list.set(i, new Quad(origin.lerp(q.a, size), origin.lerp(q.b, size), origin.lerp(q.c, size),
                    origin.lerp(q.d, size), q.from, q.to));
        }
    }

    private void flames(Vec3 feet, int outer, int inner, double height, double time, boolean self, Vec3 drag) {
        double top = self ? 0.8 : height * (1 + 0.14 * Math.sin(time * 0.22) + 0.08 * Math.sin(time * 0.57));
        int count = 18;
        for (int i = 0; i < count; i++) {
            double angle = Math.PI * 2 * i / count + time * 0.045 + Math.sin(time * 0.2 + i) * 0.18;
            Vec3 out = new Vec3(Math.cos(angle), 0, Math.sin(angle));
            Vec3 side = new Vec3(-out.z, 0, out.x);
            double flicker = 0.55 + 0.3 * Math.sin(time * 0.9 + i * 2.4) + 0.15 * Math.sin(time * 1.7 + i * 5.1);
            Vec3 base = feet.add(out.scale(0.55));
            Vec3 tip = feet.add(out.scale(0.28 + 0.12 * Math.sin(time * 0.4 + i)))
                    .add(side.scale(0.24 * Math.sin(time * 0.8 + i * 1.7))).add(0, top * flicker, 0).add(drag);
            streak(glow, base, tip, side, 0.34, argb(0.45, outer));
            streak(glow, base, base.lerp(tip, 0.6), side, 0.16, argb(0.55, inner));
        }
        // Energy rising off the ground.
        for (int i = 0; i < 3; i++) {
            double rise = (time * 0.04 + i / 3.0) % 1.0;
            ring(glow, feet.add(0, rise * top * 0.6, 0), X, Z, 0.75 - rise * 0.3, 0.08, argb(0.5 * (1 - rise), inner));
        }
    }

    private void shadow(Vec3 feet, double time, boolean self, int main, int accent) {
        double top = self ? 0.8 : 2.1;
        for (int i = 0; i < 18; i++) {
            double rise = (time * 0.025 + i / 18.0) % 1.0;
            double angle = time * 0.08 + i * 2.399;
            Vec3 from = feet.add(Math.cos(angle) * 0.6, rise * top, Math.sin(angle) * 0.6);
            Vec3 to = feet.add(Math.cos(angle + 0.9) * 0.5, rise * top + 0.35, Math.sin(angle + 0.9) * 0.5);
            streak(solid, from, to, Y, 0.22 * (1 - rise), argb(0.75, main));
            streak(glow, from, to, Y, 0.06, argb(0.5 * (1 - rise), accent));
        }
        ring(solid, feet.add(0, 0.02, 0), X, Z, 0.05, 1.0, argb(0.6, main));
        ring(glow, feet.add(0, 0.04, 0), X, Z, 0.9, 0.12, argb(0.6, accent));
    }

    private void sakura(Vec3 feet, double time, boolean self, int main, int accent) {
        double top = self ? 0.8 : 2.2;
        for (int i = 0; i < 30; i++) {
            double fall = 1.0 - (time * 0.012 + i / 30.0) % 1.0;
            double angle = time * 0.05 + i * 2.399;
            double r = 0.55 + 0.35 * Math.abs(noise(i, 1, 1));
            Vec3 c = feet.add(Math.cos(angle) * r, fall * top, Math.sin(angle) * r);
            Vec3 u = new Vec3(Math.cos(time * 0.2 + i), Math.sin(time * 0.15 + i), 0).scale(0.07);
            Vec3 v = new Vec3(0, Math.cos(time * 0.17 + i), Math.sin(time * 0.17 + i)).scale(0.045);
            int color = argb(0.9, i % 3 == 0 ? accent : main);
            solid.add(new Quad(c.add(u), c.add(v), c.subtract(u), c.subtract(v), color, color));
        }
        ring(glow, feet.add(0, 0.03, 0), X, Z, 0.75, 0.25, argb(0.4, main));
    }

    private void cubes(Vec3 feet, double time, boolean self, int main, int accent) {
        for (int i = 0; i < 20; i++) {
            double rise = (time * 0.015 + i / 20.0) % 1.0;
            double angle = time * 0.07 + i * 2.399;
            Vec3 c = feet.add(Math.cos(angle) * 0.75, rise * (self ? 0.8 : 2.2), Math.sin(angle) * 0.75);
            double half = 0.07 * (1 - rise) + 0.02;
            cube(solid, c, half, time * 0.1 + i, argb(0.9, i % 3 == 0 ? accent : main));
            cube(glow, c, half * 1.8, time * 0.1 + i, argb(0.25, main));
        }
    }

    /** One box of the player model: centre plus its three half-size axes. */
    private record Part(Vec3 c, Vec3 x, Vec3 y, Vec3 z) { }

    private Part torso, head;
    private final List<Vec3> hands = new ArrayList<>();

    /** Boxes that follow the head, torso, arms and legs in whatever pose the player is in. */
    private List<Part> body(Player p, float partial, boolean self) {
        List<Part> parts = new ArrayList<>();
        torso = head = null;
        hands.clear();
        Pose pose = p.getPose();
        double px = 0.9375 / 16;
        float pitch = p.getViewXRot(partial);
        float headYaw = p.getViewYRot(partial);
        Vec3 look = Vec3.directionFromRotation(pitch, headYaw);
        Vec3 headUp = Vec3.directionFromRotation(pitch - 90, headYaw);
        Vec3 headRight = Vec3.directionFromRotation(0, headYaw + 90);
        double yaw = Math.toRadians(Mth.rotLerp(partial, p.yBodyRotO, p.yBodyRot));
        Vec3 right = new Vec3(Math.cos(yaw), 0, Math.sin(yaw));
        Vec3 front = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        Vec3 feet = p.getPosition(partial);

        if (pose == Pose.SWIMMING || pose == Pose.FALL_FLYING) {
            // Lying flat: the whole body points where you look.
            Vec3 middle = feet.add(0, 0.3, 0);
            Vec3 side = unit(look.cross(Y), right);
            Vec3 thick = side.cross(look);
            parts.add(new Part(middle, side.scale(4 * px), look.scale(6 * px), thick.scale(2 * px)));
            parts.add(new Part(middle.subtract(look.scale(12 * px)), side.scale(4 * px), look.scale(6 * px), thick.scale(2 * px)));
            if (!self) parts.add(new Part(middle.add(look.scale(10 * px)), side.scale(4 * px), look.scale(4 * px), thick.scale(4 * px)));
            return parts;
        }
        if (pose != Pose.STANDING && pose != Pose.CROUCHING) return parts;

        boolean crouch = pose == Pose.CROUCHING;
        boolean riding = p.isPassenger();
        // A sneaking player model is drawn 2/16 of a block lower, with the legs set back.
        if (crouch) feet = feet.add(0, -0.125, 0);
        Vec3 hip = feet.add(0, (crouch ? 11.8 : 12) * px, 0);
        if (crouch) hip = hip.subtract(front.scale(4 * px));
        // Crouching tips the torso forwards.
        double lean = crouch ? 0.5 : 0;
        Vec3 spine = Y.scale(Math.cos(lean)).add(front.scale(Math.sin(lean)));
        Vec3 chest = front.scale(Math.cos(lean)).subtract(Y.scale(Math.sin(lean)));
        Vec3 neck = feet.add(0, (crouch ? 20.8 : 24) * px, 0);

        double phase = p.walkAnimation.position(partial) * 0.6662;
        double amount = Math.min(1, p.walkAnimation.speed(partial));
        double attack = Math.sin(Math.sqrt(p.getSwingAnimation(partial)) * Math.PI);

        for (int side = -1; side <= 1; side += 2) {
            double leg = riding ? 1.4 : Math.cos(phase + (side > 0 ? 0 : Math.PI)) * 1.2 * amount;
            parts.add(limb(hip.add(right.scale(side * 2 * px)), right, front, leg, 2 * px, px));
        }
        torso = new Part(neck.subtract(spine.scale(6 * px)), right.scale(4 * px), spine.scale(6 * px), chest.scale(2 * px));
        parts.add(torso);

        for (int side = -1; side <= 1; side += 2) {
            double arm = Math.cos(phase + (side > 0 ? Math.PI : 0)) * amount;
            boolean mainArm = (side > 0) == (p.getMainArm() == HumanoidArm.RIGHT);
            ItemStack held = mainArm ? p.getMainHandItem() : p.getOffhandItem();
            if (!held.isEmpty()) arm = arm * 0.5 + 0.31;
            if (mainArm) arm += attack * 1.4;
            if (crouch) arm -= 0.4;
            Vec3 pivot = feet.add(0, (crouch ? 18.8 : 22) * px, 0).add(right.scale(side * 5 * px));
            Vec3 down = Y.scale(-Math.cos(arm)).add(front.scale(Math.sin(arm)));
            Vec3 depth = front.scale(Math.cos(arm)).add(Y.scale(Math.sin(arm)));
            Vec3 middle = pivot.add(right.scale(side * px)).add(down.scale(4 * px));
            hands.add(middle.add(down.scale(5 * px)));
            if (!self) parts.add(new Part(middle, right.scale(2 * px), down.scale(6 * px), depth.scale(2 * px)));
        }
        if (self) return parts; // keep your own view clear
        // The head turns and tilts around the neck.
        Vec3 headBase = feet.add(0, (crouch ? 19.8 : 24) * px, 0);
        head = new Part(headBase.add(headUp.scale(4 * px)), headRight.scale(4 * px), headUp.scale(4 * px),
                look.scale(4 * px));
        parts.add(head);
        return parts;
    }

    /** An arm or leg: 12 pixels long, hanging from its joint and swung forwards or back. */
    private Part limb(Vec3 joint, Vec3 right, Vec3 front, double swing, double half, double px) {
        Vec3 down = Y.scale(-Math.cos(swing)).add(front.scale(Math.sin(swing)));
        Vec3 depth = front.scale(Math.cos(swing)).add(Y.scale(Math.sin(swing)));
        return new Part(joint.add(down.scale(6 * px)), right.scale(half), down.scale(6 * px), depth.scale(half));
    }

    /** Electricity crawling over the skin. */
    private void arcs(List<Part> body, double time, int main, int accent, double size) {
        int frame = (int) (time / 2);
        int n = 0;
        for (Part part : body) {
            n++;
            for (int i = 0; i < 2; i++) {
                Vec3 from = skin(part, i + frame, n);
                Vec3 to = skin(part, i + frame + 5, n + 3);
                bolt(from, to, 0.09 * size, time, n * 7 + i, argb(0.95, i == 0 ? accent : main));
            }
        }
    }

    /** Ice crystals around the body and snow drifting down. */
    private void frost(List<Part> body, Vec3 feet, double time, int main, int accent, double size) {
        int n = 0;
        for (Part part : body) {
            n++;
            for (int i = 0; i < 4; i++) {
                Vec3 base = skin(part, i, n);
                Vec3 out = unit(base.subtract(part.c), Y);
                double length = (0.12 + 0.05 * Math.sin(time * 0.15 + i + n)) * size;
                streak(solid, base, base.add(out.scale(length)), unit(out.cross(Y), X), 0.07, argb(0.85, main));
                double fall = (time * 0.012 + Math.abs(noise(i, n, 3))) % 1.0;
                Vec3 flake = base.add(out.scale(0.3 * size)).add(0, 0.4 - fall * 0.8, 0);
                cube(solid, flake, 0.016 * size, time * 0.1 + i, argb(0.9 * (1 - fall), accent));
            }
        }
    }

    /** Stars on tilted orbits. */
    private void galaxy(Vec3 feet, double time, int main, int accent, double size, boolean self) {
        Vec3 center = feet.add(0, self ? 0.4 : 1.0, 0);
        for (int i = 0; i < 36; i++) {
            int lane = i % 3;
            double a = time * (0.05 + lane * 0.015) + i * 0.52;
            double r = (0.6 + lane * 0.18) * size;
            double tilt = (lane - 1) * 0.6;
            Vec3 star = center.add(Math.cos(a) * r, Math.sin(a) * r * Math.sin(tilt), Math.sin(a) * r * Math.cos(tilt));
            double twinkle = 0.6 + 0.4 * Math.sin(time * 0.4 + i);
            cube(solid, star, 0.018, a, argb(1.0, i % 4 == 0 ? accent : main));
            cube(glow, star, 0.05 * twinkle, a, argb(0.35, i % 4 == 0 ? accent : main));
        }
    }

    /** Two ribbons of water spiralling up, with bubbles. */
    private void water(Vec3 feet, double time, int main, int accent, double size, boolean self) {
        double top = self ? 0.8 : 2.0;
        for (int strand = 0; strand < 2; strand++) {
            for (int i = 0; i < 40; i++) {
                double h = i / 40.0;
                double a = time * 0.12 + h * 9 + strand * Math.PI;
                double next = a + 9 / 40.0;
                double r = (0.65 - h * 0.15) * size;
                Vec3 from = feet.add(Math.cos(a) * r, h * top, Math.sin(a) * r);
                Vec3 to = feet.add(Math.cos(next) * r, (h + 1 / 40.0) * top, Math.sin(next) * r);
                Vec3 half = Y.scale(0.07 * Math.sin(Math.PI * h) + 0.01);
                int color = argb(0.55, i % 5 == 0 ? accent : main);
                glow.add(new Quad(from.subtract(half), from.add(half), to.add(half), to.subtract(half), color, color));
            }
        }
        for (int i = 0; i < 10; i++) {
            double rise = (time * 0.02 + i / 10.0) % 1.0;
            Vec3 c = feet.add(Math.cos(i * 2.399) * 0.5, rise * top, Math.sin(i * 2.399) * 0.5);
            sphere(glow, c, 0.035 * size, argb(0.5 * (1 - rise), accent));
        }
    }

    /** A turning ring of light over the head, tilting with it. */
    private void halo(double time, int main, int accent, double size) {
        if (head == null) return;
        Vec3 up = head.y.normalize(), x = head.x.normalize(), z = head.z.normalize();
        Vec3 center = head.c.add(up.scale(0.42 + 0.02 * Math.sin(time * 0.1)));
        ring(solid, center, x, z, 0.24 * size, 0.035, argb(1.0, main));
        ring(glow, center, x, z, 0.21 * size, 0.1, argb(0.5, accent));
        for (int i = 0; i < 8; i++) {
            double a = time * 0.06 + Math.PI * i / 4;
            Vec3 dir = x.scale(Math.cos(a)).add(z.scale(Math.sin(a)));
            streak(glow, center.add(dir.scale(0.27 * size)), center.add(dir.scale(0.42 * size)), up, 0.05,
                    argb(0.8, main));
        }
    }

    /** Wings of energy that grow out of your back and flap. */
    private void wings(double time, int main, int accent, double size) {
        if (torso == null) return;
        Vec3 up = torso.y.normalize(), right = torso.x.normalize(), front = torso.z.normalize();
        Vec3 root = torso.c.add(up.scale(0.18)).subtract(front.scale(0.16));
        double flap = 0.35 + 0.3 * Math.sin(time * 0.12);
        for (int side = -1; side <= 1; side += 2) {
            Vec3 out = right.scale(side * Math.cos(flap)).subtract(front.scale(Math.sin(flap)));
            for (int i = 0; i < 7; i++) {
                double f = i / 6.0;
                Vec3 bone = root.add(out.scale((0.15 + f * 0.85) * size)).add(up.scale(Math.sin(f * 2.4) * 0.45 * size));
                Vec3 tip = bone.add(out.scale(0.25 * size)).add(up.scale(-(0.35 + 0.3 * Math.sin(f * 3.1)) * size));
                streak(glow, bone, tip, out, 0.22 * size, argb(0.65, main));
                streak(glow, bone, bone.lerp(tip, 0.55), out, 0.1 * size, argb(0.8, accent));
            }
        }
    }

    /** A thin glow wrapped right around the body. */
    private void shell(List<Part> body, int color, double alpha, double size) {
        double grow = 0.035 * size;
        for (Part part : body) {
            Vec3 x = part.x.add(part.x.normalize().scale(grow));
            Vec3 y = part.y.add(part.y.normalize().scale(grow));
            Vec3 z = part.z.add(part.z.normalize().scale(grow));
            int c = argb(alpha, color);
            box(glow, part.c.add(x), y, z, c);
            box(glow, part.c.subtract(x), y, z, c);
            box(glow, part.c.add(y), x, z, c);
            box(glow, part.c.subtract(y), x, z, c);
            box(glow, part.c.add(z), x, y, c);
            box(glow, part.c.subtract(z), x, y, c);
        }
    }

    /** A point on the skin of a body part; i and n pick which one. */
    private Vec3 skin(Part part, int i, int n) {
        double a = noise(i, n, 1), b = noise(i, n, 2);
        Vec3 face = (i % 2 == 0) ? part.z : part.x;
        Vec3 along = (i % 2 == 0) ? part.x : part.z;
        double sign = (i % 4 < 2) ? 1.08 : -1.08;
        return part.c.add(face.scale(sign)).add(along.scale(a)).add(part.y.scale(b));
    }

    /** Flames that start on the skin and lick upwards. */
    private void wisps(List<Quad> list, List<Part> body, int outer, int inner, double length, double size,
                       double time, int perPart) {
        int n = 0;
        for (Part part : body) {
            n++;
            for (int i = 0; i < perPart; i++) {
                double life = (time * 0.07 + Math.abs(noise(i, n, 3))) % 1.0;
                Vec3 base = skin(part, i, n);
                Vec3 out = unit(new Vec3(base.x - part.c.x, 0, base.z - part.c.z), X);
                base = base.add(0, life * 0.18, 0);
                Vec3 tip = base.add(out.scale(0.07 * size)).add(0, length * size * (1 - life * 0.5), 0);
                Vec3 side = unit(out.cross(Y), X);
                streak(list, base, tip, side, 0.13 * (1 - life * 0.6), argb(0.55 * (1 - life), outer));
                streak(list, base, base.lerp(tip, 0.55), side, 0.06, argb(0.7 * (1 - life), inner));
            }
        }
    }

    private void petals(List<Part> body, double time, int main, int accent, double size) {
        int n = 0;
        for (Part part : body) {
            n++;
            for (int i = 0; i < 5; i++) {
                double life = (time * 0.015 + Math.abs(noise(i, n, 3))) % 1.0;
                Vec3 base = skin(part, i, n);
                Vec3 out = unit(new Vec3(base.x - part.c.x, 0, base.z - part.c.z), X);
                Vec3 c = base.add(out.scale(life * 0.35 * size)).add(0, -life * 0.4, 0);
                Vec3 u = new Vec3(Math.cos(time * 0.2 + i), Math.sin(time * 0.15 + i), 0).scale(0.05 * size);
                Vec3 w = new Vec3(0, Math.cos(time * 0.17 + i), Math.sin(time * 0.17 + i)).scale(0.032 * size);
                int color = argb(0.9 * (1 - life), i % 3 == 0 ? accent : main);
                solid.add(new Quad(c.add(u), c.add(w), c.subtract(u), c.subtract(w), color, color));
            }
        }
    }

    /** Little blocks peeling off the body and floating up. */
    private void cubes(List<Part> body, double time, int main, int accent, double size) {
        int n = 0;
        for (Part part : body) {
            n++;
            for (int i = 0; i < 5; i++) {
                double life = (time * 0.025 + Math.abs(noise(i, n, 3))) % 1.0;
                Vec3 c = skin(part, i, n).add(0, life * 0.45 * size, 0);
                cube(solid, c, 0.035 * size * (1 - life) + 0.008, time * 0.1 + i, argb(0.9, i % 3 == 0 ? accent : main));
            }
        }
    }

    /** A Minecraft-style block, turned around its upright axis. */
    private void cube(List<Quad> list, Vec3 c, double half, double turn, int color) {
        Vec3 x = new Vec3(Math.cos(turn) * half, 0, Math.sin(turn) * half);
        Vec3 z = new Vec3(-Math.sin(turn) * half, 0, Math.cos(turn) * half);
        Vec3 y = new Vec3(0, half, 0);
        face(list, c.add(x), y, z, color);
        face(list, c.subtract(x), y, z, color);
        face(list, c.add(y), x, z, color);
        face(list, c.subtract(y), x, z, color);
        face(list, c.add(z), x, y, color);
        face(list, c.subtract(z), x, y, color);
    }

    private void face(List<Quad> list, Vec3 c, Vec3 u, Vec3 v, int color) {
        box(list, c, u, v, color);
    }

    /** A ball built out of small blocks: only the outside faces are drawn. */
    private void voxelBall(List<Quad> list, Vec3 c, double radius, int color) {
        int n = 3;
        double step = radius / (n + 0.5), half = step / 2;
        int[][] sides = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (int x = -n; x <= n; x++) {
            for (int y = -n; y <= n; y++) {
                for (int z = -n; z <= n; z++) {
                    if (!inside(x, y, z, n)) continue;
                    for (int[] d : sides) {
                        if (inside(x + d[0], y + d[1], z + d[2], n)) continue;
                        Vec3 center = c.add((x + d[0] * 0.5) * step, (y + d[1] * 0.5) * step, (z + d[2] * 0.5) * step);
                        Vec3 u = d[0] != 0 ? Y : X;
                        Vec3 v = d[2] != 0 ? Y : Z;
                        box(list, center, u.scale(half), v.scale(half), color);
                    }
                }
            }
        }
    }

    private static boolean inside(int x, int y, int z, int n) {
        return x * x + y * y + z * z <= (n + 0.3) * (n + 0.3);
    }

    /** Loose blocks circling an ability. */
    private void debris(Vec3 c, double radius, double time, int color) {
        for (int i = 0; i < 14; i++) {
            Vec3 dir = unit(new Vec3(noise(i, 4, 1), noise(i, 4, 2), noise(i, 4, 3)), Y);
            double a = time * 0.2 + i;
            Vec3 turned = new Vec3(dir.x * Math.cos(a) - dir.z * Math.sin(a), dir.y,
                    dir.x * Math.sin(a) + dir.z * Math.cos(a));
            cube(solid, c.add(turned.scale(radius)), radius * 0.07, a, color);
        }
    }

    private void sparks(Vec3 feet, int color, double time, boolean self) {
        if (self) return;
        int frame = (int) (time / 4);
        for (int i = 0; i < 3; i++) {
            if (noise(i, frame, 3) < 0.1) continue;
            Vec3 from = feet.add(noise(i, frame, 0) * 0.6, 0.4 + Math.abs(noise(i, frame, 1)) * 1.4,
                    noise(i, frame, 2) * 0.6);
            bolt(from, from.add(noise(i, frame, 4) * 0.4, 0.5, noise(i, frame, 5) * 0.4), 0.18, time, i,
                    argb(0.9, color));
        }
    }

    private void cursed(Player p, Vec3 feet, float partial, double time, int main, int accent) {
        int side = -1;
        for (Vec3 hand : hands) {
            sphere(solid, hand, 0.15 + 0.02 * Math.sin(time * 0.9), argb(0.35, main));
            sphere(glow, hand, 0.22 + 0.03 * Math.sin(time * 0.7 + side), argb(0.18, main));
            for (int i = 0; i < 7; i++) {
                double angle = Math.PI * 2 * i / 7;
                Vec3 out = new Vec3(Math.cos(angle), 0, Math.sin(angle));
                Vec3 base = hand.add(out.scale(0.15));
                Vec3 tip = hand.add(out.scale(0.08)).add(0, 0.35 + 0.2 * Math.sin(time * 0.8 + i * 2 + side), 0);
                streak(glow, base, tip, new Vec3(-out.z, 0, out.x), 0.14, argb(0.6, main));
            }
            bolt(hand.add(0, -0.18, 0), hand.add(0, 0.3, 0), 0.22, time, side + 20, argb(0.9, accent));
            side += 2;
        }
    }

    // ---------- eyes ----------

    private void eyes(Player p, String settings, float partial, double time) {
        String[] parts = settings.split(",");
        double height = Double.parseDouble(parts[0]);
        double spacing = Double.parseDouble(parts[1]);
        float pitch = p.getViewXRot(partial);
        float yaw = p.getViewYRot(partial);
        Vec3 look = Vec3.directionFromRotation(pitch, yaw);
        Vec3 right = Vec3.directionFromRotation(0, yaw + 90);
        Vec3 up = Vec3.directionFromRotation(pitch - 90, yaw);
        Vec3 head = p.getEyePosition(partial).add(0, -0.22, 0).add(up.scale(0.234));
        Vec3 face = head.add(up.scale(height)).add(look.scale(0.272));
        double pulse = 0.85 + 0.15 * Math.sin(time * 0.15);
        for (int side = -1; side <= 1; side += 2) {
            Vec3 eye = face.add(right.scale(side * spacing));
            box(solid, eye, right.scale(0.056), up.scale(0.029), argb(1.0, 0x35D5FF));
            box(solid, eye.add(look.scale(0.002)), right.scale(0.022), up.scale(0.02), argb(1.0, 0xE8FFFF));
            box(glow, eye.add(look.scale(0.004)), right.scale(0.095), up.scale(0.055), argb(0.4 * pulse, 0x1890FF));
            box(glow, eye.add(look.scale(0.006)), right.scale(0.15), up.scale(0.022), argb(0.3 * pulse, 0x40C0FF));
        }
    }

    private void box(List<Quad> list, Vec3 c, Vec3 u, Vec3 v, int color) {
        list.add(new Quad(c.subtract(u).subtract(v), c.add(u).subtract(v), c.add(u).add(v), c.subtract(u).add(v),
                color, color));
    }

    // ---------- abilities ----------

    private void spell(String[] s, float partial, double time) {
        if (s.length < 9) return;
        String kind = s[0];
        Vec3 velocity = new Vec3(Double.parseDouble(s[4]), Double.parseDouble(s[5]), Double.parseDouble(s[6]));
        Vec3 at = new Vec3(Double.parseDouble(s[1]), Double.parseDouble(s[2]), Double.parseDouble(s[3]));
        double age = Integer.parseInt(s[7]) + partial;
        double life = Math.max(1, Integer.parseInt(s[8]));
        Vec3 forward = unit(velocity, Z);
        Vec3 u = unit(forward.cross(Y), X);
        Vec3 v = u.cross(forward);
        if (!kind.equals("PULL") && !kind.startsWith("BURST")) at = at.add(velocity.scale(partial));

        switch (kind) {
            case "RED", "MAX_RED" -> {
                double r = kind.equals("RED") ? 0.28 : 0.7;
                voxelBall(solid, at, r * 0.45, argb(1.0, 0xFFE8E0));
                voxelBall(solid, at, r * 0.75, argb(0.6, 0xFF1818));
                voxelBall(glow, at, r * (1.15 + 0.1 * Math.sin(time * 1.5)), argb(0.25, 0xFF0808));
                ring(glow, at, u, v, r * 1.4, r * 0.35, argb(0.7, 0xFF3030));
                ring(glow, at.subtract(forward.scale(r * 2)), u, v, r * 1.9, r * 0.2, argb(0.4, 0xFF2020));
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI * 2 * i / 8 + time * 0.4;
                    Vec3 off = u.scale(Math.cos(a) * r * 0.8).add(v.scale(Math.sin(a) * r * 0.8));
                    streak(glow, at.add(off), at.add(off).subtract(forward.scale(r * 6)), unit(off, u), r * 0.25,
                            argb(0.7, 0xFF2418));
                }
                debris(at, r * 1.7, time, argb(0.9, 0xFF2418));
                if (kind.equals("MAX_RED")) crackle(at, r * 2.2, time, 0xFF8070);
            }
            case "BLUE_ORB" -> {
                voxelBall(solid, at, 0.35, argb(1.0, 0x0A1670));
                voxelBall(solid, at, 0.65, argb(0.45, 0x1848FF));
                voxelBall(glow, at, 1.0 + 0.08 * Math.sin(time), argb(0.22, 0x2070FF));
                orbit(at, 1.25, time * 0.25, 0x60B0FF);
                debris(at, 1.8 - (time * 0.04 % 1.0), time, argb(0.95, 0x2868FF));
                // Lines being sucked into the middle.
                for (int i = 0; i < 28; i++) {
                    double in = (time * 0.07 + i / 28.0) % 1.0;
                    Vec3 dir = unit(new Vec3(noise(i, 2, 1), noise(i, 2, 2), noise(i, 2, 3)), Y);
                    Vec3 outer = at.add(dir.scale(3.4 * (1 - in) + 0.7));
                    streak(glow, outer, at.add(dir.scale(Math.max(0.5, 2.4 * (1 - in)))), unit(dir.cross(Y), X), 0.09,
                            argb(0.75 * in, 0x50A8FF));
                }
            }
            case "PURPLE" -> {
                double r = 1.5 * Math.min(1, age / 5);
                voxelBall(solid, at, r * 0.5, argb(1.0, 0xF4E4FF));
                voxelBall(solid, at, r * 0.9, argb(0.6, 0x8A22E8));
                voxelBall(glow, at, r * (1.25 + 0.08 * Math.sin(time * 2)), argb(0.25, 0xA030FF));
                voxelBall(glow, at, r * 1.7, argb(0.08, 0x6010C0));
                orbit(at, r * 1.6, time * 0.35, 0xD090FF);
                crackle(at, r * 2.4, time, 0xE8C8FF);
                debris(at, r * 1.9, time, argb(0.95, 0xB060FF));
                for (int i = 1; i <= 4; i++) {
                    ring(glow, at.subtract(forward.scale(i * 1.4)), u, v, r * (1 - i * 0.12), 0.25,
                            argb(0.5 - i * 0.1, 0x9B30FF));
                }
            }
            case "PULL" -> {
                double t = age / life;
                for (int i = 0; i < 5; i++) {
                    double back = (1 - (t + i / 5.0) % 1.0);
                    ring(glow, at.add(forward.scale(1.5 + back * 13)), u, v, 0.4 + back * 2.6, 0.12 + back * 0.15,
                            argb(0.8 * (1 - t), 0x3080FF));
                }
                for (int i = 0; i < 16; i++) {
                    double a = Math.PI * 2 * i / 16;
                    Vec3 off = u.scale(Math.cos(a)).add(v.scale(Math.sin(a)));
                    streak(glow, at.add(forward.scale(14)).add(off.scale(3)), at.add(forward.scale(2)).add(off.scale(0.4)),
                            unit(off.cross(forward), u), 0.14, argb(0.7 * (1 - t), 0x60B8FF));
                }
            }
            case "BURST_RED", "BURST_MAX" -> {
                double t = Math.min(1, age / life);
                double r = (kind.equals("BURST_MAX") ? 5.0 : 2.5) * Math.sqrt(t);
                voxelBall(glow, at, r * 0.6, argb(0.5 * (1 - t), 0xFFA080));
                voxelBall(glow, at, r, argb(0.2 * (1 - t), 0xFF1808));
                ring(glow, at, u, v, r, 0.5, argb(0.9 * (1 - t), 0xFF3828));
                debris(at, Math.max(0.2, r), time, argb(1 - t, 0xFF5030));
                ring(glow, at, X, Z, r * 1.2, 0.3, argb(0.7 * (1 - t), 0xFFC0B0));
            }
            default -> { }
        }
    }

    private void orbit(Vec3 c, double r, double spin, int rgb) {
        for (int i = 0; i < 3; i++) {
            double a = spin + i * Math.PI / 3;
            Vec3 u = new Vec3(Math.cos(a), 0, Math.sin(a));
            Vec3 v = unit(new Vec3(-Math.sin(a) * 0.6, i - 1 + 0.4, Math.cos(a) * 0.6), Y);
            ring(glow, c, u, v, r, 0.07, argb(0.85, rgb));
        }
    }

    private void crackle(Vec3 c, double r, double time, int rgb) {
        int frame = (int) (time / 2);
        for (int i = 0; i < 5; i++) {
            Vec3 dir = unit(new Vec3(noise(i, frame, 11), noise(i, frame, 12), noise(i, frame, 13)), Y);
            bolt(c.add(dir.scale(r * 0.4)), c.add(dir.scale(r)), r * 0.2, time, i + 40, argb(0.95, rgb));
        }
    }
}
