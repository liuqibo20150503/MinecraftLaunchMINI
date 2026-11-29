**Minecraft Launch MINI v2.0**  
一个轻量、无边框、面向极客的 Minecraft 启动器。v2.0 在 v1.0 的“找目录 / 找 Java / 离线启动”基础上，补齐了单实例、版本隔离、断点下载、Aikar 参数、崩溃分析与 LittleSkin 皮肤站接入。  
*用尽可能少的依赖，把启动器最影响体验的 20% 做扎实。*  
  
---  
**1. 快速开始**  
**环境**  
- JDK **17+**（推荐 21；项目以 `--release 17` 编译）  
- Windows 10/11 为主要目标平台；macOS/Linux 的探测与启动路径已保留  
- 依赖已放在 `lib/`：  
  - `gson-2.10.1.jar`  
  - `flatlaf-3.4.1.jar`  
**PowerShell**  
```  
# 编译 + 运行  
 .\build.ps1 -Run  
   
 # 编译 + 跑 78 项回归测试  
 .\build.ps1 -Test  
   
 # 只编译，并生成 MinecraftLaunchMINI.jar  
 .\build.ps1 -Jar  
   
```  
如果 PowerShell 提示“禁止运行脚本”：  
```  
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1 -Test  
   
```  
生成 jar 后，保持 `lib/` 与 jar 同目录，直接：  
```  
java -jar MinecraftLaunchMINI.jar  
   
```  
也可以直接：  
```  
java -cp "out\classes;lib\*" mini.launcher.Main  
   
```  
**Eclipse**  
1. `File -> Import -> Existing Projects into Workspace`  
2. 选择本目录  
3. `.classpath` 已改为相对路径 `lib/gson-2.10.1.jar`、`lib/flatlaf-3.4.1.jar`  
4. 运行 `mini.launcher.Main`  
**单实例**  
第一次启动会占用 `%APPDATA%\MinecraftLaunchMINI\launcher.lock`，并把控制端口写入 `launcher.port`。再次双击时，第二个进程通过本地 Socket 通知已有窗口置前，然后退出。  
  
---  
**2. v2.0 功能对照**  
  
|  |  |  |  
| - | - | - |  
| **分类** |  **实现** |  **代码入口** |  
| 无边框极简窗口 |  `setUndecorated(true)` + 自绘 50px 标题栏、拖动、双击最大化、右下角缩放 |  `TitleBar`、`LauncherUI` |  
| 骨架屏 |  版本扫描在 `SwingWorker` 中执行，加载时显示灰色 shimmer 占位块 |  `Theme.SkeletonPanel`、`LauncherUI.refreshVersions` |  
| 克制配色 |  `#F5F5F5` 背景、纯白卡片、`#E6E8EC` 细边框、`#2F6FED` 单一高亮色 |  `Theme` |  
| 单实例锁定 |  `FileLock` + 回环 `ServerSocket`；端口放独立文件，避开 Windows 文件锁限制 |  `SingleInstance` |  
| Java 智能探测 |  `JAVA_HOME` / `PATH` / Windows 注册表 / Adoptium、Zulu、Corretto、Liberica、Semeru、Mojang Runtime 等目录；启动 `-XshowSettings` 读取真实版本与供应商 |  `JavaDetector` |  
| 多线程断点下载 |  HTTP Range 分块、`.part` / `.meta` 断点续传、SHA-1 校验、多镜像回退 |  `DownloadManager` |  
| 国内镜像 |  自动 / BMCLAPI / 官方源；客户端、libraries、assets 均支持重写 |  `VersionRepair` |  
| 版本隔离 |  开启后游戏目录 = `versions/<version>/`，自动创建 `mods`、`saves`、`config`、`resourcepacks`、`shaderpacks`、`logs` |  `VersionIsolation` |  
| JVM 面板 |  1–16 GB 滑块 + 2/4/8G 预设 + Aikar's Flags（12G+ 自动切换参数）+ 自定义参数 |  `JvmArgs`、`LauncherUI.buildPerformanceCard` |  
| 崩溃分析 |  读取最新 `crash-reports` 或 `logs/latest.log`，正则提取 Exception/Error、调用栈与常见病因建议；日志高亮 |  `CrashAnalyzer` |  
| 皮肤站 |  LittleSkin / Blessing Skin Yggdrasil 登录；启动时注入 `authlib-injector`；token 加密存储 |  `LittleSkinAuth`、`AuthProvider.LittleSkin` |  
| 纯 JSON 配置 |  `%APPDATA%\MinecraftLaunchMINI\launcher.json`；账号 token AES-GCM 加密后写入 `encAccessToken` / `encClientToken` |  `AppConfig`、`Crypto` |  
| 版本继承 |  支持 `inheritsFrom` 的 libraries 合并、arguments 追加、mainClass 覆盖；Forge/Fabric/OptiFine 版本可用 |  `VersionResolver` |  
| 文件补全 |  缺失 client jar / libraries / natives / asset index / asset objects 一键补全 |  `VersionRepair` |  
  
   
**启动链路**  
```  
LauncherUI  
   -> VersionResolver.resolve()        // 合并 inheritsFrom  
   -> VersionIsolation.prepare()       // 版本目录  
   -> LaunchCore.autoExtractNatives()  // 解压 dll/so/dylib  
   -> LaunchCore.buildClasspath()  
   -> JvmArgs.build()                  // 内存/Aikar/自定义  
   -> 解析 arguments.jvm / arguments.game + 变量替换  
   -> ProcessBuilder 启动 java  
   
```  
  
