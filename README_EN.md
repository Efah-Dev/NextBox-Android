<p align="center">
  <img src="docs/logo.png" width="120" alt="NextBox logo">
</p>

<h1 align="center">NextBox for Android</h1>

<p align="center">
  An Android proxy client built on sing-box, sharing its rules with the Windows app
</p>

<p align="center">
  <a href="https://github.com/Efah-Dev/NextBox-Android/releases/latest"><img src="https://img.shields.io/github/v/release/Efah-Dev/NextBox-Android?label=Release&color=f472b6" alt="Release"></a>
  <a href="https://github.com/Efah-Dev/NextBox-Android/releases"><img src="https://img.shields.io/github/downloads/Efah-Dev/NextBox-Android/total?label=Downloads&color=8b8cf8" alt="Downloads"></a>
  <img src="https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white" alt="Platform">
  <img src="https://img.shields.io/badge/NextBox--core-1.0.6-5B6678" alt="NextBox-core">
  <a href="https://t.me/nextboxofficial"><img src="https://img.shields.io/badge/Telegram-nextboxofficial-26A5E4?logo=telegram&logoColor=white" alt="Telegram"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-blue" alt="License"></a>
</p>

<p align="center">
  <a href="README.md">简体中文</a> · <b>English</b> · <a href="https://nextbox.efah.dev">Website</a> · <a href="https://t.me/nextboxofficial">Telegram channel</a> · <a href="https://github.com/Efah-Dev/NextBox-Android/releases/latest">Download</a> · <a href="https://github.com/Efah-Dev/NextBox">Windows</a>
</p>

<p align="center">
  <img src="docs/preview-en.png" alt="NextBox for Android home page and route path">
</p>

