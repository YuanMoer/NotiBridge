# 在 GitHub 上出 APK（零本地环境）

不需要装 Android Studio、不需要 JDK、不需要 SDK，也不用敲命令行。
只要一个 GitHub 账号，把代码传上去，点一下，5 分钟后下载安装包。

> 前提：能打开 github.com。打不开就先翻到最后看「备选方案」。

---

## 第 1 步：建一个空仓库

1. 登录 GitHub，右上角 `+` → `New repository`。
2. `Repository name` 随便填，比如 `notibridge`。
3. 选 **Public**（重要，下面解释原因），不要勾 `Add a README file`。
4. 点 `Create repository`。现在你有一个空仓库。

**为什么选 Public**：公开仓库的 Actions 构建**完全免费、不占额度**；私有仓库每月只有 2000 分钟免费额度（够用但会消耗）。代码本身没什么可保密的，建议 Public。

---

## 第 2 步：把代码传上去

### 方法 A：网页拖拽（不用装任何东西）

1. 在仓库首页点 `uploading an existing file`。
2. 把 **`NotiBridge-source.zip` 解压后得到的那一堆文件夹和文件**全选，拖进浏览器。
3. 页面底部点 `Commit changes`。

⚠️ 两个最容易翻车的点：

- **传的是解压后的内容，不是 zip 本身。** 传 zip 进去，Actions 找不到工程。
- **`.github` 文件夹可能被网页上传忽略**（以点开头的目录有时会被跳过）。传完后刷新仓库首页，确认能看到 `.github` 目录；**看不到就按下面的「补充 .github」手动建**。

### 方法 B：命令行（你机器上已装 git，更稳）

在解压后的工程目录里：

```bash
git init
git add .
git commit -m "init"
git branch -M main
git remote add origin https://github.com/<你的用户名>/notibridge.git
git push -u origin main
```

推送时会弹窗要求登录，按提示用浏览器授权即可。

### 补充 .github（只有方法 A 且目录缺失时才需要）

1. 仓库首页点 `Add file` → `Create new file`。
2. 文件名一栏输入：`.github/workflows/build-apk.yml`
3. 把工程里同路径文件的内容整段粘贴进去。
4. 点 `Commit changes`。

---

### 方法 C：直接在网页新建工作流（结构没摆正也能救）

如果 `Actions` 页显示的是模板推荐页（`Get started with GitHub Actions`），说明根目录没有工作流文件。这时不用重新上传工程，直接建：

1. `Actions` 页点 **`set up a workflow yourself`**（右上角也可以 `Add file → Create new file`）。
2. 文件名填 **`build-apk.yml`**，编辑器里的内容全部删掉。
3. 粘贴工程里 `.github/workflows/build-apk.yml` 的内容。
4. `Commit changes`。

这个版本的工作流会自动定位 `settings.gradle` 所在目录，所以**工程是平铺在根目录、还是被套在一层 `NotiBridge-source/` 里，都能编译**。

---

## 第 3 步：跑构建

1. 仓库顶部点 **`Actions`** 标签。
2. 左侧会出现 `build-apk`，点它。
3. 右侧点 **`Run workflow`** → 绿色按钮 `Run workflow`。
4. 等约 3~5 分钟，列表里出现一条记录，图标从黄点变成 ✅。

> 如果第 2 步用的是方法 B（git push），push 上去就已经自动跑了一次，不用再手动点。

---

## 第 4 步：下载 APK

1. 点进那条 ✅ 的构建记录。
2. 页面最下面 `Artifacts` 区域，点 **`notibridge-apk`**，下载得到一个 zip。
3. 解压，里面就是 **`app-debug.apk`**。

这个 APK 用的是调试证书签名，**可以直接安装**，但不能上架应用商店。

---

## 第 5 步：装到两台手机

1. 把 `app-debug.apk` 发到手机（微信文件传输 / QQ / 数据线 / 你那个 `platform-tools` 里的 `adb install`）。
2. 手机上点开安装，系统提示「未知来源」时选择允许。
3. **两台手机装同一个 APK。**
4. 按 [README 第三节](../README.md#三两台手机怎么配关键配错就收不到) 配置：
   - 主力机：选发送端 → 开通知使用权 → 关电池优化 → 开热点 → 启动
   - 备用机：连热点 → 选接收端 → 自动发现 → 启动

---

## 构建失败了怎么办

点进失败的那条记录，展开红色的 **`Build debug APK`** 步骤，把报错最后 20~30 行贴出来即可定位。

常见的三种：

| 报错关键词 | 原因 | 处理 |
| --- | --- | --- |
| `Unsupported class file major version` | JDK 版本不对 | 工作流里已是 17，检查是否被改过 |
| `Could not resolve com.android.tools.build:gradle` | 网络/仓库问题 | 重跑一次；仍失败则把 `build.gradle` 里 AGP 版本降到 `8.2.2`、Gradle 降到 `8.2` |
| `Failed to find target with hash string 'android-34'` | SDK 组件没装上 | 工作流里的 `Check Android SDK 34` 会自动补装 |
| `sdkmanager: command not found`（exit 127） | 运行器没把它放进 PATH | 已在工作流里改用绝对路径探测，见 `Check Android SDK 34` 步骤 |

---

## 改了代码要重新出包

- 方法 A 上传的：直接在网页上覆盖对应文件，提交后自动触发。
- 方法 B 上传的：`git add . && git commit -m "fix" && git push`，自动触发。

也可以随时进 `Actions` → `build-apk` → `Run workflow` 手动触发。

---

## 备选方案（github.com 打不开时）

1. 挂代理再访问；
2. 或改走本地构建：装 Android Studio（`developer.android.com/studio`），打开工程点 `Build → Build APK(s)`；
3. 或用 Gitee 的流水线（免费额度有限，配置更麻烦，不推荐首选）。
