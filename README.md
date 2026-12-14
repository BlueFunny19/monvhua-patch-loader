# Monvhua Patch Loader

《魔法少女的溃沦覆辙》企划的客户端补丁，面向 Minecraft 1.21.8、Fabric Loader 0.18.3 和 Java 21。将 `monvhua-patch-loader-1.2.0.jar` 放入实例的 `mods/`，保留需要修复的模组及其依赖。升级时移走旧版 Patch Loader，重启游戏。卸载时移除这个 JAR 即可。

## 内置补丁

| 补丁 | 目标模组 ID | 可以观察到的效果 |
| --- | --- | --- |
| [unbound-keys](patch/hiromagic/unbound-keys/BUG.md) | `hiromagic` | 轮盘键或施法键解绑时，按键查询返回未按下，避免向 GLFW 查询键码 -1。 |
| [missing-skin](patch/haidan1/missing-skin/BUG.md) | `haidan1` | 每个连续缺失的皮肤文件保留一条缺件警告。加载成功后允许再次报告该文件缺失。 |
| [menu-rendering](patch/manosaba-title-screen/menu-rendering/BUG.md) | `manosaba-title-screen` | 窗口变宽或变高时扩展菜单布局，绘制与鼠标使用同一坐标变换。标题页和加载画面在绘制后恢复 OpenGL 状态。 |

标题原包和独立修订包 `ManosabaTitleScreen-1.0.0-fix.1.jar` 使用相同的模组 ID，实例中只保留其中一份。已装修订包时无需换回原包。

皮肤补丁保留默认皮肤回退、文件读取和解码报错。要显示艾玛的角色皮肤，仍需提供 `config/haidan1/skins/ema.png`。其他模组也可能报告缺件，例如 `Role skin not found`。

## 更新与排查

每次启动重新判断。加载器读取内置补丁的清单，按目标模组 ID 和运行端筛选。目标类加载时，补丁检查实际指令，只在识别到对应旧逻辑时修改内存里的类。原模组 JAR 保持不变。

默认启动日志用一行汇总就绪和跳过数量。排查时可临时添加 JVM 参数 `-Dmonvhua.patch.verbose=true`，在 `logs/latest.log` 查看每项补丁的挂载、应用或跳过原因。就绪只表示可以尝试应用，目标类第一次加载时才有实际结果。遇到未知实现会跳过，仍需复测原故障。更新前后可用以下场景对照。

- 分别解绑轮盘键、施法键，再同时解绑。进入世界后检查 `65539: Invalid key -1`，恢复绑定并确认键鼠仍可操作。
- 在标题页来回切换 1024×720、1920×1200、2560×1494 和奇数宽高窗口。检查菜单边缘、悬停、选项返回和退出取消，核对 `1282` 与 `No active program`。
- 在测试副本中让两个不同角色分别缺少皮肤，检查首次警告和回退。补齐文件并重新加载后检查实际纹理。已加载的纹理可能继续由原模组缓存。

## 构建与维护

在本目录使用 JDK 21 运行 `bash gradlew build`，Windows 使用 `.\gradlew.bat build`。产物位于 `build/libs/`。构建会检查格式、执行单元测试并核对实际分发包。进游戏的验收单独进行，CI 无需私人模组或存档。

开发时将每项补丁放在 [patch/](patch/) 下的 `patch/<modid>/<patch-name>/`。同一模组可有多项补丁。以 [menu-rendering](patch/manosaba-title-screen/menu-rendering/) 为例，源码、运行时辅助类、目标声明、故障报告和测试都在同一目录中。

```text
patch/manosaba-title-screen/menu-rendering/
├── metadata.json           补丁身份、入口、目标类和 Mixin 对应关系
├── BUG.md                  修复报告，供原模组维护者复现并修复
├── compileOnly.txt         可选，每行一个额外编译依赖坐标
└── src/
    ├── main/java/          修复代码、运行时辅助类与空 Mixin
    ├── main/resources/     可选的补丁资源
    └── test/java/          该补丁的回归测试
```

增加补丁时按 [清单示例](patch/manosaba-title-screen/menu-rendering/metadata.json) 声明全局唯一的 `id` 和实现 [ClassPatch](src/main/java/com/monvhua/patch/ClassPatch.java) 的入口。`targetMod` 必须与上级 `<modid>` 目录名和目标模组的 Fabric ID 一致。`<patch-name>` 取路径最后一级，决定包文件名，可以和 `id` 不同。`targets` 把目标类全名映射到相对于 `com.monvhua.patch.mixin` 的 Mixin 类名。入口和运行时辅助类放在补丁专用的 Java 包中。每项补丁单独编译，只使用 Loader 通用接口和自身依赖。移除整个补丁目录再构建即可撤下该项。

每项补丁都要有一份非空的 UTF-8 `BUG.md`。首行写故障名，接五个各占一段的字段。写明原包版本、具体类和方法、原模组可采用的修法，以及实测版本和未覆盖的情况。报告可直接转交给上游维护者。

```markdown
# 故障名称

**适用范围** 写目标模组 ID、原包版本和运行环境。

**复现步骤** 写触发条件、操作和日志或界面表现。

**根因定位** 写原版类全名、方法名和触发问题的逻辑。

**修复方法** 写上游可直接采用的改法与预期行为。

**验证结果** 写实测版本、覆盖场景和未验证项。
```

构建将每个补丁目录封装成 ZIP，放在成品 JAR 的 `patch/<modid>/<patch-name>.mpatch`。

