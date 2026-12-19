package com.monvhua.patch;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;

public final class PatchMixinPlugin implements IMixinConfigPlugin {
    private static final Logger LOG = LoggerFactory.getLogger("Monvhua Patch Loader");
    private static final String MOD_ID = "monvhua_patch_loader";

    private PatchRegistry patches = PatchRegistry.empty();

    @Override
    public void onLoad(String mixinPackage) {
        var fabric = FabricLoader.getInstance();
        if (!PatchArchive.MIXIN_PACKAGE.equals(mixinPackage)) {
            return;
        }

        var directory = fabric.getModContainer(MOD_ID).flatMap(mod -> mod.findPath("patch"))
                .filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS));
        if (directory.isEmpty()) {
            return;
        }

        var launcher = FabricLauncherBase.getLauncher();
        var loader = launcher.getTargetClassLoader();
        var cache = fabric.getGameDir().resolve(".fabric").resolve("monvhua-patch-loader");
        PatchSwitches.initialize(fabric.getConfigDir().resolve("monvhua-patch-loader.json"));
        patches = PatchRegistry.load(directory.get(), fabric::isModLoaded,
                target -> loader.getResource(target.replace('.', '/') + ".class") != null, archive -> {
                    var mounted = archive.materialize(cache);
                    // Knot must be able to read marker bytes and link helpers referenced by the game classes.
                    launcher.addToClassPath(mounted, archive.metadata().packages().toArray(String[]::new));
                    LOG.atLevel(ClassPatch.detailLevel()).log("Mounted patch {} from {}", archive.metadata().id(),
                            mounted);
                    return loader;
                }, PatchSwitches.current(), fabric.getEnvironmentType() == EnvType.CLIENT ? "client" : "server");
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public List<String> getMixins() {
        var prefixLength = PatchArchive.MIXIN_PACKAGE.length() + 1;
        return patches.mixins().stream().map(mixin -> mixin.substring(prefixLength)).toList();
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return patches.matches(targetClassName, mixinClassName);
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        // Earlier Mixin passes add the members that some patches need to inspect.
        patches.apply(targetClassName, targetClass, mixinClassName);
    }
}
