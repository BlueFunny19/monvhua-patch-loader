# Monvhua Patch Loader

[English](README.md) | 中文

Monvhua Patch Loader 是为 Minecraft 企划《魔法少女的溃沦覆辙》开发的 Fabric 客户端模组。

所有补丁都打包在 **同一个 JAR** 中。加载目标类时，补丁会检查引发故障的代码。原模组更新后，如果代码特征不再匹配，加载器就会跳过这项补丁。整个过程不会修改原模组文件。

## 安装

适用于 Minecraft 1.21.8、Fabric Loader 0.18.3 及以上版本和 Java 21。

### 安装模组

将 `monvhua-patch-loader-1.2.1.jar` 放入游戏实例的 `mods/` 目录，保留原模组及其依赖，然后重启游戏。升级时请先移走旧版 Patch Loader。

### 从源码构建

安装 JDK 21 后，执行以下命令。

```sh
git clone https://github.com/BlueFunny19/monvhua-patch-loader.git
cd monvhua-patch-loader
./gradlew build
```

在 Windows 上，最后一步改用 `.\gradlew.bat build`。构建时会自动运行测试，生成的 JAR 位于 `build/libs/`。

## 内置补丁

点击模组名可查看对应的修复报告，里面有复现步骤和原模组的修改建议。

- [Hiromagic](patch/hiromagic/unbound-keys/BUG.md) 跳过已解绑的轮盘键和施法键，避免反复报出 `Invalid key -1`。
- [Manosaba Title Screen](patch/manosaba-title-screen/menu-rendering/BUG.md) 修复窗口缩放时的菜单裁切和点击错位，并在绘制结束后恢复 OpenGL 状态。
- [haidan1](patch/haidan1/missing-skin/BUG.md) 对持续缺失的同一份皮肤只警告一次。模组会继续尝试读取文件，加载成功前使用默认皮肤。

## 问题反馈

请在 [GitHub Issues](https://github.com/BlueFunny19/monvhua-patch-loader/issues) 提供目标模组和 Patch Loader 的版本、复现步骤以及 `logs/latest.log` 中的相关日志。启动时添加 JVM 参数 `-Dmonvhua.patch.verbose=true`，可以查看各项补丁的应用情况和跳过原因。

## 参与贡献

提交新补丁时，请附上能复现问题的最小示例，并用测试确认原模组自行修复后，补丁会跳过相应代码。

## 开发

每项补丁在 [`patch/<modid>/<patch-name>/`](patch/) 下独立维护，代码、测试、清单和 `BUG.md` 都放在同一目录。新增补丁请参阅[开发指南](docs/development.zh.md)和[验收记录](docs/verification.zh.md)。