- 第一项 `mimetype` 使用 `STORED`，无 ZIP extra field。内容严格等于 ASCII 字节 `BF/monvhua-patch/1`，无 BOM、换行或其他字节。
- 第二项 `metadata.json` 是 UTF-8 清单，记录补丁 ID、目标模组 ID、适用端、用途、入口和目标类。
- 第三项 `BUG.md` 是原样打包的修复报告。
- 其余条目保存变换器、运行时辅助类、Mixin 和资源。类按 Java 包路径存放，普通资源保留相对路径。测试只在开发和 CI 中运行。

成品只注册一个 Fabric 模组。加载器只扫描自身 JAR 的 `patch/` 下一级模组目录里的 `.mpatch` 文件，读取时校验格式标志和清单，并核对 `targetMod` 与目录名。报告随包提供，应用逻辑由清单和补丁类决定。通过筛选的包按内容摘要缓存在实例的 `.fabric/monvhua-patch-loader/`，供游戏读取类和资源。缓存只供挂载已发现的内置补丁。若多个补丁声明同一目标类，冲突目标会跳过。类路径挂载使用 Fabric Loader 0.18.3 的 Knot 实现，升级 Fabric Loader 后需要重新实测。[Knot 源码](https://github.com/FabricMC/fabric-loader/blob/0.18.3/src/main/java/net/fabricmc/loader/impl/launch/knot/Knot.java#L239-L243)

新补丁应附上能复现旧行为的最小样例，并覆盖已修复和无法识别的实现。提交前执行 `./gradlew spotlessApply` 后复查改动。注释用英文说明必要的兼容原因，相关方法放在一起，按职责分隔代码段。

Java 工程风格参考 [Applied Energistics 2 的 1.21.1 分支](https://github.com/AppliedEnergistics/Applied-Energistics-2/tree/1.21.1)。[格式配置](https://github.com/AppliedEnergistics/Applied-Energistics-2/tree/1.21.1/codeformat)沿用其 Eclipse 规则，导入顺序的项目包名调整为 `com.monvhua`。相关许可见 [codeformat/LICENSE](codeformat/LICENSE)。

## 1.2.0 验收记录

2026-12-14 在 Windows、Java 21、Minecraft 1.21.8 和 Fabric Loader 0.18.3 上完成验证。

- Gradle 构建通过格式检查和 24 项测试。独立核对了三个内置包的路径、文件头、清单和报告原文。
- 隔离副本连续六次构建，覆盖单独修改报告、目录改名、同一模组多个补丁、跨模组同名以及部分和全部移除。未清空构建目录，移除后没有旧包残留。
- 离线客户端从空缓存进入标题页，三个补丁全部就绪，四个目标类均应用了修复。Fabric 只注册一个 Loader，未注册补丁子模组。13 个补丁类资源均来自对应内置包。本轮未进世界，按键和皮肤的游戏内表现见下方历史记录。

## 1.1.0 验收记录

2026-12-14 在 Windows、Java 21、Minecraft 1.21.8、Fabric Loader 0.18.3 上验证。发行 JAR 的 SHA-256 为 `a00807ee855c76cc267569ec23135d1648c3d56178527929a765facd04823349`。

- 本地 Gradle 全量构建通过格式检查和 21 项测试。在同一隔离副本中连续构建七次，依次检查全量、分别移除每一项、全部移除、重命名目录、增加带资源和独立测试的第四项。期间未执行 `clean`。每个产物的 11 个核心条目逐一比较均相同。空目录产物不含补丁。
- 两组离线客户端与 1.0.0 的 265 个 Fabric 模组 ID 完全一致。运行时查询到 Loader 的子模组数为 0，13 个补丁类资源均来自各自的独立包。默认日志只有一条就绪汇总。检查依据为 Fabric 注册数据，未操作 Mod Menu 界面。
- 原标题组在四种窗口尺寸和一次回缩下通过悬停、点击与菜单返回。两组都进入 GuardLab 并返回标题，未出现 GL 1282 或 GLFW 65539。按键验证到键盘和鼠标查询，未实测物理按住施法。缺图组保留一条 haidan1 缺件警告并使用回退皮肤，补图重启后加载正常。

## 1.0.0 验收记录

2026-12-14 在 Windows、Java 21、Minecraft 1.21.8、Fabric Loader 0.18.3 上验证。本地 Gradle 构建通过格式检查和 20 项测试，独立目录重建的 JAR 一致。SHA-256 为 `88b3b19a3fc2dcda262b0ec3e5c10d62adfc4e2629c7823a8669f4a2bac98384`。

两组隐藏的离线客户端都进入 GuardLab 并返回标题。测试用探针负责隐藏窗口、模拟交互和记录调用，玩家安装无需探针。

| 场景 | 实测结果 |
| --- | --- |
| 原标题 `1.0-SNAPSHOT` | 标题和加载画面各应用一次补丁。1024×720、1920×1200、2560×1494、1919×1001，再回到 1024×720，悬停像素变化、退出确认与取消、选项返回均通过。GL 1282 为 0。保留原装饰叠层的缩放方式。 |
| 已修标题 `1.0.0-fix.1` | 两个标题目标自动跳过，按键和皮肤补丁仍然生效。 |
| Hiromagic `1.0.0-r169` | 两个键位解绑时都没有查询 GLFW，改绑为 V 和鼠标第 5 键后分别查询 86 和 4，再解绑后停止查询。两组 65539 均为 0。未用实体键鼠持续按住施法。 |
| haidan1 `1.0.0` | 缺图时仅一条 `Skin data not found for: ema.png` 并回退，另有一条独立的 sundaymorph 扫描警告。补图后重启，实际使用 haidan1 纹理，缺件警告为 0。同文件加载成功后再缺失的重报行为由单元测试覆盖。 |
