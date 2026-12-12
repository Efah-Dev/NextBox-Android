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
  <img src="https://img.shields.io/badge/sing--box-1.14.9-5B6678" alt="sing-box">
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
同样的规则在手机和电脑上分流结果一致，加密备份可以两边互相导入。

> NextBox 是独立项目，与 SagerNet / sing-box 以及 MatsuriDayo / nekoray 没有隶属或背书关系。

## 2.5.0 更新

**新功能**

- 分组代理里可以固定一个节点：自动选择的分组也能点选节点，测试照常进行但不会自动切换；点「恢复自动」或固定的节点连续两次测试失败时恢复自动选择
- 局域网分享：「设置 → 备份与恢复」可以分享到电脑、从电脑接收（电脑输入手机显示的配对码），也可以扫码接收另一台手机的分享；节点页的扫码也能识别分享码
- WebDAV 备份：可以立即备份、从云端恢复，也可以在改动后或每天自动备份；备份可加密，手机和电脑通用
- 本机自动备份：每天第一次运行时保存一份，保留最近 7 份，可以恢复或删除
- 订阅菜单新增「删除失效节点」：先显示将删除哪些节点，可选择更新订阅后不再导入
- 通知样式可选：标准（折叠时也显示网速）或双行卡片
- 常用服务显示服务图标
- 节点页每个分组的搜索词会保留，重开后回到上次查看的分组或分组代理

**改进**

- sing-box 内核更新到 1.14.9
- 设置页及其各个子页面改为分组面板样式，选项之间不再用细线分隔；从子页面返回时停在原来的位置
- 分流规则的「详细」模式：卡片左下角直接切换去向，右下角是这一步的选项（广告规则来源、解析方式等）
- 「试一试」加入常用网址和最近记录，一点即测
- 长按分组代理卡片打开它的设置，多选改从右上角菜单进入
- 节点卡片重新对齐：国旗单独一列，延迟和速度右对齐
- 主题色板居中显示；添加菜单的间距统一
- 节点地区识别覆盖所有国家和地区（新增欧盟、爱沙尼亚等），小写代码也能识别；系统缺少欧盟旗帜时由应用绘制
- Telegram 规则同时匹配 Telegram 官方 IP 段
- mieru 节点导入时说明内核不支持

**修复**

- 开代理后微信、QQ 语音听不到对方：VPN 现在接收从其他地址回来的 UDP 数据
- 直连 DNS 等 DNS 服务器写成域名时内核无法启动；现在先用 DNS 复写里的 IP，没有时用内置引导 DNS 解析
- 长按卡片时，圆角卡片外多出一块灰色方块
- 多选时侧滑返回直接离开页面；现在先退出多选
- 背景图片的模糊程度选不中「不模糊」

## 2.4.4 更新

**新功能**

- 背景图片：「设置 → 背景图片」可以选一张图片作为背景，卡片变为半透明；可调卡片不透明度和背景模糊
- 代理范围和选择应用的页面可以复制、从剪贴板导入应用包名
- 节点列表在协议后显示传输方式和加密（如 `WS · TLS`、`Reality`）

**改进**

- 设置页重新排版：常用设置放在顶部，入口使用彩色图标
- 分组代理展开后逐行显示节点，名称完整，并显示协议、下载速度和延迟
- 「其余流量」和规则的去向改为独立页面，按基本、分组代理、指定节点分组，分组较多时可搜索
- 直连 DNS 改为「加密 DNS / 系统 DNS / 自定义」三选一
- 节点地址解析失败时，节点显示「解析失败」而不是「超时」

**修复**

- 分组代理连接后先用上次测出的最快节点，并立即测试一次；此前要等到下一个测试时间
- 「无法解析节点地址」只针对正在使用的节点提示；此前分组代理中任一成员解析失败都会弹出
- 「其余流量」选项较多时，弹窗滑动会上下抖动

## 2.4.3 更新

**修复**

