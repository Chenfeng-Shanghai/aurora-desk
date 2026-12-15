# 极光副屏 · 安卓桌面显示 / 桌搭小屏 · Aurora Desk

把一台闲置安卓设备变成桌面显示副屏：显示这台飞牛（fnOS）上 DeepSeek Harness 智能体的工作状态、飞牛音乐正在播放的歌与歌词、设备性能、DeepSeek 余额，外加时钟和专注计时。

- 纯原生 Android（Java，无 WebView），全屏沉浸、左右滑动切页
- 横屏自动变成一屏总览，不用滑动
- 歌词页用当前专辑封面做高斯模糊背景，主色随封面变化
- 支持网页、Windows、安卓三种播放进度上报方式
- 服务端一键安装，自带配对码

> 界面以深色玻璃卡片为主；截图里没有放个人数据，克隆后自己跑一下就能看到实际效果。
>
> 发布包与更新说明：<https://github.com/Chenfeng-Shanghai/aurora-desk/releases>

## 关键词

桌面显示 · 桌面副屏 · 桌搭小屏 · 安卓副屏 · 状态屏 · 飞牛 fnOS · DeepSeek Harness · DeepSeek 余额 · 飞牛音乐歌词 · 设备监控 · 桌面时钟 · 桌宠（浏览器兜底页）

## 架构

```
┌────────────────────┐        HTTP / SSE        ┌──────────────────────┐
│  Android 副屏 App  │  <─────────────────────> │  NAS 桥接服务 (8791) │
└────────────────────┘                          └──────────┬───────────┘
                                                           │
              ┌────────────────────────────────────────────┼────────────────────────────┐
              │                         │                  │                            │
       飞牛音乐 SQLite             /proc、df、thermal    DeepSeek 余额 API        播放器状态上报
       （歌曲/歌词/封面）          （CPU/内存/磁盘/温度）   （/user/balance）        （网页 / Windows / ADB）
```

- **NAS 桥接服务**：Python 标准库，无第三方依赖；以 root 运行以读取飞牛音乐数据库、封面与系统指标
- **Android App**：轮询长连接（SSE）接收状态，本地插值歌词进度
- **音乐同步**：飞牛音乐本身不回传播放位置，所以需要播放端旁路上报。三种方式见下文

## 一键安装（NAS）

要求：fnOS（或任何有 systemd 的 Linux）、root、Python 3、`zstd`；封面模糊需要 ImageMagick（`convert`）。

**SSH 一行安装**（下载仓库并自动安装）：

```bash
curl -fsSL https://raw.githubusercontent.com/Chenfeng-Shanghai/aurora-desk/main/tools/install-remote.sh | sudo bash -s -- --deepseek-key sk-你的DeepSeekKey
```

本地克隆方式：

```bash
git clone https://github.com/Chenfeng-Shanghai/aurora-desk.git
cd aurora-desk
sudo ./tools/install.sh --deepseek-key sk-你的DeepSeekKey
```

脚本会：

1. 把服务安装到 `/opt/aurora-desk`
2. 创建并启动 `aurora-desk.service`（开机自启）
3. 给飞牛音乐首页注入播放上报脚本（原文件备份到 `data/music-index.backup.html`）
4. 生成配对码并打印访问地址

随时查看配对码：

```bash
sudo ./tools/show-code.sh
# FPK 安装也可以直接：
sudo cat /var/apps/com.aurora.notes/var/pair-code.txt
```

常用参数：

```bash
sudo ./tools/install.sh --port 8791 --prefix /opt/aurora-desk --no-inject
```

卸载 / 恢复音乐页：

```bash
sudo ./tools/uninstall.sh          # 停服务，保留数据
sudo ./tools/uninstall.sh --purge  # 连数据一起删
./tools/restore-music.sh           # 只恢复音乐首页
```

## Docker 部署

仓库自带 `docker/Dockerfile` 与 `docker/docker-compose.yml`，适合不想改宿主机 systemd 的场景：

```bash
cd docker
DEEPSEEK_API_KEY=sk-你的Key docker compose up -d --build
cat data/pair.json        # 看配对码
```

- 使用 `network_mode: host`，直接占用宿主机 8791，`/api/hello` 能拿到真实 LAN IP
- 以 root 运行并只读挂载飞牛音乐数据库、封面/歌词和 DSH 会话目录
- 如果 DSH 会话不在 `/vol2/@apphome/fn-deepseek-harness/sessions`，改 compose 里的挂载与 `AURORA_SESSIONS`
- 更新：`git pull && docker compose up -d --build`

## 飞牛 FPK 安装包

Release 里提供可直接在飞牛应用中心“手动安装”的包：

```text
aurora-desk-5.0.2.fpk
```

安装步骤：

1. 打开飞牛「应用中心」→ 左下角「手动安装」
2. 选择 `aurora-desk-5.0.2.fpk`
3. 未签名包会提示“未经验证应用”，确认继续
4. 安装完成后从桌面「极光副屏」打开，会进入**服务端管理页**：显示授权码、服务地址和手机 App 下载入口

这个页面是给 NAS 管理员的，不是显示端：它不会要求输入配对码，而是把授权码展示出来，引导你在手机/平板上安装 APK 并配对。

说明：

