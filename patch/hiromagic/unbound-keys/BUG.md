# 解绑轮盘键或施法键后刷 GLFW 错误

**适用范围** Minecraft 1.21.8 Fabric 客户端，目标模组 `hiromagic`，核对的原包版本为 `1.0.0-r169`。

**复现步骤** 在按键设置里分别清除轮盘键和施法键，再将两键同时解绑，进入世界让客户端处理输入。在 `logs/latest.log` 查找 `65539: Invalid key -1`。随后分别绑定键盘键和鼠标键，检查查询是否恢复。

**根因定位** `cn.blockforge.generated.modc6a83298.HiromagicKeyBindings` 的 `wheelHeld` 与 `castHeld` 都调用 `held`。该方法只判空客户端和窗口，随后按绑定类型轮询。解绑的未知键仍进入键盘分支，`InputUtil.isKeyPressed`（`method_15987`）把 `-1` 传给 GLFW。

**修复方法** 在 `held` 读取键码和分派键型之前，用 `KeyBinding.isUnbound()`（`method_1415`）检测解绑并返回 `false`。保留已绑定键的键盘和鼠标查询，使两处调用共用同一个判断。

**验证结果** 加载器 `1.1.0` 的离线客户端覆盖解绑及恢复键盘和鼠标查询，未出现 `65539`。`KeyPatchTest` 覆盖解绑分支和原查询保留。未用实体键鼠持续按住施法。
