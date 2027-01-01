package com.extras;

import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;

public class Extras implements ModInitializer {
    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("extras", path);
    }

    @Override
    public void onInitialize() {
        Config.load();
        Fx.register();
        ChunkLoaderBlock.register();
        QoL.register();
        Farm.register();
        Aura.register();
        Tuning.register();
    }
}
