package com.extras;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/** /aura <style> for every player. */
public class Aura {
    private static final List<String> STYLES =
            List.of("off", "saiyan", "kaioken", "blue", "cursed", "shadow", "sakura");

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) ->
                dispatcher.register(Commands.literal("aura")
                        .then(Commands.argument("style", StringArgumentType.word())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(STYLES, builder))
                                .executes(context -> {
                                    ServerPlayer player = context.getSource().getPlayerOrException();
                                    String style = StringArgumentType.getString(context, "style");
                                    if (!STYLES.contains(style)) {
                                        player.sendSystemMessage(Component.literal("Styles: " + String.join(", ", STYLES)));
                                        return 0;
                                    }
                                    Config.data.auras.put(player.getUUID().toString(), style);
                                    Config.save();
                                    player.sendOverlayMessage(Component.literal("Aura: " + style));
                                    return 1;
                                }))));

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 3 != 0) return;
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (player.isSpectator() || player.isInvisible()) continue;
                String style = Config.data.auras.getOrDefault(player.getUUID().toString(), "off");
                draw((ServerLevel) player.level(), player, style, server.getTickCount());
            }
        });
    }

    private static void draw(ServerLevel level, ServerPlayer player, String style, int tick) {
        switch (style) {
            case "saiyan" -> flames(level, player, new DustParticleOptions(0xFFD21F, 1.3f), tick);
            case "kaioken" -> flames(level, player, new DustParticleOptions(0xE8201A, 1.3f), tick);
            case "blue" -> flames(level, player, ParticleTypes.SOUL_FIRE_FLAME, tick);
            case "shadow" -> flames(level, player, ParticleTypes.SMOKE, tick);
            case "sakura" -> flames(level, player, new DustParticleOptions(0xFF9EC4, 0.8f), tick);
            case "cursed" -> fists(level, player, new DustParticleOptions(0x35C8FF, 0.9f));
            default -> { }
        }
    }

    private static void flames(ServerLevel level, ServerPlayer player, ParticleOptions particle, int tick) {
        for (int i = 0; i < 5; i++) {
            double angle = tick * 0.35 + i * Math.PI * 2 / 5;
            double height = ((tick + i * 7) % 30) / 15.0;
            level.sendParticles(particle,
                    player.getX() + Math.cos(angle) * 0.6, player.getY() + height, player.getZ() + Math.sin(angle) * 0.6,
                    1, 0.03, 0.15, 0.03, 0.01);
        }
    }

    private static void fists(ServerLevel level, ServerPlayer player, ParticleOptions particle) {
        double yaw = Math.toRadians(player.yBodyRot);
        for (int side = -1; side <= 1; side += 2) {
            double x = player.getX() + Math.cos(yaw) * 0.38 * side;
            double z = player.getZ() + Math.sin(yaw) * 0.38 * side;
            level.sendParticles(particle, x, player.getY() + 0.75, z, 4, 0.08, 0.1, 0.08, 0.0);
        }
    }
}