- 部分机场的节点在某些宽带下连不上（提示无法解析节点地址，或测速全部超时），在其他客户端和移动数据下正常：直连 DNS 原来是普通 DNS（223.5.5.5），有的宽带会拦截普通 DNS 查询，并屏蔽部分机场的节点域名。现在直连 DNS 默认改用阿里 DNS 的加密地址（`https://223.5.5.5/dns-query`），节点域名也由它解析，不会被拦截；仍在用原默认值的设置升级后自动改过来，自己填过的保持不变
- 订阅在配置中指定的 DNS（Clash 的 `proxy-server-nameserver`，没有时为 `nameserver`）现在自动用于解析该订阅的节点地址，`hosts` 中为节点写明的地址也会生效，与 Clash 客户端一致；不需要时可在「订阅专属 DNS」中关闭
- 下载订阅的 User-Agent 不再包含 sing-box：部分机场据此下发按其自身 sing-box 版本编写的配置，与内核不兼容。现在统一获取 Clash Meta 格式；自定义的 User-Agent 不变
- 支持未声明压缩方式的 gzip / zlib 订阅内容
- Clash 订阅中经其他节点中转的节点（`dialer-proxy`）和 `relay` 组现在按链式代理连接；此前会直接连接落地服务器，通常连不上
- 订阅的 `proxy-providers` 支持 `override`（名称前后缀、跳过证书验证、UDP、中转、Hysteria 带宽）和 `exclude-type`

**改进**

- 分组代理新增「按顺序」：使用排在最前、可用的节点，前面的节点恢复后自动换回，与 Clash 的 fallback 组一致；导入 Clash 订阅时 fallback 组对应此方式
- TCP 保活改为空闲 15 秒后开始、每 30 秒一次（原为 5 分钟、75 秒），减少移动网络下长连接被断开、消息延迟
- 导入 Clash 规则时，MetaCubeX 规则库的 mrs 规则集自动换用同一来源的 .srs；支持 `DST-PORT`、`NETWORK`、`SRC-IP-CIDR`、`DOMAIN-WILDCARD`、`PROCESS-PATH`，分流规则新增「端口」「网络协议」「来源 IP」
- 测速超时默认 8 秒（原 5 秒，握手较慢的节点会被误判为超时）；自定义的超时时间不变

## 2.4.2 更新

**新功能**

- 分组代理新增「下载最快」：先测全部节点的延迟，再对延迟最低的几个（默认 5 个）测下载速度，用最快的一个；新节点要比正在用的快 20% 以上才切换，正在用的节点不可用时立即换掉。编辑页会写出每次最多用多少流量
- 分组代理可以「每天定时」测试（例如每天 21:00，可以加多个时间点），不只是按间隔；「自动选最快」改名为「延迟最低」

**改进**

- 分组代理卡片可以折叠：收起时只显示正在用的节点、节点数、可用数和最快延迟，页面不会因为节点多而很长

**修复**

- 部分 Trojan 节点（以及 VLESS、VMess 等走 TLS 的节点）连不上，在其他客户端正常：订阅用 uTLS 库的原名写浏览器指纹（如 `fp=hellochrome_120`），内核只认 `chrome`、`firefox` 这类名字，不认识的指纹会让内核加载配置失败。现在自动换算成内核的名字，已经导入的节点生成配置时也会换算，不用重新导入
- 以 sing-box 配置格式下发的订阅（服务器按 User-Agent 识别出 sing-box 时常这样做），所有节点都超时：节点带着订阅自己 DNS 服务器的名字（`domain_resolver`），NextBox 的配置里没有这个服务器，内核加载配置失败。现在导入时去掉，节点的域名改由 NextBox 自己的 DNS 解析，已经导入的节点也一样
- 节点页组卡片上点「最快延迟」「最快下载」排序失效
- 「自动检查更新」一直不提示新版本：之前只在 App 进程启动时检查一次，而 VPN 会让进程一直运行。现在每次回到 App 时检查（最多每 6 小时一次），连接期间每天检查一次，没连接时检查失败会在连接后补查；新装默认打开。有新版本时「设置 → 关于」显示红点

## 2.4.1 更新

**修复**

