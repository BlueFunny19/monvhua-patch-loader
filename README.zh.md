# Monvhua Patch

[English](README.md) | 中文

Monvhua Patch 是为 Minecraft 企划《魔法少女的溃沦覆辙》开发的 Fabric 双端补丁模组。

所有补丁都打包在 **同一个 JAR** 中。加载目标类时，补丁会检查引发故障的代码。原模组更新后，如果代码特征不再匹配，加载器就会跳过这项补丁。整个过程不会修改原模组文件。

## 安装

适用于 Minecraft 1.21.8、Fabric Loader 0.18.3 及以上版本和 Java 21。

### 安装模组

将 `monvhua-patch-1.5.0.jar` 放入需要修复的客户端或独立服务器的 `mods/` 目录，保留原模组及其依赖，然后重启对应实例。1.5.0 沿用 Fabric ID `monvhua_patch_loader` 和原有设置。升级时请先移走旧包 `monvhua-patch-loader-*.jar`。客户端命令需要 Fabric API，验收使用 `0.136.1+1.21.8`。没有 Fabric API 时仍按启动配置加载补丁。

### 从源码构建

安装 JDK 21 后，执行以下命令。

```sh
git clone https://github.com/klfzmanosaba/monvhua-patch-loader.git monvhua-patch
cd monvhua-patch
./gradlew build
```

在 Windows 上，最后一步改用 `.\gradlew.bat build`。构建时会自动运行测试，生成的 JAR 位于 `build/libs/`。

## 内置补丁

[标签编辑器](patch/online_player_tag_editor/history-storage/BUG.md)（`taghistory`）保护魔女化历史文件。查询分数不再反复写盘，写入失败时保留旧文件和内存数据。适用于 `online_player_tag_editor` 2.6.0 和 2.6.1。联机时装在服务器即可，单人世界由客户端内置服务器使用。

以下四项只在客户端加载，点击模组名可查看修复报告。

- [mano_effect](patch/mano_effect/fall-dizziness/BUG.md) 让服务端统一施加摔落眩晕，避免仅在客户端产生的眩晕归零后仍然生效。
- [Hiromagic](patch/hiromagic/unbound-keys/BUG.md) 跳过已解绑的轮盘键和施法键，避免反复报出 `Invalid key -1`。
- [Manosaba Title Screen](patch/manosaba-title-screen/menu-rendering/BUG.md) 修复窗口缩放时的菜单裁切和点击错位，并在绘制结束后恢复 OpenGL 状态。
- [haidan1](patch/haidan1/missing-skin/BUG.md) 对持续缺失的同一份皮肤只警告一次。模组会继续尝试读取文件，加载成功前使用默认皮肤。

## 管理补丁

进入世界后输入 `/mpatch`。悬停名称查看说明，点击名称看详情，点击方括号里的开关修改设置。命令只影响本机，无需管理员权限。补丁和模组 ID 支持 Tab 补全。

| 命令 | 用途 |
| --- | --- |
| `/mpatch list [模组ID]` | 显示全部补丁，或按目标模组筛选，例如 `/mpatch list haidan1` |
| `/mpatch info <补丁ID>` | 查看修复内容、适用模组和生效时机 |
| `/mpatch enable <补丁ID>` | 开启补丁 |
| `/mpatch disable <补丁ID>` | 关闭补丁 |
| `/mpatch toggle <补丁ID>` | 切换补丁设置 |
| `/mpatch reset` | 显示将恢复的数量，点击确认或输入 `/mpatch reset confirm` 恢复默认开启 |

客户端的五项补丁均通过 `/mpatch` 管理，不注册快捷键。`dizziness`、`hiromagic` 和 `skin` 的开关立即生效。`dizziness` 只影响后续摔落，保留当前效果和骨折引起的模糊。关闭其他两项后可能重新出现无效键码错误或重复皮肤警告。`title` 在启动时处理标题菜单和加载画面，与 `taghistory` 一样需要重启游戏。重启前改回原值即可取消待生效的修改。

全部补丁默认开启。配置文件 `config/monvhua-patch-loader.json` 只记录关闭的项目。列表单独显示实际应用状态。目标模组缺失时无法切换，目标代码已修复或不匹配时会跳过。

独立服务器按自己的配置文件启动。需要停用历史补丁时，在服务端配置中将 `"taghistory"` 设为 `false` 并重启。玩家本地的 `/mpatch` 开关只影响本机。配置从未修改时文件可以不存在。

## 问题反馈

请在 [GitHub Issues](https://github.com/klfzmanosaba/monvhua-patch-loader/issues) 提供目标模组和 Monvhua Patch 的版本、复现步骤以及 `logs/latest.log` 中的相关日志。启动时添加 JVM 参数 `-Dmonvhua.patch.verbose=true`，可以查看各项补丁的应用情况和跳过原因。

## 参与贡献

提交新补丁时，请附上能复现问题的最小示例，并用测试确认原模组自行修复后，补丁会跳过相应代码。

## 开发

每项补丁在 [`patch/<modid>/<patch-name>/`](patch/) 下独立维护，代码、测试、清单和 `BUG.md` 都放在同一目录。新增补丁请参阅[开发指南](docs/development.zh.md)和[验收记录](docs/verification.zh.md)。
