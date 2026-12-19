# 开发与维护

[中文首页](../README.zh.md) · [版本验收记录](verification.zh.md)

## 构建

在仓库根目录使用 JDK 21 运行 `bash gradlew build`，Windows 使用 `.\gradlew.bat build`。产物位于 `build/libs/`。构建检查代码格式、运行单元测试并核对分发 JAR。游戏内验收单独进行，CI 无需模组整合包或存档。

从 1.3.0 起用 Fabric Loom 编译客户端命令和快捷键，发布 `remapJar` 产物。内置 `.mpatch` 的目标类与指令沿用运行时名称，分发测试会检查这些包在重映射前后逐字节相同。

## 添加补丁

每项补丁使用一个 `patch/<modid>/<patch-name>/` 目录，同一模组可以有多项补丁。下面是[标题菜单补丁](../patch/manosaba-title-screen/menu-rendering/)的目录结构。

```text
patch/manosaba-title-screen/menu-rendering/
├── metadata.json           补丁身份、入口、目标类和 Mixin 对应关系
├── BUG.md                  上游维护者可复现并据此修复的故障报告
├── compileOnly.txt         可选，每行一个额外编译依赖坐标
└── src/
    ├── main/java/          修复代码、运行时辅助类与空 Mixin
    ├── main/resources/     可选的补丁资源
    └── test/java/          该补丁的回归测试
```

- `id` 在所有补丁中唯一。`<patch-name>` 取目录最后一级，决定包文件名，可以与 `id` 不同。
- `targetMod` 与上级 `<modid>` 目录名及目标模组的 Fabric ID 一致。清单的 `side` 按物理端筛选。`client` 用于客户端，`server` 用于独立服务器，`both` 用于两端。内置服务器运行在客户端进程里，共用的历史服务使用 `both`。
- `entrypoint` 指向实现 `ClassPatch` 的类。入口与运行时辅助类放在补丁专用的 `com.monvhua.patch` 子包中。`targets` 将目标类全名映射到相对于 `com.monvhua.patch.mixin` 的 Mixin 类名。同一个补丁内的各个目标须使用不同的 Mixin 标记类，目标类名须为合法的 Java 二进制类名。[清单示例](../patch/manosaba-title-screen/menu-rendering/metadata.json) · [ClassPatch 接口](../src/main/java/com/monvhua/patch/ClassPatch.java)
- 每项补丁独立编译，使用加载器通用接口和本补丁的依赖。移除补丁目录再构建即可撤下该项。

### 补丁开关

命令通过清单的 `id` 查找补丁。默认在启动时读取开关，已关闭的补丁不挂载。运行中修改此类补丁的设置只影响下次启动。加载器分别记录开关选择和目标类的实际应用状态，可用 `/mpatch info <id>` 核对。

只有在补丁执行时能保留原逻辑，才在清单声明 `"live": true`。即时补丁即使关闭也会安装运行时判断，在修复路径调用 `PatchSwitches.enabled("补丁ID")`，关闭时执行原行为。需要快捷键时再加 `"keybind": true`。参考 [Hiromagic 清单](../patch/hiromagic/unbound-keys/metadata.json) 和 [皮肤警告处理](../patch/haidan1/missing-skin/src/main/java/com/monvhua/patch/skin/runtime/SkinWarnings.java)。

中英文资源位于 `src/main/resources/assets/monvhua_patch_loader/lang/`。为补丁提供 `mpatch.name.<id>`、`mpatch.description.<id>` 和可选的 `key.monvhua_patch_loader.<id>`。客户端缺少 Fabric API 的命令、按键或生命周期模块时，启动设置仍有效，命令和快捷键不会注册。

打包时要求 `BUG.md` 存在且非空，分发测试还会检查其格式。`BUG.md` 使用 UTF-8，首行写故障名，随后依次写五个独立段落。写明受影响的原包版本、类全名与方法、上游可采用的修法，以及实际验证范围。[标题菜单报告示例](../patch/manosaba-title-screen/menu-rendering/BUG.md)

```markdown
# 故障名称

**适用范围** 写目标模组 ID、原包版本和运行环境。

**复现步骤** 写触发条件、操作和日志或界面表现。

**根因定位** 写原版类全名、方法名和触发问题的逻辑。

**修复方法** 写上游可直接采用的改法与预期行为。

**验证结果** 写实测版本、覆盖场景和未验证项。
```