- FPK 以 **root** 运行（需要读飞牛音乐库与系统指标），由应用中心管理启停，端口 `8791`
- 配对码在 `sudo cat /var/apps/com.aurora.notes/var/pair-code.txt`（实际路径 `/vol2/@appdata/com.aurora.notes/pair-code.txt`）
- 配置 DeepSeek Key（可选）：
  ```bash
  sudo sh -c 'echo sk-你的Key > /var/apps/com.aurora.notes/var/deepseek.key'
  sudo chmod 600 /var/apps/com.aurora.notes/var/deepseek.key
  sudo appcenter-cli stop com.aurora.notes && sudo appcenter-cli start com.aurora.notes
  ```
- 卸载时会自动恢复被注入的飞牛音乐首页
- 本地重新构建：`cd fpk && APK=/path/to/aurora-desk.apk ./build.sh`（需要 `fnpack` 与 ImageMagick；APK 会一起打进 FPK，管理页可直接下载）
- 上架应用中心需要飞牛开发者证书签名；申请步骤见 <https://developer.fnnas.com/docs/quick-started/app-signing/>
- 签名构建：
  ```bash
  fnpack cert import -key developer.key -crt developer.crt
  KEY=$PWD/developer.key CERT=$PWD/developer.crt ./build.sh
  ```
  不传 `KEY/CERT` 时仍用 `--nosign` 生成本地调试包

## 编译 Android App

需要 JDK 17 与 Android SDK（`platforms;android-35`、`build-tools;35.0.0`）。

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_SDK_ROOT=/path/to/android-sdk
./android/build.sh
```

产物：`android/build/aurora-desk.apk`。首次编译会用 `keytool` 生成签名（`android/keystore/`，不要提交）。

安装后打开 App，输入安装脚本打印的配对码即可；服务地址填 NAS 的局域网 IP + 端口 `8791`（例如 `http://192.168.1.10:8791`），可在配对页修改。

## 音乐进度同步

### 1. 网页 / 飞牛桌面端的网页版

安装脚本会往 `/usr/local/apps/@appcenter/trim.music/static/index.html` 末尾注入 `player.js`，钩住 `<audio>` 的播放、暂停、拖动和进度，每 450ms 上报一次。

- 装好后**刷新一次音乐页面**（Ctrl+F5 / 重启客户端）
- 支持多个客户端同时上报，服务端只接受“当前这一首”的状态
- 音乐 App 升级覆盖页面后，重跑 `tools/inject-music.py` 即可恢复

### 2. Windows 原生客户端

运行 [tools/windows/media-reporter.ps1](tools/windows/media-reporter.ps1)，读取 Windows 系统媒体会话（SMTC）后上报：

```powershell
powershell -ExecutionPolicy Bypass -File media-reporter.ps1 -Bridge http://<NAS-IP>:8791
```

只要播放器出现在 Windows 音量弹窗的媒体控制里，就能读到；不向系统暴露媒体会话的 Electron 客户端读不到。

### 3. 安卓手机

通过 ADB 轮询 `dumpsys media_session`，原生 App 也适用：

```bash
# 手机开启开发者选项 → 无线调试 → 使用配对码配对
./tools/adb-pair.sh <手机IP> <配对端口> <配对码> <连接端口>
./tools/adb-media-on.sh <手机IP> <连接端口>
```

配对后服务每 1.2 秒读一次播放状态。ADB 等于把手机 shell 暴露在局域网，建议只在内网开、用完关闭。

## DeepSeek 余额

服务每 3 分钟请求一次 `https://api.deepseek.com/user/balance`，Key 来源优先级：

1. 环境变量 `DEEPSEEK_API_KEY`
2. `/opt/aurora-desk/data/deepseek.key`（安装脚本 `--deepseek-key` 写入，权限 600）

Key 只留在 NAS，不会下发到 App。

## 配置（环境变量）

| 变量 | 默认值 | 说明 |
|---|---|---|
| `AURORA_PORT` | `8791` | 服务端口 |
| `AURORA_DATA` | `<服务目录>/data` | 数据、配对码、缓存 |
| `AURORA_SESSIONS` | DSH 默认会话目录 | 智能体状态来源 |
| `AURORA_MUSIC_DB` | 飞牛音乐 SQLite | 播放记录 |
| `AURORA_LYRIC_DIR` | 飞牛音乐歌词库 | LRC 歌词 |
| `AURORA_COVER_DIR` | 飞牛音乐封面目录 | 专辑图 / 主色提取 |
| `AURORA_ADB` | `adb` | ADB 可执行文件 |
| `DEEPSEEK_API_KEY` | 空 | 余额接口 Key |

## 目录

```
server/             NAS 桥接服务、播放器上报、Web 兜底界面
android/            原生 Android 工程与无 Gradle 构建脚本
tools/              一键安装、远程安装、看配对码、卸载、音乐页注入、ADB、Windows 上报
docker/             Dockerfile 与 docker-compose.yml
fpk/                飞牛 FPK 工程与构建脚本
```

## 安全

- 桥接服务默认在局域网监听，靠配对码换取 token；不要直接暴露到公网
- 注入只改飞牛音乐首页一行脚本，原文件有备份，可随时恢复
- ADB 方案权限很大，请只在可信内网临时开启

## License

MIT
