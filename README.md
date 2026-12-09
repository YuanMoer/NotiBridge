# NotiBridge

把**主力机**的通知栏消息，实时转发到**备用机**的通知栏上显示。
两台手机靠主力机开的**热点**组成局域网，不走外网、不需要服务器、不需要登录。

- 包名：`com.notibridge.app`
- 最低系统：Android 8.0（API 26）
- 目标系统：Android 13（targetSdk 33，安装到 Android 14/15 也没问题）
- 依赖：**零第三方库**，只用 Android 框架 API

---

## 一、它怎么工作

```
主力机（发送端）                                   备用机（接收端）
┌──────────────────────┐                        ┌──────────────────────┐
│ 通知监听服务          │   TCP 18765，一行一个   │  接收服务             │
│ 读到 App/标题/正文 ──┼──── JSON ─────────────►│  重建成一条本地通知    │
│ 前台服务 + 唤醒锁     │                        │  显示在通知栏          │
└──────────────────────┘                        └──────────────────────┘
                热点局域网（备用机连主力机热点）
```

- 发送端在 `0.0.0.0:18765` 上监听，备用机主动连上来，主力机逐条推送。
- 备用机断开后每 3 秒重连一次；发送端每 15 秒发一次心跳，45 秒收不到就判定断线。
- 自动发现：备用机先尝试用**当前 Wi-Fi 网关地址**（连热点时网关就是主力机），失败再用 UDP 广播 `18766` 端口找发送端。
- 通知被撤销时，备用机上对应的通知也会同步消失。

---

## 二、出包（三种方式，任选一种）

工程是标准 Android Gradle 工程，源码已全部写好。**推荐 A**，没有本地环境就用 C。

### A. Android Studio（推荐）