新增补丁时，用最小样例覆盖旧实现、已修复实现和无法识别的实现。提交前运行 `./gradlew spotlessApply` 并复查差异。用英文注释说明必要的兼容原因，按职责组织相关方法。Java 风格沿用 Applied Energistics 2 的 Eclipse 配置，导入顺序按 `com.monvhua` 调整。[AE2 1.21.1 格式配置](https://github.com/AppliedEnergistics/Applied-Energistics-2/tree/1.21.1/codeformat) · [许可](../codeformat/LICENSE)

## 分发包格式

构建为每项补丁生成独立 ZIP，嵌入分发 JAR 的 `patch/<modid>/<patch-name>.mpatch`。[构建脚本](../build.gradle)

1. 第一项是 `mimetype`，使用 `STORED`，没有 ZIP extra field。内容为 ASCII 字节 `BF/monvhua-patch/1`，没有 BOM、换行或其他字节。
2. 第二项是 UTF-8 `metadata.json`，记录补丁 ID、目标模组 ID、适用端、用途、入口和目标类。
3. 第三项是原样打包的 `BUG.md`。
4. 其余条目保存变换器、运行时辅助类、Mixin 和资源。类按 Java 包路径存放，资源保留相对路径。测试代码只参与开发和 CI。

## 加载过程

分发 JAR 注册一个 Fabric 模组。加载器在客户端或独立服务器每次启动时扫描自身 JAR 里 `patch/` 下一级模组目录中的 `.mpatch` 文件，校验格式标志、清单及其 `targetMod` 与目录名，按运行端、已安装的目标模组和存在的目标类筛选。重复 ID 的补丁或冲突的目标类会跳过。`BUG.md` 随包提供，运行时依据清单和补丁类处理。[包读取](../src/main/java/com/monvhua/patch/PatchArchive.java) · [筛选与冲突处理](../src/main/java/com/monvhua/patch/PatchRegistry.java)

需要挂载的包按内容摘要保存在实例的 `.fabric/monvhua-patch-loader/`。这个目录是内置包缓存。游戏加载目标类时，补丁检查字节码是否符合已知的旧实现，只在匹配时变换内存里的类。类路径挂载调用 Fabric Loader 0.18.3 的 Knot 实现，升级 Fabric Loader 后应重新验证挂载。[加载入口](../src/main/java/com/monvhua/patch/PatchMixinPlugin.java) · [Knot 源码](https://github.com/FabricMC/fabric-loader/blob/0.18.3/src/main/java/net/fabricmc/loader/impl/launch/knot/Knot.java#L239-L243)

## 排查

独立服务器通过启动配置管理，不注册客户端命令或按键。默认日志用一行汇总就绪及跳过数量。临时添加 JVM 参数 `-Dmonvhua.patch.verbose=true` 后，在 `logs/latest.log` 查看每项补丁的挂载、应用或跳过原因。就绪表示补丁已通过筛选，等目标类首次加载才能确认是否应用。更新目标模组后，结合日志复测原故障。

- 用详细日志核对 `Applied patch taghistory`。目标类按需加载，打开编辑器后再查看。保存失败后先检查可用空间和目录权限。恢复写入前请保留运行中的内存记录，避免重启丢失变更。[历史记录报告](../patch/online_player_tag_editor/history-storage/BUG.md)
- 用 `/mpatch info dizziness` 确认补丁生效。摔落后对照两端的 `mano_effect:dizziness` 和剩余时间。仅画面模糊时也要检查骨折。如果切换开关做对照，先隔离上一次的效果。[摔落眩晕报告](../patch/mano_effect/fall-dizziness/BUG.md)
- 分别解绑轮盘键、施法键，再同时解绑。进入世界检查 `65539: Invalid key -1`，恢复绑定后确认键盘和鼠标查询正常。[Hiromagic 报告](../patch/hiromagic/unbound-keys/BUG.md)
- 在标题页来回切换 1024×720、1920×1200、2560×1494 和奇数宽高窗口。检查菜单边缘、悬停、选项返回和退出取消，查看 `1282` 与 `No active program`。标题原包与 `ManosabaTitleScreen-1.0.0-fix.1.jar` 使用相同模组 ID，实例中只留一份。[标题菜单报告](../patch/manosaba-title-screen/menu-rendering/BUG.md)
- 在测试副本中让两个角色分别缺少皮肤，核对每个文件的首次警告和默认回退。补齐文件并重启后确认角色纹理，原模组可能缓存已经加载的纹理。艾玛的皮肤路径是 `config/haidan1/skins/ema.png`。可用 `Skin data not found for` 区分 haidan1 的缺件警告和其他模组的 `Role skin not found`。[haidan1 报告](../patch/haidan1/missing-skin/BUG.md)
