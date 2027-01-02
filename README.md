<p align="center">
  <img src="docs/logo.png" width="120" alt="NextBox logo">
</p>

<h1 align="center">NextBox for Android</h1>

<p align="center">
  基于 sing-box 内核的 Android 代理客户端，规则与 Windows 版通用
</p>

<p align="center">
  <a href="https://github.com/Efah-Dev/NextBox-Android/releases/latest"><img src="https://img.shields.io/github/v/release/Efah-Dev/NextBox-Android?label=Release&color=f472b6" alt="Release"></a>
  <a href="https://github.com/Efah-Dev/NextBox-Android/releases"><img src="https://img.shields.io/github/downloads/Efah-Dev/NextBox-Android/total?label=Downloads&color=8b8cf8" alt="Downloads"></a>
  <img src="https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white" alt="Platform">
  <img src="https://img.shields.io/badge/NextBox--core-1.0.7-5B6678" alt="NextBox-core">
  <a href="https://t.me/nextboxofficial"><img src="https://img.shields.io/badge/Telegram-nextboxofficial-26A5E4?logo=telegram&logoColor=white" alt="Telegram"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-blue" alt="License"></a>
</p>

<p align="center">
  <b>简体中文</b> · <a href="README_EN.md">English</a> · <a href="https://nextbox.efah.dev">官网</a> · <a href="https://t.me/nextboxofficial">Telegram 频道</a> · <a href="https://github.com/Efah-Dev/NextBox-Android/releases/latest">下载</a> · <a href="https://github.com/Efah-Dev/NextBox">Windows 版</a>
</p>

<p align="center">
  <img src="docs/preview.png" alt="NextBox for Android 首页与路由路径">
</p>

