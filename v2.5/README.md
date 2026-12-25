**Minecraft Launch MINI v2.5**  
一个轻量、无边框、面向极客的 Minecraft 启动器。v2.5 在 v2.1 的基础上加入**在线安装版本**：内置官方版本清单（BMCLAPI 优先、官方兜底），一键下载原版游戏本体；同时保留皮肤面板、崩溃分析、版本隔离等能力。  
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
   
 # 编译 + 跑 132 项回归测试  
 .\build.ps1 -Test  
   
 # 只编译，并生成薄 jar + 独立 jar  
 .\build.ps1 -Jar  
   
```  
如果 PowerShell 提示“禁止运行脚本”：  
```  
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1 -Test  
   
```  
生成 jar 后，`MinecraftLaunchMINI.jar` 需要 `lib/` 同目录；`MinecraftLaunchMINI-standalone.jar` 已内嵌 gson 与 flatlaf，可单独分发：  
```  
java -jar MinecraftLaunchMINI.jar  
java -jar MinecraftLaunchMINI-standalone.jar  
   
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
**2. v2.5 功能对照**  
  
|  |  |  |  
| - | - | - |  
| **分类** |  **实现** |  **代码入口** |  
| 无边框极简窗口 |  `setUndecorated(true)` + 自绘 50px 标题栏、拖动、双击最大化、右下角缩放 |  `TitleBar`、`LauncherUI` |  
| 骨架屏 |  版本扫描在 `SwingWorker` 中执行，加载时显示灰色 shimmer 占位块 |  `Theme.SkeletonPanel`、`LauncherUI.refreshVersions` |  
| 克制配色 |  `#F5F5F5` 背景、纯白卡片、`#E6E8EC` 细边框、`#2F6FED` 单一高亮色 |  `Theme` |  
| 单实例锁定 |  `FileLock` + 回环 `ServerSocket`；端口放独立文件，避开 Windows 文件锁限制 |  `SingleInstance` |  
| Java 智能探测 |  `JAVA_HOME` / `PATH` / Windows 注册表 / Adoptium、Zulu、Corretto、Liberica、Semeru、Mojang Runtime 等目录；启动 `-XshowSettings` 读取真实版本与供应商 |  `JavaDetector` |  
| 多线程断点下载 |  HTTP Range 分块、`.part` / `.meta` 断点续传、SHA-1 校验、多镜像回退 |  `DownloadManager` |  
| 国内镜像 |  源解析层把官方地址重写为 BMCLAPI：libraries → `/maven/`、assets → `/assets/`、piston-* → 根路径；候选列表镜像优先、官方兜底 |  `DownloadSources` |  
| 在线安装版本 |  `version_manifest_v2.json` 先 BMCLAPI 再官方，列出全部版本可筛选/搜索；随后下载版本 JSON、client jar、libraries、assets，可取消 |  `GameInstaller`、`GameDownloadDialog` |  
| 版本隔离 |  开启后游戏目录 = `versions/<version>/`，自动创建 `mods`、`saves`、`config`、`resourcepacks`、`shaderpacks`、`logs` |  `VersionIsolation` |  
| JVM 面板 |  1–16 GB 滑块 + 2/4/8G 预设 + Aikar's Flags（12G+ 自动切换参数）+ 自定义参数 |  `JvmArgs`、`LauncherUI.buildPerformanceCard` |  
| 崩溃分析 |  读取最新 `crash-reports` 或 `logs/latest.log`，正则提取 Exception/Error、调用栈与常见病因建议；日志高亮 |  `CrashAnalyzer` |  
| 皮肤站 |  LittleSkin / Blessing Skin Yggdrasil 登录；启动时注入 `authlib-injector`；token 加密存储 |  `LittleSkinAuth`、`AuthProvider.LittleSkin` |
| 皮肤面板 |  64×32 / 64×64 / 高清皮肤正反面预览；经典/纤细手臂、帽层/外套层、披风；按游戏名查询 CSL，登录 LittleSkin 后优先读 Yggdrasil 材质；拖放/导入本地 PNG、缓存、保存 PNG、一键写入 CustomSkinLoader |  `SkinService`、`SkinPreview`、`SkinPanel`、`SkinViewer`、`LauncherUI.buildSkinCard` |  
| 纯 JSON 配置 |  `%APPDATA%\MinecraftLaunchMINI\launcher.json`；账号 token AES-GCM 加密后写入 `encAccessToken` / `encClientToken` |  `AppConfig`、`Crypto` |  
| 版本继承 |  支持 `inheritsFrom` 的 libraries 合并、arguments 追加、mainClass 覆盖；Forge/Fabric/OptiFine 版本可用 |  `VersionResolver` |  
| 文件补全 |  缺失 client jar / libraries / natives / asset index / asset objects 一键补全，与在线安装共用源解析 |  `VersionRepair` |  
  
   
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
**皮肤链路**  
```
LauncherUI.refreshSkin()
   -> 本地覆盖 localSkinPath
   -> LittleSkin Yggdrasil session profile（登录时）
   -> 皮肤站 /csl/<玩家名>.json
   -> /skin/<玩家名>.png 直链
   -> CustomSkinLoader/LocalSkin 本地文件
   -> 配置目录 skins/ 缓存
   -> MINI 内置头像
   -> SkinPreview 像素渲染（正/反面、披风、帽层/外套层）
```

