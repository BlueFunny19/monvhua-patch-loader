# 标题菜单裁切、鼠标错位与 OpenGL 状态泄漏

**适用范围** Minecraft 1.21.8 Fabric 客户端，`manosaba-title-screen` 原包 `1.0-SNAPSHOT`。同 ID 的 `1.0.0-fix.1` 已修复。

**复现步骤** 打开标题菜单，来回切换 1024×720、2560×1494 和 1919×1001 窗口，检查菜单边缘、悬停、点击及选项返回。经过启动加载画面并进入世界再返回标题，查看 `1282` 和 `No active program`。

**根因定位** `me.shiiyuko.manosaba.ui.ComposeScreen.calculateScaleParams` 用固定 1920×1080 和较大缩放比填满画面，裁切边缘。`toDesignCoord`（`toDesignCoord-dBAh8RU`）乘整数 GUI 比例，遇到尺寸取整时与实际像素偏离。该类的 `render`（`method_25394`）和 `me.shiiyuko.manosaba.splash.SplashOverlayRenderer.render` 都在创建 Skia Surface 后才保存 GL 状态。

**修复方法** 按帧缓冲比例扩展 Compose 场景较长轴，用实际帧缓冲与 GUI 尺寸之比把鼠标乘回像素，再逆用同一缩放和偏移。缩放窗口后等有效视口重建再处理鼠标。两个渲染入口都在 Skia 构建前抓取 GL 状态，在 `finally` 中恢复，清理 Skia 时同样保护状态。

**验证结果** 加载器 `1.1.0` 在四种窗口及回缩时通过悬停、点击和菜单返回，进出世界无 GL 1282。单元测试覆盖坐标反算和加载画面状态恢复路径。