NextBox for Android 和 [NextBox for Windows](https://github.com/Efah-Dev/NextBox) 用的是同一套规则和配置生成代码，
同样的规则在手机和电脑上分流结果一致，加密备份可以两边互相导入，也可以在局域网里直接分享。

> NextBox 是独立项目，与 SagerNet / sing-box 以及 MatsuriDayo / nekoray 没有隶属或背书关系。

## 功能

**分流**

- **路由路径**：屏蔽广告、绕过中国大陆、规则和规则集按顺序排列，长按拖动调整；卡片可选简约或详细
- **分流方案**：路由路径可以存成几套方案，在「分流」页顶部切换；Clash 订阅带来的规则放在它自己的方案里
- **试一试**：输入网址或选一个应用，路径上标出它停在哪一步、为什么；常用网址和最近记录一点即测
- **规则集**：域名、IP、应用、网站分类、IP 归属地和网上的规则集归到一起，统一指定去向；去向可以是直连、代理、屏蔽、分组代理或单个节点
- **绕过中国大陆**：内置国内规则，无需下载；新安装默认「接管 DNS」，域名经代理解析，不怕 DNS 污染；也可以改用「智能解析」，国内网站连到最近的 CDN
- **屏蔽广告**：内置规则随应用自带，第一次启动没有网络也能用；也可以换用 anti-AD、AdRules 等第三方列表，每天自动更新
- **代理范围**：所有应用、只代理选中的，或排除选中的；「只代理选中的」一个应用都没选时，没有应用走代理；常用国内应用可以按类别一键勾选

**分组代理**

- 按地区、关键字或手动挑选把节点组成分组，让不同网站走不同分组，也可以直接用一个分组连接
- 四种选择方式：延迟最低、下载最快、按顺序（前面的节点恢复后自动换回）、手动选择
- 自动选择的分组也能固定一个节点：测试照常进行但不会自动切换，固定的节点连续两次测试失败时恢复自动选择
- 按间隔或每天定时测试，换网络后马上重测；WireGuard 和 WARP 成员同样参加测试

**订阅与节点**

- 支持 Base64、Clash、sing-box 格式的订阅；Clash 订阅的分组、规则和 DNS 可以一起转换，随订阅更新
- 一个订阅可以填多条链接，链接里可以带日期（`{yyyy}{mm}{dd}`）；更新时可以保留仍可用的旧节点；有来源没下载到时，它原来的节点先留着
- 节点可以收藏：更新订阅不丢，可以只看收藏
- 支持 Shadowsocks、VMess、VLESS（Reality）、Trojan、Hysteria、Hysteria2、TUIC、AnyTLS、NaiveProxy、Snell、WireGuard 和 AmneziaWG（导入 .conf 文件）、OpenVPN（导入 .ovpn 文件）等协议，以及链式代理；一键生成 Cloudflare WARP 节点
- 扫码、剪贴板、文件、点击分享链接导入
- 延迟测试、下载测速、解锁检测（Netflix、Disney+、YouTube Premium、ChatGPT、Gemini、TikTok）
- 节点前显示国旗，可以按可用、地区、协议筛选和搜索；长按拖动或按延迟、名称、地区排序
- 订阅专属 DNS、节点域名 DNS 和 DNS 复写，应对要求用自己 DNS 解析节点的机场
- 前置代理和落地代理：一个分组的节点先经前置节点连接，再经落地节点出去

**日常使用**

- 首页一屏看完：连接按钮、落地 IP、地区和所属网络（ASN）
- 通知栏实时网速和流量，可以直接断开、切换节点；快捷磁贴一键开关
- 用量页按天、按月和按节点统计流量；活动页显示每个连接命中的规则和出口节点，并按应用统计流量
- 断流监控：连接着却不通时记录经过，区分是节点、本地网络还是内核的问题；只是到节点的旧连接断了时自动重置
- 单进程、FakeIP，省电不折腾

**备份与同步**

- 密码加密的备份，和 Windows 版互相导入
- WebDAV 备份：立即备份、从云端恢复，或在改动后、每天自动备份
- 本机自动备份：每天保存一份，保留最近 7 份
- 局域网分享：手机和电脑、手机和手机之间直接传配置，扫码或配对码确认，内容加密

**其他**

- 应用内更新
- 浅色 / 深色主题、自定义主题色、双色主题、背景图片、玻璃效果
- 简体中文、繁體中文、English

所有功能的详细说明和常见问题见 [功能与常见问题](FEATURES.md)，每个版本的更新内容见 [Releases](https://github.com/Efah-Dev/NextBox-Android/releases)。

## 下载安装

在 [Releases](https://github.com/Efah-Dev/NextBox-Android/releases/latest) 下载对应架构的安装包，一般手机选 `arm64-v8a`：

| 文件 | 适用 |
|---|---|
| `NextBox-<版本>-arm64-v8a.apk` | 绝大多数手机 |
| `NextBox-<版本>-armeabi-v7a.apk` | 较老的 32 位手机 |
| `NextBox-<版本>-x86_64.apk` | 模拟器、x86 平板 |

需要 Android 10 及以上。可以直接覆盖安装旧版本，节点和设置都会保留。

## 上手

1. 「节点」页点右下角「+」，添加订阅、扫码，或从剪贴板导入分享链接。
2. 点一个节点选中它，可以先点右上角的闪电图标测一下。
3. 回到首页点连接按钮。第一次会请求 VPN 权限，Android 13 及以上还会询问通知权限（用来显示网速）。
4. 想让国内网站直连，打开首页的「绕过中国大陆」；只想让部分应用走代理，在「代理范围」里选「只代理选中的」并勾选应用（一个都不选，就没有应用走代理）。

电脑上已经在用 Windows 版？在手机的「设置 → 备份与恢复」里选「从电脑接收」，再在电脑的「设置 → 备份与安全」里点「发送到手机」，输入手机上显示的配对码，节点、规则和设置就都过来了。

## 交流

- Telegram 频道：[t.me/nextboxofficial](https://t.me/nextboxofficial)，发布新版本和使用说明
- 遇到问题或有建议，请提 [Issue](https://github.com/Efah-Dev/NextBox-Android/issues)

## 从源码编译

需要 Go 1.25+、Android SDK（Platform 36+）、Android NDK（r28+）、JDK 17+（用 Android Studio 自带的即可）。

```bash
git clone https://github.com/Efah-Dev/NextBox-Android.git
cd NextBox-Android
go install github.com/sagernet/gomobile/cmd/gomobile@v0.1.12
go install github.com/sagernet/gomobile/cmd/gobind@v0.1.12
powershell -ExecutionPolicy Bypass -File core/build-core.ps1        # 内核库 app/libs/libbox.aar
powershell -ExecutionPolicy Bypass -File build-apk.ps1 -Release     # APK
```

Linux / macOS 用 `bash core/build-core.sh` 和 `./gradlew assembleRelease`。正式版签名：在仓库根目录放 `keystore.properties`
（`storeFile`、`storePassword`、`keyAlias`、`keyPassword`），没有时使用调试密钥。

内核是 [NextBox-core](https://github.com/Efah-Dev/NextBox-core) 1.0.7：以 sing-box 1.15.0-beta.8 为基础，加上 XHTTP 传输、VLESS 加密、Mieru、Juicity、TrustTunnel、WARP over MASQUE 和 AmneziaWG。它通过 `core/go.mod` 里的 `replace` 固定在某一次提交上，编译标签为 `with_quic, with_utls, with_naive_outbound, with_wireguard, with_openvpn`（完整的一行见 `core/build-core.ps1`）。

<details>
<summary>目录结构</summary>

```
core/             把内核、nbcore、nbtest 编译成一个 AAR
  libbox/         App 看到的内核接口（内核自己的 libbox 在它后面）
  nextbox/        Go 模块：mobile/ 是给 App 用的接口（nbcore）；internal/ 是和 Windows 版
                  共用的代码（规则、配置生成、订阅、Clash 转换、备份格式），由 Windows 仓库的
                  scripts/sync-android.ps1 同步
  nbtest/         URL 延迟测试（进程内临时 sing-box 实例）、代理流量统计
app/src/main/java/dev/efah/nextbox/
  bg/             VPN / 代理服务、平台接口、通知、快捷磁贴
  data/           数据仓库（封装 nbcore）、本地设置、更新检查
  ui/             Jetpack Compose 界面、玻璃效果、多语言
docs/render/      README 主页图的源文件（HTML 绘制，用无头 Chrome / Edge 渲染）
```

</details>

## 致谢

NextBox 用到了这些开源项目，感谢它们的作者。

**内核与协议**

- [SagerNet/sing-box](https://github.com/SagerNet/sing-box)：代理内核的基础
- [XTLS/Xray-core](https://github.com/XTLS/Xray-core)：VLESS 加密和 XHTTP
- [enfein/mieru](https://github.com/enfein/mieru)、[juicity/juicity](https://github.com/juicity/juicity)、[TrustTunnel](https://github.com/TrustTunnel/TrustTunnel)：对应的协议
- [SagerNet/cronet-go](https://github.com/SagerNet/cronet-go)：NaiveProxy
- [Diniboy1123/usque](https://github.com/Diniboy1123/usque)：WARP MASQUE 的参考实现
- [SagerNet/sing-box-for-android](https://github.com/SagerNet/sing-box-for-android)：部分 Android 平台代码的参考；[SagerNet/gomobile](https://github.com/SagerNet/gomobile)：内核库的绑定

**规则数据**

- [SagerNet/sing-geosite](https://github.com/SagerNet/sing-geosite)、[sing-geoip](https://github.com/SagerNet/sing-geoip)：分流规则集
- 广告规则：[anti-AD](https://github.com/privacy-protection-tools/anti-ad.github.io)、[AdRules](https://github.com/Cats-Team/AdRules)、[217heidai/adblockfilters](https://github.com/217heidai/adblockfilters)、[秋风广告规则](https://github.com/TG-Twilight/AWAvenue-Ads-Rule)

**应用**

- [Jetpack Compose](https://developer.android.com/compose) 和 AndroidX：界面
- [ZXing](https://github.com/zxing/zxing)：二维码；[Simple Icons](https://github.com/simple-icons/simple-icons)：服务图标
- [gorilla/websocket](https://github.com/gorilla/websocket)、[smux](https://github.com/xtaci/smux)

**来源**

- [MatsuriDayo/nekoray](https://github.com/MatsuriDayo/nekoray)：NextBox 的原项目
- 由 Claude（Anthropic）协助开发

各组件的许可证见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 许可证

[GPL-3.0-or-later](LICENSE)。请在遵守所在国家或地区法律法规的前提下使用。
