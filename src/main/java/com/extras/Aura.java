package com.extras;

import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Map;

/** /aura: every player picks a style and then tunes it. Saved as style,color,color2,size,speed,sparks,ring. */
public class Aura {
    private static final List<String> STYLES =
            List.of("off", "saiyan", "kaioken", "blue", "cursed", "shadow", "sakura", "cubes",
                    "lightning", "frost", "galaxy", "water", "halo", "wings");
    private static final Map<String, String> COLORS = Map.ofEntries(
            Map.entry("red", "E0201A"), Map.entry("orange", "FF7A10"), Map.entry("gold", "FFC400"),
            Map.entry("green", "20D050"), Map.entry("aqua", "20E0D0"), Map.entry("blue", "1560FF"),
            Map.entry("purple", "9B30FF"), Map.entry("pink", "FF8FBC"), Map.entry("white", "F4F8FF"),
            Map.entry("black", "12001C"), Map.entry("default", "-"));

    private static String[] settings(ServerPlayer player) {
        String[] result = {"off", "-", "-", "1", "1", "on", "on"};
        String[] saved = Config.data.auras.getOrDefault(player.getUUID().toString(), "off").split(",");
        System.arraycopy(saved, 0, result, 0, Math.min(saved.length, result.length));
        return result;
    }

    private static int change(ServerPlayer player, int index, String value) {
        String[] s = settings(player);
        s[index] = value;
        Config.data.auras.put(player.getUUID().toString(), String.join(",", s));
        Config.save();
        player.sendOverlayMessage(Component.literal("Aura updated"));
        return 1;
    }

    private static int color(ServerPlayer player, int index, String input) {
        String hex = COLORS.getOrDefault(input.toLowerCase(), input.toUpperCase());
        if (!hex.equals("-") && !hex.matches("[0-9A-F]{6}")) {
            player.sendSystemMessage(Component.literal("Use a color name or 6 hex digits, like FF00AA"));
            return 0;
        }
        return change(player, index, hex);
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> {
            var root = Commands.literal("aura");

            for (int i = 1; i <= 2; i++) {
                int index = i;
                root.then(Commands.literal(i == 1 ? "color" : "color2")
                        .then(Commands.argument("value", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(COLORS.keySet(), b))
                                .executes(c -> color(c.getSource().getPlayerOrException(), index,
                                        StringArgumentType.getString(c, "value")))));
            }
            for (int i = 3; i <= 4; i++) {
                int index = i;
                root.then(Commands.literal(i == 3 ? "size" : "speed")
                        .then(Commands.argument("value", FloatArgumentType.floatArg(0.5f, 2.0f))
                                .executes(c -> change(c.getSource().getPlayerOrException(), index,
                                        Float.toString(FloatArgumentType.getFloat(c, "value"))))));
            }
            for (int i = 5; i <= 6; i++) {
                int index = i;
                root.then(Commands.literal(i == 5 ? "sparks" : "ring")
                        .then(Commands.literal("on")
                                .executes(c -> change(c.getSource().getPlayerOrException(), index, "on")))
                        .then(Commands.literal("off")
                                .executes(c -> change(c.getSource().getPlayerOrException(), index, "off"))));
            }
            root.then(Commands.literal("reset").executes(c -> {
                ServerPlayer player = c.getSource().getPlayerOrException();
                Config.data.auras.put(player.getUUID().toString(), settings(player)[0]);
                Config.save();
                return 1;
            }));
            root.then(Commands.argument("style", StringArgumentType.word())
                    .suggests((c, b) -> SharedSuggestionProvider.suggest(STYLES, b))
                    .executes(c -> {
                        ServerPlayer player = c.getSource().getPlayerOrException();
                        String style = StringArgumentType.getString(c, "style");
                        if (!STYLES.contains(style)) {
                            player.sendSystemMessage(Component.literal("Styles: " + String.join(", ", STYLES)));
                            return 0;
                        }
                        return change(player, 0, style);
                    }));
            dispatcher.register(root);
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                Fx.set(player, Fx.AURA, String.join(",", settings(player)));
            }
        });
    }
}
