package com.monvhua.patch.mixin.title;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "me.shiiyuko.manosaba.ui.ComposeScreen", remap = false)
abstract class TitleScreenMarker {
}
