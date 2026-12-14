package com.monvhua.patch.mixin.title;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "me.shiiyuko.manosaba.splash.SplashOverlayRenderer", remap = false)
abstract class SplashOverlayMarker {
}
