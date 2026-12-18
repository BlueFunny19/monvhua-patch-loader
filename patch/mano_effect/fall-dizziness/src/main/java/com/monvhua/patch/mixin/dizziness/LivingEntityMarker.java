package com.monvhua.patch.mixin.dizziness;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "net.minecraft.class_1309", priority = 500, remap = false)
abstract class LivingEntityMarker {
}
