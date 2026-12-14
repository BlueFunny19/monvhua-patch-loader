package com.monvhua.patch.mixin.skin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "net.minecraft.class_640", remap = false)
abstract class SkinMarker {
}