---

**3. 配置文件**  
默认路径：  
```  
%APPDATA%\MinecraftLaunchMINI\launcher.json  
 %APPDATA%\MinecraftLaunchMINI\launcher.key  
 %APPDATA%\MinecraftLaunchMINI\launcher.lock  
 %APPDATA%\MinecraftLaunchMINI\launcher.port  
 %APPDATA%\MinecraftLaunchMINI\skins\<玩家名>.png  
 %APPDATA%\MinecraftLaunchMINI\skins\<玩家名>.cape.png  
 %APPDATA%\MinecraftLaunchMINI\skins\<玩家名>.model  
   
```  
`launcher.json` 是可读的纯文本 JSON，包含目录、版本、Java、内存、JVM 参数、镜像、窗口尺寸等。  
皮肤面板的本地覆盖路径保存在 `localSkinPath`；网络获取失败的皮肤会缓存到 `skins/`，下次离线仍可显示。  
账号 token 不直接落盘：  
- 桌面端第一次保存时生成随机 256-bit AES key（`launcher.key`）  
- token 使用 `AES/GCM/NoPadding` 加密，写入 `encAccessToken` / `encClientToken`  
- 密码**不会**被保存  
*安全边界：key 与配置文件在同一目录，能防“把 JSON 发到群里/同步到网盘”导致的明文泄露，但不能替代 Windows Credential Manager。不要在公共电脑上保存真实账号。*  
  
---  
**4. LittleSkin / 皮肤站 / authlib-injector**  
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

