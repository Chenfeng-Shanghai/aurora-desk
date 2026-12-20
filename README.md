# 极光副屏 · 安卓桌面显示 / 桌搭小屏 · Aurora Desk

把一台闲置安卓设备变成桌面显示副屏：显示这台飞牛（fnOS）上 DeepSeek Harness 智能体的工作状态、飞牛音乐正在播放的歌与歌词、设备性能、DeepSeek 余额，外加时钟和专注计时。

- 纯原生 Android（Java，无 WebView），全屏沉浸、左右滑动切页
- 横屏自动变成一屏总览，不用滑动
- 歌词页用当前专辑封面做高斯模糊背景，主色随封面变化
- 服务端一键安装；FPK 管理页走飞牛账号登录，设备 API 使用令牌

> 界面以深色玻璃卡片为主；截图里没有放个人数据，克隆后自己跑一下就能看到实际效果。
>
> 发布包与更新说明：<https://github.com/Chenfeng-Shanghai/aurora-desk/releases>

## 关键词

桌面显示 · 桌面副屏 · 桌搭小屏 · 安卓副屏 · 状态屏 · 飞牛 fnOS · DeepSeek Harness · DeepSeek 余额 · 飞牛音乐歌词 · 设备监控 · 桌面时钟

## 架构

```
┌────────────────────┐        HTTP / SSE        ┌──────────────────────┐
│  Android 副屏 App  │  <─────────────────────> │  NAS 桥接服务 (8791) │
└────────────────────┘                          └──────────┬───────────┘
                                                           │
              ┌────────────────────────────────────────────┼────────────────────────────┐
              │                         │                  │                            │
       飞牛音乐 SQLite             /proc、df、thermal    DeepSeek 余额 API
       （歌曲/歌词/封面）          （CPU/内存/磁盘/温度）   （/user/balance）
```

- **NAS 桥接服务**：Python 标准库，无第三方依赖；FPK 以包用户运行，只读访问所需的音乐库、封面/歌词和 DSH 会话
- **Android App**：轮询长连接（SSE）接收状态，本地插值歌词进度
- **音乐**：读取飞牛音乐播放记录、歌词与封面，按开播时间推算进度；不修改飞牛音乐页面

## 一键安装（NAS）

要求：fnOS（或任何有 systemd 的 Linux）、root、Python 3、`zstd`；封面模糊需要 ImageMagick（`convert`）。Android 的主题主色由客户端从封面 Bitmap 本地取色，不再依赖 NAS 上的 ImageMagick。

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
3. 生成配对码并打印设备 API 地址

随时查看配对码：

```bash
sudo ./tools/show-code.sh
# FPK 安装也可以直接：
sudo cat /var/apps/com.aurora.notes/var/pair-code.txt
```

常用参数：

```bash
sudo ./tools/install.sh --port 8791 --prefix /opt/aurora-desk
```

卸载：

```bash
sudo ./tools/uninstall.sh          # 停服务，保留数据
sudo ./tools/uninstall.sh --purge  # 连数据一起删
```

## Docker 部署

仓库自带 `docker/Dockerfile` 与 `docker/docker-compose.yml`，适合不想改宿主机 systemd 的场景：

```bash
cd docker
DEEPSEEK_API_KEY=sk-你的Key docker compose up -d --build
cat data/pair.json        # 看配对码
```

- 使用 `network_mode: host`，只绑定宿主机私网地址的 8791；设备 API 需要 Bearer token
- 容器内只读挂载飞牛音乐数据库、封面/歌词和 DSH 会话目录；管理页（统一网关/平台登录）只在 FPK 模式提供
- Docker/源码部署没有平台网关，配对码请在宿主机查看 `docker/data/pair.json`
- 如果 DSH 会话不在 `/vol2/@apphome/fn-deepseek-harness/sessions`，改 compose 里的挂载与 `AURORA_SESSIONS`
- 更新：`git pull && docker compose up -d --build`

## 飞牛 FPK 安装包

Release 里提供可直接在飞牛应用中心“手动安装”的包：

```text
aurora-desk-5.0.12.fpk
```

安装步骤：

1. 打开飞牛「应用中心」→ 左下角「手动安装」
2. 选择 `aurora-desk-5.0.12.fpk`
3. 未签名包会提示“未经验证应用”，确认继续
4. 安装完成后从桌面「极光副屏」打开；入口走飞牛统一网关，需要先登录 NAS，再进入**服务端管理页**：显示 8 位授权码、服务地址和手机 App 下载入口