NextBox for Android shares its rules and config code with [NextBox for Windows](https://github.com/Efah-Dev/NextBox):
the same rules route the same way on your phone and your PC, encrypted backups move between them both ways, and the two can share straight over the local network.

> NextBox is an independent project, not affiliated with or endorsed by SagerNet / sing-box or MatsuriDayo / nekoray.

## Features

**Routing**

- **Route path**: ad blocking, bypassing mainland China, rules and rule sets in one order; long-press to drag, simple or detailed cards
- **Routing schemes**: the route path can be kept as several schemes, switched at the top of the Routing page; the rules a Clash subscription brings go into a scheme of their own
- **Try it**: type a URL or pick an app and see the step it stops at, and why; common sites and recent tries are one tap away
- **Rule sets**: domains, IPs, apps, site categories, IP regions and online rule sets grouped under one target; a target can be direct, the proxy, blocked, a policy group or a single node
- **Bypass mainland China**: built-in rules, nothing to download; a new installation resolves names through the proxy (*Remote DNS*), out of reach of DNS poisoning; *Smart resolve*, which sends Chinese sites to the nearest CDN, can be chosen instead
- **Ad blocking**: built-in rules that come with the app and work on a first start without network; or third-party lists such as anti-AD and AdRules, updated daily
- **Per-app proxy** (*Apps*): all apps, only the chosen ones, or all but the chosen ones; *Only selected* with no app chosen proxies no app; common Chinese apps can be ticked by category

**Policy groups**

- Group nodes by region, keyword or by hand, send different sites through different groups, or connect through a group directly
- Four ways to choose: lowest latency, fastest download, in order (an earlier node is used again once it recovers), or your pick
- Pin a node in an automatic group: tests go on, but the group no longer switches by itself; two failed tests of the pinned node in a row hand the choice back
- Tests run at an interval or at set times each day, and again right after the network changes; WireGuard and WARP members are tested like the others

**Subscriptions and nodes**

- Base64, Clash and sing-box subscriptions; a Clash subscription's groups, rules and DNS can come along and update with it
- A subscription can have several links, and a link can carry the date (`{yyyy}{mm}{dd}`); an update can keep old nodes that still work; when a source could not be downloaded, its earlier nodes are kept
- Favourite nodes: kept over updates, shown alone when wanted
- Shadowsocks, VMess, VLESS (Reality), Trojan, Hysteria, Hysteria2, TUIC, AnyTLS, NaiveProxy, Snell, WireGuard and AmneziaWG (import a .conf file), OpenVPN (import a .ovpn file) and more, plus proxy chains; Cloudflare WARP nodes with one tap
- Import by QR code, clipboard, file or a tapped share link
- Latency tests, download speed tests and unlock checks (Netflix, Disney+, YouTube Premium, ChatGPT, Gemini, TikTok)
- Flags in front of nodes; filter by availability, region and protocol, and search; long-press to reorder, or sort by latency, name or region
- Subscription DNS, node domain DNS and DNS overrides for providers that require their own DNS for their nodes
- Front and landing proxies: the nodes of a group connect through a front node first and go out through a landing node

**Every day**

- Home fits one screen: the connect button, exit IP, region and network (ASN)
- Live speed and traffic in the notification, where you can also disconnect or switch nodes; a quick settings tile
- Usage counts traffic by day, by month and by node; Activity shows the rule and exit node of every connection and the traffic of each app
- Stall monitor: when the connection is up but nothing gets through, it records what happened and tells node, local network and core apart; when only the old connections to the node went dead, they are reset automatically
- One process and FakeIP, light on the battery

**Backup and sync**

- Password-protected backups that move between Android and Windows
- WebDAV backups: back up now, restore from the cloud, or back up automatically after changes or daily
- Daily local backups, the last 7 kept
- LAN sharing: pass the configuration straight between phone and computer, or phone and phone, confirmed by QR code or pairing code and encrypted

**More**

- In-app updates
- Light and dark themes, your own accent color, two-color themes, a background picture, the glass effect
- Simplified Chinese, Traditional Chinese, English

Every feature in detail, and an FAQ, are in [Features and FAQ](FEATURES_EN.md); what changed in each version is in [Releases](https://github.com/Efah-Dev/NextBox-Android/releases).

## Download

Get the APK for your CPU from [Releases](https://github.com/Efah-Dev/NextBox-Android/releases/latest); most phones need `arm64-v8a`:

| File | For |
|---|---|
| `NextBox-<version>-arm64-v8a.apk` | almost all phones |
| `NextBox-<version>-armeabi-v7a.apk` | older 32-bit phones |
| `NextBox-<version>-x86_64.apk` | emulators, x86 tablets |

Android 10 or later. Installing over an older version keeps your nodes and settings.

## Getting started

1. On the Nodes page tap "+" to add a subscription, scan a QR code or import a share link from the clipboard.
2. Tap a node to select it; the bolt icon at the top tests the latency.
3. Go back to Home and tap the connect button. The first time Android asks for the VPN permission, and Android 13+ also for notifications (for the speed display).
4. To reach sites in mainland China directly, turn on "Bypass mainland China" on Home; to proxy only some apps, use *Apps → Only selected* on Home and tick the apps (with none ticked, no app uses the proxy).

Already using NextBox on Windows? Choose *Receive from computer* in *Settings → Backup and restore* on the phone, then *Send to phone* in *Settings → Backup & security* on the computer and enter the pairing code the phone shows: your nodes, rules and settings come across.

## Community

- Telegram channel: [t.me/nextboxofficial](https://t.me/nextboxofficial), for new releases and how-tos
- Problems and ideas go to [Issues](https://github.com/Efah-Dev/NextBox-Android/issues)

## Building from source

You need Go 1.25+, the Android SDK (platform 36+), the Android NDK (r28+) and JDK 17+ (the one in Android Studio is fine).

```bash
git clone https://github.com/Efah-Dev/NextBox-Android.git
cd NextBox-Android
go install github.com/sagernet/gomobile/cmd/gomobile@v0.1.12
go install github.com/sagernet/gomobile/cmd/gobind@v0.1.12
powershell -ExecutionPolicy Bypass -File core/build-core.ps1        # the core library app/libs/libbox.aar
powershell -ExecutionPolicy Bypass -File build-apk.ps1 -Release     # APKs
```

On Linux / macOS use `bash core/build-core.sh` and `./gradlew assembleRelease`. For release signing put a `keystore.properties`
(`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) in the repository root; without it the debug key is used.

The core is [NextBox-core](https://github.com/Efah-Dev/NextBox-core) 1.0.6: sing-box 1.15.0-beta.7 with the XHTTP transport, VLESS encryption, Mieru, Juicity, TrustTunnel, WARP over MASQUE and AmneziaWG added. It is pinned to one commit by the `replace` line in `core/go.mod` and built with the tags `with_quic, with_utls, with_naive_outbound, with_wireguard, with_openvpn` (the whole line is in `core/build-core.ps1`).

<details>
<summary>Layout</summary>

```
core/             builds the core, nbcore and nbtest into one AAR
  libbox/         what the app sees of the core (the core's own libbox is behind it)
  nextbox/        Go module: mobile/ is the API for the app (nbcore); internal/ is the code
                  shared with the Windows app (rules, config generation, subscriptions, Clash
                  conversion, backup format), copied by scripts/sync-android.ps1 in the Windows repo
  nbtest/         URL latency test (a temporary in-process sing-box), proxy traffic counting
app/src/main/java/dev/efah/nextbox/
  bg/             VPN / proxy service, platform interface, notification, quick tile
  data/           repository (wraps nbcore), local settings, update check
  ui/             Jetpack Compose UI, glass effect, translations
docs/render/      source of the README images (drawn in HTML, rendered with headless Chrome / Edge)
```

</details>

## Thanks

NextBox uses these open-source projects. Thanks to their authors.

**Core and protocols**

- [SagerNet/sing-box](https://github.com/SagerNet/sing-box): the base of the proxy core
- [XTLS/Xray-core](https://github.com/XTLS/Xray-core): VLESS encryption and XHTTP
- [enfein/mieru](https://github.com/enfein/mieru), [juicity/juicity](https://github.com/juicity/juicity), [TrustTunnel](https://github.com/TrustTunnel/TrustTunnel): their protocols
- [SagerNet/cronet-go](https://github.com/SagerNet/cronet-go): NaiveProxy
- [Diniboy1123/usque](https://github.com/Diniboy1123/usque): the reference for WARP over MASQUE
- [SagerNet/sing-box-for-android](https://github.com/SagerNet/sing-box-for-android): some Android platform code follows it; [SagerNet/gomobile](https://github.com/SagerNet/gomobile): the bindings of the core library

**Rule data**

- [SagerNet/sing-geosite](https://github.com/SagerNet/sing-geosite), [sing-geoip](https://github.com/SagerNet/sing-geoip): the routing rule sets
- Ad lists: [anti-AD](https://github.com/privacy-protection-tools/anti-ad.github.io), [AdRules](https://github.com/Cats-Team/AdRules), [217heidai/adblockfilters](https://github.com/217heidai/adblockfilters), [AWAvenue Ads Rule](https://github.com/TG-Twilight/AWAvenue-Ads-Rule)

**App**

- [Jetpack Compose](https://developer.android.com/compose) and AndroidX: the interface
- [ZXing](https://github.com/zxing/zxing): QR codes; [Simple Icons](https://github.com/simple-icons/simple-icons): service icons
- [gorilla/websocket](https://github.com/gorilla/websocket), [smux](https://github.com/xtaci/smux)

**Origin**

- [MatsuriDayo/nekoray](https://github.com/MatsuriDayo/nekoray): the project NextBox started from
- Developed with help from Claude (Anthropic)

Licenses of all components are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## License

[GPL-3.0-or-later](LICENSE). Use it in line with the laws where you live.