**皮肤面板**  
- **预览**：读取标准 64×32、64×64 或整数倍高清材质，渲染正面/背面；支持经典 4px 手臂、纤细 3px 手臂、帽层、外套层与披风。  
- **来源**：已登录 LittleSkin 时优先读 Yggdrasil session profile（保留 slim 模型/披风）；未登录时按玩家名查询 `https://<皮肤站>/csl/<玩家名>.json`，失败再回退到 `/skin/<玩家名>.png`；仍失败则使用 CustomSkinLoader 本地文件 → `skins/` 缓存 → 内置头像。  
- **操作**：点预览打开大图（正/反面切换、保存 PNG/披风）；“本地”导入或直接拖入 PNG 会覆盖为本地皮肤；“刷新”清除本地覆盖并重新读取皮肤站；“应用”写入 `<游戏目录>/CustomSkinLoader/LocalSkin/skins/<玩家名>.png` 与 `capes/`，版本隔离开启时写入 `versions/<版本>/`。  
- **模型**：64×32 旧版材质无法从图片判断纤细模型，预览按经典处理；本地写入后的实际渲染由 CustomSkinLoader / 游戏版本决定。  
  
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
   DownloadSources.java   官方地址 → 镜像候选（源解析层）  
   GameInstaller.java     版本清单 / 版本 JSON / 本体安装  
   GameDownloadDialog.java 在线下载窗口  
   VersionRepair.java     文件补全  
   CrashAnalyzer.java     日志分析  
   RuleEvaluator.java     Mojang rules  
   SkinService.java       皮肤站/CSL/材质解析、缓存、CSL 本地写入  
   SkinPreview.java       像素皮肤正反面渲染  
   SkinPanel.java         皮肤卡片  
   SkinViewer.java        皮肤大图/保存/应用窗口  
 test/mini/launcher/      132 项无依赖回归测试  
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
- 下载源重写：libraries → `/maven/`、assets → `/assets/`、piston-* → 镜像根路径；镜像优先、官方兜底的候选顺序  
- 版本清单解析：截断响应体、缺闭合括号一律拒绝并回退下一个源；类型/日期标签解析  
- 皮肤站 CSL / Yggdrasil 材质解析、Base64 textures、纤细模型检测  
- 皮肤 PNG 尺寸校验、缓存读写、CustomSkinLoader 本地写入  
- 皮肤预览正面/背面、64×32 旧版与默认头像的 headless 渲染  
当前结果：**132 passed, 0 failed**。  
  
---  
**7. 已知限制**  
- **Microsoft 登录未实现**：账户卡片只提供离线与 LittleSkin；`AuthProvider.Microsoft` 仍保留为占位。  
- **在线安装只覆盖原版**：`下载游戏` 从版本清单安装原版；Forge / Fabric / 整合包仍需各自的安装器。  
- **assets 走 BMCLAPI 可能 302 / 429**：镜像对每个文件限流，失败会自动切到官方源，安装不会卡住但速度可能波动。  
- **UI 在无桌面环境无法做像素级自动化测试**：当前运行环境是 headless，已用 headless 编译 + 后端集成测试覆盖；界面需要在 Windows 桌面手动验收。  
- **LittleSkin 登录依赖皮肤站网络**；密码不会被保存，但 token 会加密保存在本地。  
- **皮肤查询依赖皮肤站网络/CSL API**；失败时使用 CustomSkinLoader 本地文件、skins/ 缓存或内置头像。64×32 旧版材质无法判断纤细模型，预览按经典处理。  
- **写入 CustomSkinLoader 本地皮肤需要安装 CSL**；纤细模型/双层皮肤的实际显示取决于 CSL 与游戏版本，启动器只负责写入标准 PNG。  
- **BMCLAPI 是第三方镜像**，可用性/内容完整性由镜像站决定；下载仍会做 SHA-1 校验。  
- **Windows 文件锁差异**：端口不能写在被 `FileLock` 锁住的文件里，因此拆成 `launcher.port`；这是 v2.0 实测踩坑后的实现。  
- **无 macOS 实机测试**：路径与命令保留了 macOS 分支。  
  
---  
**8. 从旧版本升级**  
- 代码包名不变（`mini.launcher`），可直接覆盖 `src/`。  
- 新增 `lib/flatlaf-3.4.1.jar`；`.classpath` 已改为相对路径。  
- v2.0 → v2.1：新增 SkinService、SkinPreview、SkinPanel、SkinViewer；launcher.json 新增 localSkinPath，旧配置可直接读取。  
- v2.1 → v2.5：新增在线安装版本（DownloadSources / GameInstaller / GameDownloadDialog）；标题栏、`-Dminecraft.launcher.version` 与 User-Agent 统一为 2.5；构建产出薄 jar 与独立 jar。  
- 皮肤面板需要更宽的窗口，最小尺寸调整为 **1120×760**；旧配置的窗口尺寸会被自动抬高，也可手动缩小到该下限。  
- 首次启动会创建 `%APPDATA%\MinecraftLaunchMINI\launcher.json`。  
- v1.0 的旧界面没有持久化配置，因此不会迁移旧设置；游戏目录/版本会在启动时自动扫描。  
- 建议先备份 `.minecraft`，再勾选“版本隔离”做一次小范围测试。  
