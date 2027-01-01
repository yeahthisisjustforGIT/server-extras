package com.extras;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.entity.player.Player;

import java.util.Objects;

/** What each player's game needs to know in order to draw effects. */
public class Fx {
    public static final AttachmentType<String> AURA = text("aura");
    public static final AttachmentType<String> EYES = text("eyes");
    public static final AttachmentType<String> SPELLS = text("spells");

    private static AttachmentType<String> text(String name) {
        return AttachmentRegistry.create(Extras.id(name),
                builder -> builder.syncWith(ByteBufCodecs.STRING_UTF8, AttachmentSyncPredicate.all()));
    }

    public static void register() {
    }

    public static void set(Player player, AttachmentType<String> type, String value) {
        if (!Objects.equals(player.getAttached(type), value)) player.setAttached(type, value);
    }
}
