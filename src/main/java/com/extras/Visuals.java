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
        viewer = context.levelState().cameraRenderState.pos;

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

    // ---------- auras: pixel art, like Minecraft's own particles ----------

    private static final String[][] FLAME = {
            {"..X..", "..XX.", ".XoX.", ".XooX", "XoooX", ".XXX."},
            {".X.", ".X.", "XoX", "XoX", ".X."},
            {"X", "o"}};
    private static final String[] SPARK = {".X.", "XoX", ".X."};
    private static final String[] BOLT = {"..Xo", ".Xo.", "XooX", "..oX", ".oX.", "oX.."};
    private static final String[][] PETAL = {{".XX", "XoX", "X.."}, {"XX.", "XoX", "..X"}};
    private static final String[][] FLAKE = {{"X.X", ".o.", "X.X"}, {".X.", "XoX", ".X."}};
    private static final String[][] STAR = {{"..X..", "..X..", "XXoXX", "..X..", "..X.."}, {".X.", "XoX", ".X."}};
    private static final String[] DROP = {".X.", ".X.", "XoX", "XXX", ".X."};
    private static final String[][] SMOKE = {{".XX.", "XXoX", "XoXX", ".XX."}, {".X.", "XoX", ".X."}, {"X"}};
    private static final String[] WING = {
            "........XXX.", "......XXooX.", "....XXooooX.", "..XXoooooXX.", "XXooooooXX..",
            "XooXoooXoX..", "XoX.XoX.XX..", "XX..XX..X...", "X...X......."};

    private Vec3 viewer = Vec3.ZERO;

    /** A flat pixel-art picture that always faces the camera. X is the main colour, o the accent. */
    private void sprite(Vec3 c, String[] art, double px, int main, int accent, double alpha) {
        Vec3 forward = unit(c.subtract(viewer), Z);
        Vec3 right = unit(forward.cross(Y), X);
        picture(c, right, right.cross(forward), art, px, main, accent, alpha);
    }

    private void picture(Vec3 c, Vec3 right, Vec3 up, String[] art, double px, int main, int accent, double alpha) {
        int width = art[0].length(), height = art.length;
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                char pixel = art[row].charAt(col);
                if (pixel == '.') continue;
                Vec3 at = c.add(right.scale((col + 0.5 - width / 2.0) * px)).add(up.scale((height / 2.0 - row - 0.5) * px));
                box(solid, at, right.scale(px / 2), up.scale(px / 2), argb(alpha, pixel == 'o' ? accent : main));
            }
        }
    }

    private void aura(Player p, String settings, float partial, double time, boolean self) {
        String[] s = settings.split(",");
        if (s.length < 7 || s[0].equals("off")) return;
        String style = s[0];
        int[] base = switch (style) {
            case "saiyan" -> new int[]{0xFFB000, 0xFFF6B0};
            case "kaioken" -> new int[]{0xD0100A, 0xFF8A50};
            case "blue" -> new int[]{0x1560FF, 0x90E0FF};
            case "cursed" -> new int[]{0x1890FF, 0xC8F4FF};
            case "shadow" -> new int[]{0x180824, 0x7A20C0};
            case "sakura" -> new int[]{0xFF8FBC, 0xFFE0EC};
            case "lightning" -> new int[]{0x50A0FF, 0xF0FAFF};
            case "frost" -> new int[]{0x90D8FF, 0xFFFFFF};
            case "galaxy" -> new int[]{0x8A50F0, 0xFFE8A0};
            case "water" -> new int[]{0x1880E0, 0xA0F0FF};
            case "halo" -> new int[]{0xFFD020, 0xFFF8B0};
            case "wings" -> new int[]{0xC01818, 0xFF8030};
            default -> new int[]{0x9B30FF, 0xF4E4FF};
        };
        int main = pick(s[1], base[0]);
        int accent = pick(s[2], base[1]);
        double size = Double.parseDouble(s[3]);
        if (self) size = Math.min(1, size);
        double t = time * Double.parseDouble(s[4]);
        Vec3 feet = p.getPosition(partial);
        List<Part> body = body(p, partial, self);
        // Particles trail behind when you move.
        Vec3 drag = new Vec3(p.getX() - p.xo, p.getY() - p.yo, p.getZ() - p.zo).scale(-2.0);
        if (drag.length() > 1.0) drag = drag.normalize();
        double top = self ? 0.7 : 2.1;

        glint(body, main, 0.05);
        switch (style) {
            case "saiyan", "kaioken", "blue" -> {
                double height = style.equals("kaioken") ? top * 1.15 : top;
                rising(feet, drag, FLAME, 22, 0.6, height, 0.04, t * 1.4, main, accent, size);
                clinging(body, FLAME, 3, 0.25, 0.022, t * 1.6, main, accent, size);
            }
            case "cursed" -> {
                for (Vec3 hand : hands) {
                    rising(hand.add(0, -0.15, 0), drag, FLAME, 9, 0.14, 0.55, 0.026, t * 1.8, main, accent, size);
                }
                clinging(body, FLAME, 1, 0.2, 0.018, t, main, accent, size);
            }
            case "shadow" -> {
                rising(feet, drag, SMOKE, 22, 0.55, top * 0.8, 0.05, t * 0.7, main, accent, size);
                rising(feet, drag, new String[][]{SPARK}, 6, 0.5, top, 0.025, t * 0.5, accent, main, size);
            }
            case "sakura" -> falling(feet, drag, PETAL, 24, top, 0.032, t, main, accent, size);
            case "frost" -> {
                falling(feet, drag, FLAKE, 26, top, 0.028, t * 0.8, main, accent, size);
                clinging(body, FLAKE, 2, 0.08, 0.02, t * 0.5, main, accent, size);
            }
            case "galaxy" -> {
                for (int i = 0; i < 18; i++) {
                    double a = t * (0.04 + (i % 3) * 0.012) + i * 1.05;
                    double r = (0.65 + (i % 3) * 0.2) * size;
                    Vec3 star = feet.add(Math.cos(a) * r, (self ? 0.4 : 1.0) + Math.sin(a + i % 3) * 0.35, Math.sin(a) * r);
                    sprite(star, STAR[(int) ((t * 0.15 + i) % 2)], 0.022 * size, i % 3 == 0 ? accent : main, accent, 1);
                }
            }
            case "water" -> {
                for (int i = 0; i < 28; i++) {
                    double h = (t * 0.018 + i / 28.0) % 1.0;
                    double a = t * 0.1 + h * 8 + (i % 2) * Math.PI;
                    double r = (0.65 - h * 0.15) * size;
                    sprite(feet.add(Math.cos(a) * r, h * top, Math.sin(a) * r), DROP, 0.025 * size, main, accent,
                            Math.min(1, (1 - h) * 2));
                }
            }
            case "lightning" -> {
                int frame = (int) (t / 2);
                for (int i = 0; i < 9; i++) {
                    if (noise(i, frame, 5) < -0.2) continue;
                    Vec3 at = feet.add(noise(i, frame, 0) * 0.6 * size, Math.abs(noise(i, frame, 1)) * top,
                            noise(i, frame, 2) * 0.6 * size);
                    sprite(at, BOLT, (0.028 + 0.012 * Math.abs(noise(i, frame, 3))) * size, main, accent, 1);
                }
            }
            case "cubes" -> {
                for (int i = 0; i < 18; i++) {
                    double rise = (t * 0.015 + i / 18.0) % 1.0;
                    double a = t * 0.06 + i * 2.399;
                    cube(solid, feet.add(Math.cos(a) * 0.7 * size, rise * top, Math.sin(a) * 0.7 * size).add(drag.scale(rise)),
                            (0.06 * (1 - rise) + 0.02) * size, t * 0.1 + i, argb(1, i % 3 == 0 ? accent : main));
                }
            }
            case "halo" -> {
                if (head != null) {
                    Vec3 up = head.y.normalize(), x = head.x.normalize(), z = head.z.normalize();
                    Vec3 center = head.c.add(up.scale(0.4 + 0.025 * Math.sin(t * 0.1)));
                    for (int i = 0; i < 16; i++) {
                        double a = t * 0.04 + i * Math.PI / 8;
                        cube(solid, center.add(x.scale(Math.cos(a) * 0.23 * size)).add(z.scale(Math.sin(a) * 0.23 * size)),
                                0.03 * size, 0, argb(1, i % 4 == 0 ? accent : main));
                    }
                    rising(center.add(0, -0.05, 0), drag, new String[][]{SPARK}, 5, 0.3, 0.3, 0.018, t * 0.6, accent, main, size);
                }
            }
            case "wings" -> {
                if (torso != null) {
                    Vec3 up = torso.y.normalize(), right = torso.x.normalize(), front = torso.z.normalize();
                    Vec3 root = torso.c.add(up.scale(0.15)).subtract(front.scale(0.15));
                    double flap = 0.45 + 0.3 * Math.sin(t * 0.12);
                    double px = 0.075 * size;
                    for (int side = -1; side <= 1; side += 2) {
                        Vec3 out = right.scale(side * Math.cos(flap)).subtract(front.scale(Math.sin(flap)));
                        picture(root.add(out.scale(6 * px)), out, up, WING, px, main, accent, 1);
                    }
                }
            }
            default -> { }
        }

        if (s[6].equals("on")) {
            for (int i = 0; i < 24; i++) {
                double a = i * Math.PI / 12 + t * 0.03;
                double r = (0.8 + 0.07 * Math.sin(t * 0.3 + i)) * size;
                box(solid, feet.add(Math.cos(a) * r, 0.02, Math.sin(a) * r), X.scale(0.035), Z.scale(0.035),
                        argb(0.9, i % 3 == 0 ? accent : main));
            }
        }
        if (s[5].equals("on")) {
            int frame = (int) (t / 3);
            for (int i = 0; i < 4; i++) {
                if (noise(i, frame, 9) < 0) continue;
                Vec3 at = feet.add(noise(i, frame, 6) * 0.7, Math.abs(noise(i, frame, 7)) * top, noise(i, frame, 8) * 0.7);
                sprite(at, SPARK, 0.022, accent, 0xFFFFFF, 1);
            }
        }
    }

    /** Particles that float up around a spot, shrinking as they go. */
    private void rising(Vec3 base, Vec3 drag, String[][] frames, int count, double radius, double height, double px,
                        double time, int main, int accent, double size) {
        for (int i = 0; i < count; i++) {
            double life = (time * 0.03 + Math.abs(noise(i, count, 4))) % 1.0;
            double a = i * 2.399 + time * 0.02;
            double r = radius * size * (1 - life * 0.45);
            Vec3 at = base.add(Math.cos(a) * r, life * height * size, Math.sin(a) * r).add(drag.scale(life));
            sprite(at, frames[(int) (life * frames.length)], px * size, main, accent, Math.min(1, (1 - life) * 2.5));
        }
    }

    /** Particles that drift down around you. */
    private void falling(Vec3 feet, Vec3 drag, String[][] frames, int count, double height, double px, double time,
                         int main, int accent, double size) {
        for (int i = 0; i < count; i++) {
            double life = (time * 0.012 + i / (double) count) % 1.0;
            double a = i * 2.399 + time * 0.035;
            double r = (0.55 + 0.35 * Math.abs(noise(i, 1, 1))) * size;
            Vec3 at = feet.add(Math.cos(a) * r, (1 - life) * height, Math.sin(a) * r).add(drag.scale(life));
            sprite(at, frames[(int) ((time * 0.12 + i) % frames.length)], px * size, main, accent,
                    Math.min(1, (1 - life) * 4));
        }
    }

    /** Small particles that start on the skin, so they move with the model. */
    private void clinging(List<Part> body, String[][] frames, int perPart, double lift, double px, double time,
                          int main, int accent, double size) {
        int n = 0;
        for (Part part : body) {
            n++;
            for (int i = 0; i < perPart; i++) {
                double life = (time * 0.05 + Math.abs(noise(i, n, 3))) % 1.0;
                Vec3 at = skin(part, i + (int) (time / 20), n).add(0, life * lift, 0);
                sprite(at, frames[(int) (life * frames.length)], px * size, main, accent, 1 - life);
            }
        }
    }

    /** A faint tint on the model itself, like an enchantment. */
    private void glint(List<Part> body, int color, double alpha) {
        for (Part part : body) {
            Vec3 x = part.x.scale(1.08), y = part.y.scale(1.04), z = part.z.scale(1.08);
            int c = argb(alpha, color);
            box(glow, part.c.add(x), y, z, c);
            box(glow, part.c.subtract(x), y, z, c);
            box(glow, part.c.add(y), x, z, c);
            box(glow, part.c.subtract(y), x, z, c);
            box(glow, part.c.add(z), x, y, c);
            box(glow, part.c.subtract(z), x, y, c);
        }
    }

    /** One box of the player model: centre plus its three half-size axes. */
    private record Part(Vec3 c, Vec3 x, Vec3 y, Vec3 z) { }

    private Part torso, head;
    private final List<Vec3> hands = new ArrayList<>();

    private static int pick(String hex, int fallback) {
        return hex.equals("-") ? fallback : Integer.parseInt(hex, 16);
    }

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

    /** A point on the skin of a body part; i and n pick which one. */
    private Vec3 skin(Part part, int i, int n) {
        double a = noise(i, n, 1), b = noise(i, n, 2);
        Vec3 face = (i % 2 == 0) ? part.z : part.x;
        Vec3 along = (i % 2 == 0) ? part.x : part.z;
        double sign = (i % 4 < 2) ? 1.08 : -1.08;
        return part.c.add(face.scale(sign)).add(along.scale(a)).add(part.y.scale(b));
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

    // ---------- eyes ----------

    /** Settings: gap between the eyes, row from the top, width, height (all in skin pixels), outer layer. */
    private void eyes(Player p, String settings, float partial, double time) {
        String[] s = settings.split(",");
        if (s.length < 5) return;
        int gap = Integer.parseInt(s[0]), row = Integer.parseInt(s[1]);
        int width = Integer.parseInt(s[2]), height = Integer.parseInt(s[3]);
        boolean outer = s[4].equals("1");
        float pitch = p.getViewXRot(partial);
        float yaw = p.getViewYRot(partial);
        Vec3 look = Vec3.directionFromRotation(pitch, yaw);
        Vec3 right = Vec3.directionFromRotation(0, yaw + 90);
        Vec3 up = Vec3.directionFromRotation(pitch - 90, yaw);

        double px = 0.9375 / 16;
        Vec3 feet = p.getPosition(partial);
        Vec3 neck = p.getPose() == Pose.CROUCHING ? feet.add(0, 19.8 * px - 0.125, 0)
                : p.getPose() == Pose.STANDING ? feet.add(0, 24 * px, 0)
                : p.getEyePosition(partial).add(0, -0.22, 0);
        Vec3 center = neck.add(up.scale(4 * px));

        // The outer skin layer sits a little further out and its pixels are a little bigger.
        double pixel = outer ? px * 9 / 8 : px;
        double depth = (outer ? 4.5 * px : 4 * px) + 0.002;
        for (int side = -1; side <= 1; side += 2) {
            Vec3 eye = center.add(look.scale(depth))
                    .add(right.scale(side * (gap / 2.0 + width / 2.0) * pixel))
                    .add(up.scale((4 - row - height / 2.0) * pixel));
            Vec3 w = right.scale(width * pixel / 2), h = up.scale(height * pixel / 2);
            box(solid, eye, w, h, argb(1.0, 0x30D0FF));
            box(glow, eye.add(look.scale(0.001)), w, h, argb(0.45, 0x2080FF));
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
