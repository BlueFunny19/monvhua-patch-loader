# 缺失的角色皮肤反复刷警告

**适用范围** Minecraft 1.21.8 Fabric 客户端，目标模组 `haidan1`。`haidan1-1.0.0.jar` 与 `haidan1-1.0.0_fix.jar` 均声明版本 `1.0.0`，两包的 `loadSkinTexture` 指令一致。

**复现步骤** 在测试副本移走 `config/haidan1/skins/ema.png`，进入世界并多次触发艾玛皮肤查询。观察回退皮肤及反复出现的 `Skin data not found for: ema.png`。可再移走另一角色的皮肤，确认两个文件各有独立的首次警告。

**根因定位** `com.example.client.mixin.PlayerListEntryMixin.loadSkinTexture` 合入 `PlayerListEntry`（`net.minecraft.class_640`）后，`SkinManager.readSkinFile` 每次返回 `null` 都会记录缺件警告并返回 `null`，因为缓存只保存成功加载的纹理。

**修复方法** 在缺件分支按文件名向线程安全的集合添加记录，仅首次添加成功时警告。每次仍尝试读取，保留回退和读取、解码报错。纹理注册并写入 `loadedSkinTextures` 后移除该文件的记录，使将来的再次缺失可以重新报告。

**验证结果** 加载器 `1.1.0` 客户端观察到一条缺件警告及正常回退，补图重启后使用实际纹理。`SkinWarningsTest` 覆盖独立文件和成功后再缺失。未在客户端验证同进程再次缺失。
