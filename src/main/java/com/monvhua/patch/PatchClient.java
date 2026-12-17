package com.monvhua.patch;

import org.slf4j.LoggerFactory;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;

public final class PatchClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        var fabric = FabricLoader.getInstance();
        // Keep the previous startup-only behavior in installations without Fabric API.
        if (fabric.isModLoaded("fabric-command-api-v2") && fabric.isModLoaded("fabric-key-binding-api-v1")
                && fabric.isModLoaded("fabric-lifecycle-events-v1")) {
            new PatchCommands(PatchSwitches.current()).register();
        } else {
            LoggerFactory.getLogger("Monvhua Patch Loader").warn("Install Fabric API for /mpatch and key bindings");
        }
    }
}