---  
**3. 配置文件**  
默认路径：  
```  
%APPDATA%\MinecraftLaunchMINI\launcher.json  
 %APPDATA%\MinecraftLaunchMINI\launcher.key  
 %APPDATA%\MinecraftLaunchMINI\launcher.lock  
 %APPDATA%\MinecraftLaunchMINI\launcher.port  
   
```  
`launcher.json` 是可读的纯文本 JSON，包含目录、版本、Java、内存、JVM 参数、镜像、窗口尺寸等。  
账号 token 不直接落盘：  
- 桌面端第一次保存时生成随机 256-bit AES key（`launcher.key`）  
- token 使用 `AES/GCM/NoPadding` 加密，写入 `encAccessToken` / `encClientToken`  
- 密码**不会**被保存  
*安全边界：key 与配置文件在同一目录，能防“把 JSON 发到群里/同步到网盘”导致的明文泄露，但不能替代 Windows Credential Manager。不要在公共电脑上保存真实账号。*  
  
---  
**4. LittleSkin / authlib-injector**  
1. 从 [authlib-injector Releases 下载 jar，放到：](https://github.com/yushijinhun/authlib-injector/releases "https://github.com/yushijinhun/authlib-injector/releases")  
2.   
```  
lib/authlib-injector.jar  
   
```  
3.   
 或在“皮肤站设置”里手动选择。  
4. 在账户卡片选择 **LittleSkin 皮肤站**，输入 `https://littleskin.cn/api/yggdrasil`、邮箱和密码。  
5. 启动时自动追加：  
6.   
```  
-javaagent:lib/authlib-injector.jar=https://littleskin.cn/api/yggdrasil  
   
```  
**离线皮肤说明**：原版客户端不会从本地文件读取皮肤。LittleSkin 登录 + authlib-injector 能让皮肤站在单人游戏/支持外置登录的服务器生效；完全离线账号要换肤，仍需服务端支持或安装 `CustomSkinLoader` 之类的模组。启动器不会伪造皮肤属性来“假装成功”。  
  
---  
**5. 目录结构**  
```  
src/mini/launcher/  
   Main.java              启动入口、单实例、配置装载  
   LauncherUI.java        无边框主界面  
   TitleBar.java          自绘标题栏/拖动/缩放  
   Theme.java             设计 token、卡片、骨架屏、Logo  
   AppConfig.java         JSON 配置 + 加密 token  
   Crypto.java            AES-GCM  
   SingleInstance.java    FileLock + Socket  
   PathDetector.java      目录/日志探测  
   JavaDetector.java      JDK 探测与版本提示  
   AuthProvider.java      离线 / LittleSkin / 预留 MSA  
   LittleSkinAuth.java    Yggdrasil 登录  
   LaunchOptions.java     启动参数对象  
   JvmArgs.java           内存 + Aikar + 参数分词  
   VersionResolver.java   inheritsFrom 合并  
   VersionIsolation.java  版本隔离目录  
   LaunchCore.java        原生库、classpath、命令行、进程  
   DownloadManager.java   Range 下载 / 续传 / 镜像  
   VersionRepair.java     文件补全  
   CrashAnalyzer.java     日志分析  
   RuleEvaluator.java     Mojang rules  
 test/mini/launcher/      78 项无依赖回归测试  
 lib/                     gson + flatlaf  
   
```  
  
---  
**6. 测试**  
```  
.\build.ps1 -Test  
   
```  
覆盖：  
- AES-GCM 加解密、JSON 不泄露 token  
- Aikar's Flags / 内存参数 / 引号分词  
- Mojang OS/feature rules  
- 版本隔离目录  
- natives 解压  
- `inheritsFrom` 合并、循环继承检测  
- 崩溃日志正则与建议  
- `LaunchCore` 真实启动一个假游戏进程并校验 stdout/参数  
- `FileLock` + Socket 单实例唤起  
- 4 线程 Range 下载、断点续传、断线重试、SHA-1、镜像回退、多文件并发  
当前结果：**78 passed, 0 failed**。  
  
---  
**7. 已知限制**  
- **Microsoft 登录未实现**：账户卡片只提供离线与 LittleSkin；`AuthProvider.Microsoft` 仍保留为占位。  
- **不提供在线版本安装**：版本列表来自本地 `versions/`；“补全文件”只修复已安装版本缺失的文件。自动下载 version manifest / 安装新版本不在 v2.0 范围。  
- **UI 在无桌面环境无法做像素级自动化测试**：当前运行环境是 headless，已用 headless 编译 + 后端集成测试覆盖；界面需要在 Windows 桌面手动验收。  
- **LittleSkin 登录依赖皮肤站网络**；密码不会被保存，但 token 会加密保存在本地。  
- **BMCLAPI 是第三方镜像**，可用性/内容完整性由镜像站决定；下载仍会做 SHA-1 校验。  
- **Windows 文件锁差异**：端口不能写在被 `FileLock` 锁住的文件里，因此拆成 `launcher.port`；这是 v2.0 实测踩坑后的实现。  
- **无 macOS 实机测试**：路径与命令保留了 macOS 分支。  
  
---  
**8. 从 v1.0 升级**  
- 代码包名不变（`mini.launcher`），可直接覆盖 `src/`。  
- 新增 `lib/flatlaf-3.4.1.jar`；`.classpath` 已改为相对路径。  
- 首次启动会创建 `%APPDATA%\MinecraftLaunchMINI\launcher.json`。  
- v1.0 的旧界面没有持久化配置，因此不会迁移旧设置；游戏目录/版本会在启动时自动扫描。  
- 建议先备份 `.minecraft`，再勾选“版本隔离”做一次小范围测试。  