- 部分 Hysteria2 节点（以及 Hysteria、TUIC）连不上、测速超时：订阅给这些节点带了浏览器指纹（uTLS），而它们走 QUIC，内核不支持，每个连接都会失败。现在导入时去掉，已经导入的节点生成配置时也会去掉，不用重新导入
- 用证书指纹认证服务器的节点（Clash 的 `fingerprint`、Hysteria2 的 `pinSHA256`）连不上：这类节点多是自签证书，内核只能按公钥固定证书，换算不了。现在这类节点不检查证书，和「跳过证书验证」一样；更新一次订阅即可生效
- 没写 SNI 的 Trojan、VLESS 节点（常见于经 CDN 中转的 WebSocket 节点）连不上：TLS 用了服务器地址而不是网站域名。现在和 VMess 一样，没有 SNI 时用传输层的 Host
- Clash 订阅里写成 `ws-opts: v2ray-http-upgrade` 的 HTTPUpgrade 节点被当成 WebSocket，连不上
- 一些节点会让内核整个启动失败（连接失败、测速报错）：带了 NaiveProxy 不支持的 TLS 选项的 NaiveProxy 节点、没有混淆密码的 Hysteria2 节点、Xray 写法的 Vision 流控（`xtls-rprx-vision-udp443`）、Shadowsocks 加密方式的别名（如 `chacha20-poly1305`、`AEAD_AES_128_GCM`）。现在导入时自动改正，已经导入的节点生成配置时也会改正
- 支持导入 Hysteria 1 分享链接（`hysteria://`）；Clash 订阅里 TUIC 的 `reduce-rtt`、`disable-sni` 和 Shadowsocks 的 `udp-over-tcp` 现在生效
- 内核不支持的节点（TUIC v4、走 FakeTCP 的 Hysteria、未知的 Shadowsocks 加密方式）导入时说明原因，不再导入后才连不上

## 2.4.0 更新

**新增**

- 「绕过中国大陆」新增「智能解析」并设为默认：不在名单里的网站先用直连 DNS 解析，结果是国内地址就直接用（连到离你最近的 CDN 节点），否则改用远程 DNS 经代理解析
- 活动页新增「占用」：NextBox 自身的内存和 CPU 占用（界面、VPN 和内核在同一个进程里），附最近 1 分钟的曲线、连接数和内核协程数
- 应用内更新：发现新版本先询问，下载到 Download/NextBox（显示进度、可以取消），下载完提示安装，更新后显示新版本说明
- 解锁检测：检测节点能否使用 Netflix、Disney+、YouTube Premium、ChatGPT、Gemini 和 TikTok，可以在节点长按菜单里检测，也可以整组检测
- 一键生成 Cloudflare WARP 节点（「添加」里代替了手动填写）
- 支持 Snell 节点（v4、v5、v6），也能导入 Surge 配置里的 Snell 行；粘贴单个 sing-box 出站 JSON 也能导入为节点
- 规则和规则集的去向可以选单个节点
- 「屏蔽广告」可以换规则来源：anti-AD、AdRules、217heidai（完整或精简版）、秋风广告规则；第三方列表连接后在后台下载、每天更新
- 活动页新增「应用」：每个应用本次连接和今天用了多少流量，点一个应用查看它的连接
- 分组菜单新增「订阅二维码」；二维码窗口重新排版，中间带 Logo，可以保存图片和分享
- 节点长按菜单新增「测下载速度」
- 分组代理卡片可以单独测这一组节点的延迟和下载速度：点「最快延迟」「最快下载」排序，点格子里的图标测试；节点旁也显示下载速度
- 订阅里的剩余流量、到期时间等条目标为「信息」，不能选中，也不参与测试
- 「编辑订阅」新增「节点域名 DNS」：只用来解析这个订阅的节点地址，适合要求用自己 DNS 的机场；其他订阅和网站仍用直连 DNS
- 节点地址用直连 DNS 解析失败时会提示原因，点「设置」直接打开这个订阅的编辑对话框
- DNS 复写列表显示每条覆写命中多少个节点，编辑时实时显示

**改进**

- sing-box 内核更新到 1.14.7
- 分组卡片：点「最快延迟」「最快下载」排序（延迟从低到高、速度从高到低，再点回到默认顺序）；底部圆点显示当前位置；左右滑动时边缘不再被裁掉；长按分组名打开分组菜单
- 排序：按延迟改到分组卡片上，新增按下载速度；「按名称」的说明简化为「名称里的数字按大小排」
- 节点和分组卡片的长按菜单从手指处弹出，一次到位不再跳动：默认在手指右下方，在屏幕右半边就向左展开，下面放不下就放到上方，并避开屏幕边缘和状态栏
- 节点长按菜单去掉「复制分享链接」，二维码窗口里已有「复制链接」
- 快捷开关点按后立即显示「正在连接…」，长按打开 App；系统不让它直接连接时，会打开 App 连接
- 通知栏在被系统折叠时（如 vivo）也显示两行：节点，以及网速和今日流量
- 连接中修改代理范围会重新建立 VPN；修改分流后旧连接会断开重连，按新规则走
- 代理范围不再每次都转圈：应用列表会缓存，后台刷新；常用应用预设默认收起
- 「关于」页重新设计，顶部显示 Logo、版本和检查更新；用量页和活动页顶部改为渐变
- 规则卡片在「简约」「详细」之间切换有过渡动画，从详细切回简约时下面的步骤也平滑上移；「试一试」的步骤逐个点亮，停在命中的那一步
- 设置里很长的数值不再撑乱布局；首页图表的上传、下载旁加了图例圆点
- 新安装默认关闭玻璃效果（已安装的保持原设置）
- 界面里的「国家」统一改为「地区」
- 导入备份后，指向分组代理或单个节点的规则对应正确
- DNS 复写现在也用来解析节点地址，优先于订阅专属 DNS；解析节点地址时总是直接查询，即使这条覆写设了经代理
- 测延迟和测下载速度解析节点地址的方式和连接时一致；有专属 DNS 的节点改用 URL 测试，不用 TCP 测试
- 链式代理的每一跳使用它所在订阅的 DNS
- 导入 Clash 订阅时默认只使用它解析节点地址的 DNS；它的远程 DNS 改为单独的选项，默认不勾选。已经在用的订阅不变

