package com.monvhua.patch.mixin.taghistory;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "com.lantern.onlineplayertageditor.scoreboard.MonvhuaHistoryService", remap = false)
abstract class HistoryMarker {
}