这个页面是给 NAS 管理员登录后用的，不是显示端；它不会要求输入配对码，而是把授权码展示出来，引导你在手机/平板上安装 APK 并配对。

说明：

- FPK 以包用户 `aurora-desk` 运行（不是 root），由应用中心管理启停；8791 只绑定 LAN 私网地址（排除 VPN/隧道/容器网卡），只提供 Bearer token 保护的设备 API；管理页不在 8791 上
- 配对码只显示在平台登录后的管理页（或 root 读取 `sudo cat /var/apps/com.aurora.notes/var/pair-code.txt`），8 位、随机生成；旧版本公开页已移除
- 数据源优先读取以下两处，避免把数据目录写死在某一个卷：
  1. 用户在飞牛「应用设置 → 授权目录」中授权给本应用的目录（平台注入 `TRIM_DATA_ACCESSIBLE_PATHS`）；
  2. 自动探测 `/vol*` 下的 `@appmeta/trim.music`、`@apphome/fn-deepseek-harness/sessions` 等常见位置。
- 应用**不会**在启动时自行修改其他应用的 ACL：本应用以包用户 `aurora-desk` 运行，自动 `setfacl` 需要 root，不符合包用户最小权限和飞牛审核要求。没有授权时音乐/智能体会明确提示，不会误显示为空闲；管理员可以用下面命令做一次性只读 ACL 兜底（请把 `/vol2` 换成实际卷，可能是 `/vol1`、`/vol3` 等）：
  ```bash
  VOL=/vol2
  sudo setfacl -m u:aurora-desk:rx "$VOL/@apphome/fn-deepseek-harness"
  sudo setfacl -R -m u:aurora-desk:rX "$VOL/@apphome/fn-deepseek-harness/sessions"
  sudo setfacl -m u:aurora-desk:rx /usr/local/apps/@appdata/trim.music
  sudo setfacl -R -m u:aurora-desk:rX /usr/local/apps/@appdata/trim.music/db
  sudo setfacl -m u:aurora-desk:rx "$VOL/@appmeta/trim.music"
  sudo setfacl -R -m u:aurora-desk:rX "$VOL/@appmeta/trim.music/cover" "$VOL/@appmeta/trim.music/lyric-sqlite"
  ```
- 服务端直接取全库最新播放记录，不再依赖 `admin` 用户名；如果 NAS 是多用户共用，建议用只读 ACL 限定本应用能读到的音乐范围。
- FPK 不加入 `trim.music`/`fn-deepseek-harness` 等外部组，也不声明依赖其它应用；未安装飞牛音乐或 DSH 时仍可安装/启动，对应页面会明确提示未连接，安装后可在应用设置授权目录或按需配置 ACL
- 本版本 Android APK 为 5.2.2，Android 包名改为 `com.aurora.notes`；旧 APK 需卸载后安装新包并重新配对
- FPK 入口同时设置 `allUsers=false` 与 `control.accessPerm=readonly`，管理页服务端还会校验平台转发的 `X-Trim-Isadmin`，仅管理员可看配对码/下载 APK
- 配置 DeepSeek Key（可选）：
  ```bash
  sudo sh -c 'echo sk-你的Key > /var/apps/com.aurora.notes/var/deepseek.key'
  sudo chmod 600 /var/apps/com.aurora.notes/var/deepseek.key
  sudo appcenter-cli stop com.aurora.notes && sudo appcenter-cli start com.aurora.notes
  ```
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

在飞牛应用中心打开「极光副屏」管理页（需 NAS 管理员登录），用 8 位授权码在手机上配对；服务地址填与手机同网段的 NAS 局域网 IP + 端口 `8791`（页面会列出可用地址）。本版本 APK 为 5.2.2（包名 `com.aurora.notes`），旧 APK 需卸载后安装新包并重新配对。

## 音乐

服务以只读方式读取飞牛音乐的播放记录、歌词库和专辑封面：