**修复**

- 连接中修改代理范围不生效
- App 被清理后台后，快捷开关有时点了没反应
- WireGuard 节点在当前内核上无法启动（sing-box 1.13 起需要写成 endpoint）
- 首页图表的曲线会穿过底线
- 使用订阅专属远程 DNS 时，那个 DNS 不认识的网站（NXDOMAIN）完全打不开；分流前的查询现在改用全局远程 DNS

2.3.4 加入了下载测速、分组卡片、新的节点搜索和代理范围的常用应用预设。完整记录见 [Releases](https://github.com/Efah-Dev/NextBox-Android/releases)。

## 功能

**分流**

- 路由路径：屏蔽广告、绕过中国大陆、规则和规则集按顺序排列，拖动即可调整
- 「试一试」：输入网址或选一个应用，看它在哪一步被接住
- 规则集：域名、IP、应用、网站分类、IP 归属地和网上的规则集归到一起，统一指定去向
- 代理范围：所有应用、只代理选中的，或排除选中的
- 分组代理：按地区、关键字或手动挑选，自动选最快或手动指定

**订阅与节点**

- Base64、Clash、sing-box 格式的订阅；Clash 订阅的分组、规则和 DNS 可以一起转换
- 扫码、剪贴板、点击分享链接导入
- 延迟测试，测完可以按延迟排序；长按拖动排序
- 订阅自带的专属 DNS 只用于它自己的节点
- 机场要求用自己的 DNS 解析节点时，在「编辑订阅」里填「节点域名 DNS」即可，不影响其他订阅和网站；DNS 复写也对节点地址生效，并显示命中几个节点

**日常使用**

- 首页一屏看完：连接按钮、落地 IP、地区和所属网络（ASN）
- 检测节点能否解锁 Netflix、ChatGPT 等服务；活动页按应用统计流量
- 应用内更新，一键生成 WARP 节点
- 通知栏实时网速和流量，快捷磁贴一键开关
- 单进程、FakeIP，省电不折腾
- 密码加密的备份，和 Windows 版互相导入

所有功能和常见问题见 [功能与常见问题](FEATURES.md)。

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
4. 想让国内网站直连，打开首页的「绕过中国大陆」；只想让部分应用走代理，在「代理范围」里选「只代理选中的」。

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

sing-box 直接使用官方模块 `github.com/sagernet/sing-box v1.14.9`，没有修改，编译标签为 `with_gvisor, with_quic, with_utls, with_naive_outbound, with_wireguard`。

<details>
<summary>目录结构</summary>

```
core/             把 sing-box libbox、nbcore、nbtest 编译成一个 AAR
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

- [SagerNet/sing-box](https://github.com/SagerNet/sing-box)：代理内核；部分 Android 平台代码参考了 [sing-box-for-android](https://github.com/SagerNet/sing-box-for-android)
- [MatsuriDayo/nekoray](https://github.com/MatsuriDayo/nekoray)：NextBox 的原项目
- [SagerNet/sing-geosite](https://github.com/SagerNet/sing-geosite)、[sing-geoip](https://github.com/SagerNet/sing-geoip)：规则集
- 由 Claude（Anthropic）协助开发

各组件的许可证见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 许可证

[GPL-3.0-or-later](LICENSE)。请在遵守所在国家或地区法律法规的前提下使用。
