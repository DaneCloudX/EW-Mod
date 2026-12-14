# EW-Mod

Minecraft Java 版的肉鸽试炼模组。S23（0.23.0-alpha）包含 Tale 模拟大厅、五个古职业、精神力与理智系统，以及带分支选择的五关试炼。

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