- 显示当前歌曲、歌手、专辑、封面与歌词
- 进度按 `play_history.updated_at`（开播时间/播放心跳）推算；检测到飞牛音乐会周期性更新播放心跳时，心跳超时后显示暂停，并在恢复时重新对齐进度
- 如果某个飞牛音乐版本只写开播时间、不写播放心跳，则仍只能按曲长判断结束，中途暂停无法可靠识别
- 不修改飞牛音乐页面，不注入脚本，不采集或上报播放状态
- 飞牛音乐本身不提供暂停/拖动状态接口，因此拖动和跨设备进度仍无法精确同步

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
| `AURORA_SESSIONS` | 自动探测 DSH 会话目录 | 智能体状态来源 |
| `AURORA_MUSIC_DB` | 自动探测飞牛音乐 SQLite | 播放记录 |
| `AURORA_LYRIC_DIR` | 自动探测飞牛音乐歌词库 | LRC 歌词 |
| `AURORA_COVER_DIR` | 自动探测飞牛音乐封面目录 | 专辑图（Android 本地取主色） |
| `TRIM_DATA_ACCESSIBLE_PATHS` | 平台注入 | 应用设置中授权给本应用的目录 |
| `AURORA_BIND` | `lan` | API 监听：`lan` 只绑 LAN 私网地址，排除 VPN/隧道/容器网卡；也可写 `IP`/`IP,IP` 或 `0.0.0.0`（不推荐） |
| `AURORA_SOCKET` | 空 | 飞牛统一网关的 Unix Socket 路径（FPK 使用） |
| `GATEWAY_PREFIX` | 空 | 统一网关路径，如 `/app/com-aurora-notes` |
| `AURORA_ALLOWED_USERS` | 空 | 可选，逗号分隔的 `X-Trim-Userid` 白名单；为空表示所有平台登录用户 |
| `DEEPSEEK_API_KEY` | 空 | 余额接口 Key |

## 目录

```
server/             NAS 桥接服务与受平台登录保护的管理页
android/            原生 Android 工程与无 Gradle 构建脚本
tools/              一键安装、远程安装、看配对码、卸载
docker/             Dockerfile 与 docker-compose.yml
fpk/                飞牛 FPK 工程与构建脚本
```

## 安全

- FPK 管理页只通过飞牛统一网关访问，由 NAS 登录保护；服务器还会检查网关注入的 `X-Trim-Userid`
- 8791 只监听 LAN 私网地址（排除 VPN/隧道/容器网卡），仅提供设备 API；所有业务接口需要 `Authorization: Bearer <token>`，不再接受 URL 查询参数里的 token
- `/setup`、`/`、`/api/hello`、`/api/crash` 不再在 8791 上提供；未配对请求返回 401
- 8 位配对码由 CSPRNG 生成，只在平台登录后的管理页显示；配对失败按 IP 限流（5 次锁 5 分钟）
- FPK 以包用户 `aurora-desk` 运行；音乐库/歌词/封面/DSH 会话通过用户授权目录或管理员最小 ACL 只读访问，应用不会自动修改 ACL
- 如果要把 API 端口暴露到公网，请自行加防火墙/反代，并保持 token 鉴权；不要把 8791 直接映射到公网

## 隐私与合规

- [隐私政策](PRIVACY.md)
- [用户协议](TERMS.md)
- 作者：chenfeng · <https://xieyc.net>
- 作者联系方式：QQ 群 **543144599**；GitHub Issues：<https://github.com/Chenfeng-Shanghai/aurora-desk/issues>

应用不设账号系统，不接入广告、统计或远程崩溃上报；智能体会话、音乐、设备指标和 DeepSeek Key 只在本机/局域网处理，开发者不接收。DeepSeek 余额查询会使用用户自己的 Key 调用 DeepSeek API。NAS 端以包用户运行、仅绑定 LAN 私网地址、管理页仅管理员可见，读取 DSH/音乐数据需要用户授权目录或管理员只读 ACL。

如果提交开发者中心审核：

- 隐私政策 URL 可填写 `https://github.com/Chenfeng-Shanghai/aurora-desk/blob/main/PRIVACY.md`
- 用户协议 URL 可填写 `https://github.com/Chenfeng-Shanghai/aurora-desk/blob/main/TERMS.md`
- 审核说明请注明：这是 NAS 端服务和配套 Android 显示客户端；APK 随 FPK 内置，不需要外部下载其他应用；管理入口仅管理员；未声明任何外部应用组/依赖；音乐/DSH 数据通过应用设置授权目录或管理员只读 ACL 访问，不自动修改 ACL、不使用 root。

## License

MIT