1. 安装 [Android Studio](https://developer.android.com/studio)（自带 JDK 17，建议 **2024.1 Koala 或更新**，因为用的 AGP 8.5.2）。
2. `File → Open`，选择本目录 `消息互推app`。
3. 首次 Sync 会自动下载 Gradle 8.7、AGP 8.5.2、Android SDK 34，等它跑完。
4. 菜单 `Build → Build Bundle(s)/APK(s) → Build APK(s)`。
5. 完成后点弹窗里的 `locate`，APK 在：
   `app/build/outputs/apk/debug/app-debug.apk`

> 如果 Sync 报 `Gradle wrapper jar not found`：说明工程里没有 `gradle-wrapper.jar`（生成它需要联网的 Gradle）。
> 解决办法二选一：① `File → Settings → Build, Execution, Deployment → Build Tools → Gradle`，
> 把 `Use Gradle from` 改成 `Specified location` 并指向你本机装好的 Gradle 8.7+；
> ② 直接用下面的 C 方案，云端出包，不用折腾本地环境。

### B. 命令行（不装 Android Studio）

需要：JDK 17、Android SDK（`platforms;android-34` + `build-tools;34.0.0`）、Gradle 8.7。

```bash
export ANDROID_HOME=/path/to/android-sdk   # Windows: set ANDROID_HOME=C:\Android\Sdk
gradle wrapper --gradle-version 8.7        # 首次生成 gradlew
./gradlew :app:assembleDebug               # Windows: gradlew.bat :app:assembleDebug
```

产物同样在 `app/build/outputs/apk/debug/app-debug.apk`。

### C. GitHub Actions 云端出包（零本地环境，最省事）

不装任何开发工具，只用浏览器：

1. 建一个 **Public** 仓库，把本目录**解压后的内容**（不是 zip 本身）传上去。
2. `Actions` → `build-apk` → `Run workflow`。
3. 约 3~5 分钟后，在该次运行的 `Artifacts` 里下载 `notibridge-apk.zip`，解压得到 `app-debug.apk`。

逐步图文说明见 **[docs/BUILD-ON-GITHUB.md](docs/BUILD-ON-GITHUB.md)**，里面写了网页拖拽上传的坑（`.github` 目录可能被忽略）和失败排查表。

工作流文件已经放好：`.github/workflows/build-apk.yml`。

> debug 包用调试证书签名，可以直接安装，但不能上架应用商店。

---

## 三、两台手机怎么配（关键，配错就收不到）

### 主力机 = 发送端

1. 安装 APK（首次要允许「未知来源安装」）。
2. 打开 App，角色选 **发送端（主力机）**。
3. 点 **通知使用权：未授权** → 跳转到系统页面 → 找到「通知桥」→ 打开开关 → 弹窗点「允许」。
4. 点 **忽略电池优化** → 选「允许」。
5. **国产系统必须再做一步**（否则几分钟后服务就被杀）：
   - 小米 / HyperOS：设置 → 应用设置 → 通知桥 → 省电策略「无限制」+ 自启动「允许」+ 后台弹出界面
   - 华为 / 荣耀：应用启动管理 → 通知桥 → 手动管理，三个开关全开
   - OPPO / 一加 / realme：电池 → 应用耗电管理 → 允许后台运行 + 允许自启动
   - vivo：电池 → 后台高耗电 → 允许
6. 打开**个人热点**（建议设个密码），回到 App 点 **启动**。
7. 界面上「本机地址」会显示类似 `192.168.43.1`，记下来。

### 备用机 = 接收端

1. 连上主力机的热点。
2. 安装同一个 APK，打开，角色选 **接收端（备用机）**。
3. 点 **自动发现**；没找到就手动填主力机上看到的地址（常见 `192.168.43.1`）。
4. 允许通知权限，点 **启动**。
5. 状态显示「已连接主力机 192.168.43.1」就成功了。

### 验证

主力机上让任意 App 产生一条通知（比如给自己发条短信、微信来消息），备用机通知栏应立刻出现一条同名通知，左边是原 App 的图标。

也可以先点 App 里的 **发一条测试通知**，确认本机通知权限正常。

### 地址变了 / 换了网络怎么办

先说结论：**只有主力机的地址需要固定，备用机的地址变了完全没影响**——连接是备用机主动发起的，主力机从来不需要"找到"备用机。

主力机是热点主机，地址由热点固定分配（常见 `192.168.43.1`，少数机型 `192.168.137.1`），重开热点一般不会变。万一真变了（换了网段、连了家里路由器、个别 ROM 重新规划热点），程序会自己纠正：

1. 备用机连不上时每 3 秒重试一次；
2. **连续失败两次**就触发重新发现：先试当前 Wi-Fi 的网关地址，再用 UDP 广播 `18766` 找发送端；
3. 找到后把新地址写回配置，日志里会出现「主力机地址更新为 x.x.x.x」，下次启动直接用新地址。

也可以手动点 **自动发现** 立即重找。连上后状态栏会显示对方机型（`已连接：Xiaomi 14`），可以确认没连错设备。

两台都连**家里同一个路由器**（不靠热点）也能用：这时主力机是 DHCP 地址、确实会变，UDP 广播能兜住；若路由器禁止内网广播，就手动填一次新地址。

发送端这边也做了自愈：热点关掉再打开、导致监听 socket 失效时，会自动重建 `18765` 监听，不用重开 App。

---

## 四、排错

| 现象 | 原因 / 处理 |
| --- | --- |
| 备用机一直「连接中断，3 秒后重试」 | ① 两台不在同一网段；② 发送端没启动或显示「无法监听端口」；③ 热点开了「AP 隔离 / 客户端隔离」，到热点设置里关掉；④ 地址填错，用自动发现或手填网关 |
| 以前能用，重开热点/换网络后连不上 | 备用机会自动重新发现（连续 2 次失败后触发）；也可手动点「自动发现」；路由器禁广播时手填新的网关地址 |
| 显示已连接，但备用机没有通知 | ① 主力机没开「通知使用权」；② 在「应用过滤」里把该 App 取消了勾选；③ 该 App 设置了「通知内容隐藏 / 锁屏隐藏」，正文被系统抹掉；④ 主力机被系统冻结 |
| 用一会儿就断了 | 电池优化没关、或国产 ROM 后台清理。两台都加白名单 |
| 端口被占用 | 18765 被其他程序占用，改 `RelayService.PORT` 后两端一起重装 |
| 收不到音乐/媒体的进度通知 | 部分 ROM 对媒体通知不回调和转发，属于系统限制 |
| 通知重复出现多条 | 同一 App 连续发多条，正常；不同来源的同一内容会各显示一条 |
| 只进通知栏、不弹横幅 | 只有通道重要性为 HIGH 才会弹。本版所有转发都走 HIGH 通道，**转发即弹出**；不想弹的应用请在发送端「应用过滤」里取消勾选。小米/华为等还需在系统设置里打开「悬浮通知 / 横幅」 |

---

## 五、已知限制（Android 的规矩，不是 bug）

1. **必须手动授一次「通知使用权」**，系统不允许 App 自己开。
2. **点击备用机上的通知无法打开原 App**（备用机没装那个 App），目前只是打开本工具。
3. **部分通知正文会被系统隐藏**（验证码、银行类），转发过来可能只有标题。
4. **明文传输、无鉴权**：同一局域网内任何设备都能连上 18765 端口读通知。建议只在自家热点下使用，不要在公共 Wi-Fi 开。
5. **不能跨公网**：只做局域网。要跨网络得加中转服务器。

---

## 六、工程结构

```
消息互推app/
├─ settings.gradle / build.gradle / gradle.properties   Gradle 配置
├─ gradle/wrapper/gradle-wrapper.properties
├─ .github/workflows/build-apk.yml                     云端出包
├─ tools/make_icons.py                                 图标生成脚本（Pillow）
├─ tools/check_project.py                              工程自检（括号/包名/资源引用）
└─ app/
   ├─ build.gradle
   ├─ proguard-rules.pro
   └─ src/main/
      ├─ AndroidManifest.xml
      ├─ java/com/notibridge/app/
      │  ├─ MainActivity.java          主界面：角色/状态/权限/最近动态
      │  ├─ FilterActivity.java        应用过滤（勾选=转发）
      │  ├─ LogActivity.java           日志页：连接/消息分开、可导出 txt、可清空
      │  ├─ RelayService.java          核心：发送端/接收端、协议、通知重建
      │  ├─ NotifyRelayListener.java   通知监听服务
      │  ├─ BootReceiver.java          开机自启
      │  ├─ Prefs.java                 配置存储
      │  └─ Util.java                  IP / 网关工具
      └─ res/
         ├─ mipmap-*/ic_launcher.png   桌面图标
         └─ drawable-*/ic_stat_notify.png  通知栏小图标
```

---

## 七、说明

本工程在编写环境里**没有 JDK 和 Android SDK，因此未做过编译验证**。代码只用了 Android 框架 API、没有第三方依赖，目的是尽量降低 Sync 失败的概率。首次 Sync / 编译若报错，把错误日志贴出来即可定位修复（多数是 Gradle/AGP 版本与本地 Android Studio 版本不匹配，改 `build.gradle` 里的版本号即可）。

后续可以加：双向转发、配对码鉴权、加密传输、点击通知打开原 App 的深链、按通知重要性过滤、历史记录。
