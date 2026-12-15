# EW-Mod

Minecraft Java 版的肉鸽试炼模组。S25（0.25.0-alpha）在 S24 的 Tale 模拟大厅、五个古职业、精神力与理智系统及分支试炼基础上，加入可同步的 Tab 团队总览与 Alt 双页个人总览。

## 进入试炼

使用 Minecraft 26.1.2、NeoForge 26.1.2.116 和 Java 25。将构建好的模组 JAR 放入实例的 `mods` 目录。建议先备份存档，用非和平难度的测试世界体验。

1. 在主世界输入 `/hall` 进入大厅，沿引导线抵达琥珀门。也可以用 `/hall gate` 直达。
2. 右键门选择职业，再按提示选祝福并启动。已有职业时潜行右键可重选。
3. 清场后右键北墙灯柱三选一，再选光门。中间三关从四个分支房间中选择，最后挑战回响巨兽。
4. 用 `/trial` 查看状态，`/trial leave` 提前撤离。大厅内可用 `/hall leave` 返回。

当前版本只支持一名玩家进行试炼。开发测试可在主世界直接输入 `/trial start`。

## 从源码构建

将 JAVA_HOME 指向 JDK 25。首次构建需要联网下载 Gradle 与游戏依赖。开发客户端的资源下载任务可能还需要安装 JDK 21。

| 操作 | Linux / macOS | Windows PowerShell |
| --- | --- | --- |
| 构建并运行测试 | `./gradlew -PnoMirrors build` | `.\\gradlew.bat -PnoMirrors build` |
| 启动开发客户端 | `./gradlew -PnoMirrors runClient` | `.\\gradlew.bat -PnoMirrors runClient` |

构建产物位于 `build/libs/`。项目使用 Gradle 9.2.1。依赖仓库配置见 `settings.gradle`。

## 源码导航

- `src/main/java/com/ew/ew/trial` — 试炼状态、房间生成、角色备份和结算
- `src/main/java/com/ew/ew/client` — 玩家预览、界面和渲染
- `src/main/resources` — 材质、音效和数据
- `src/test/java` — 自动化测试

模组沿用项目声明的 All Rights Reserved。公开仓库供查看，未授予额外的开源许可。

## S24 状态栏

游戏内按 H（可在按键设置中更改），选择经典、Tale、原版红心、纯原版或旧版 EW。前三项可拖动自定义条，点击「单条拖动」切换整组移动。选中一条可调整长度、缩放、分段、数值、配色和底板透明度。点击「移动面板」可切换工具栏位置。

点保存写入客户端 `config/ew-hud.properties`，Esc 取消。切换预设会重置编辑中的位置和外观。旧版 EW 沿用 `ew-client.toml` 的设置。原版红心模式仅在原版显示生命的场合显示红心。

## S25 总览

- **Tab 团队总览**：按住 Tab 显示 Tale 风格团队终端，支持 `VANILLA / ENHANCED / TALE / AUTO` 模式；按 `PgUp / PgDn` 翻页。团队数据由服务端按订阅共享采样，VITALS 紧凑批次不重复发送 UUID 或姓名。
- **Alt 双页个人总览**：默认按住 Alt 速览，也可在总览设置中改为单击切换独立界面；`PgUp / PgDn` 翻页。第 1 页显示古职业与觉醒、独立一行 Tale 模型称谓、天命、原始生命/精神力/理智及试炼构筑；第 2 页显示构式熟练度、主手判定与 Cloud/Zero 灵魂武器真实封印态。
- **H 编辑器入口**：按 H 打开状态栏编辑器后，底部新增「总览设置」与「模拟预览」。总览设置只写客户端 `config/ew-overview.properties`（点击「保存」才原子生效；取消/Esc 不写盘），不会覆盖 S24 状态栏草稿或 `ew-hud.properties`。模拟预览复用真实 Tab/Alt 渲染器，支持团队/个人、大厅/副本/结算与 1~96 人档位，退出自动恢复原数据源。
- **压测命令**：客户端输入 `/ew debug overview <count 1..96> <lobby|trial|result>` 开启固定种子模拟数据；`/ew debug overview 0` 退出。模拟预览有明确 `PREVIEW / 模拟数据` 水印，不写存档、不改玩家附件、不发送网络订阅包。
- **已知边界**：S25 聚焦展示与同步基线；多人大协作地牢在 S26 推进。私人天命/祝福/结算只走本人定向包，团队包仅公共字段。
