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
  <img src="https://img.shields.io/badge/sing--box-1.14.9-5B6678" alt="sing-box">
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
the same rules route the same way on your phone and your PC, and encrypted backups move between them both ways.

> NextBox is an independent project, not affiliated with or endorsed by SagerNet / sing-box or MatsuriDayo / nekoray.

## What's new in 2.5.0

**New**

- A node can be fixed in a policy group: automatic groups let you pick a member; tests go on but the group no longer switches by itself. "Back to automatic", or two failed tests of the fixed node in a row, lets the group pick again
- LAN sharing: Settings → Backup and restore shares to a computer or receives from one (the computer enters the code the phone shows), or scans to receive from another phone; the node page's scanner recognises share codes too
- WebDAV backups: back up now, restore from the server, or back up automatically after changes or daily; backups can be encrypted and work on phone and computer alike
- Daily local backup: one is saved the first time NextBox runs each day; the last 7 are kept and can be restored or deleted
- "Delete dead nodes" in the subscription menu: shows which go first, and can keep them out of later updates
- A choice of notification style: standard (the speed shows even folded) or the two-line card
- Common services show their icons
- The node page keeps each group's search and opens the group or policy groups seen last

**Improvements**

- sing-box core updated to 1.14.9
- The settings page and every page under it use grouped panels, without hairlines; coming back from a page keeps the place
- "Detailed" route cards: the target at the bottom left changes in place, the step's own choice sits at the bottom right (ad list, resolving)
- The route tester offers common sites and the recent ones, one tap each
- A long press on a policy group card opens its settings; multi-select is in the top-right menu
- Node cards are aligned: the flag in a column of its own, latency and speed right-aligned
- The theme swatches are centred; the add menu's spacing is even
- Node regions cover every country and region (the EU, Estonia and more), and lower-case codes are recognised; the EU flag is drawn when the system lacks it
- Telegram rules also match Telegram's own IP ranges
- mieru nodes say on import that the core does not support them

**Fixes**

- WeChat and QQ calls could not hear the other side with the VPN on: UDP answers from other addresses are now taken
- The core did not start when a DNS server such as the direct DNS was written as a name; its address now comes from a DNS override, else a built-in bootstrap DNS
- A long press on a card showed a grey square around the rounded card
- Going back while picking left the page; it now leaves picking first
- "No blur" could not be chosen for the background picture

## What's new in 2.4.4

**New**

- Background picture: Settings → Background picture sets a picture behind the app, with see-through cards; card opacity and blur are adjustable
- The proxy scope and app pickers copy package names and import them from the clipboard
- The node list shows the transport and encryption after the protocol (such as `WS · TLS`, `Reality`)

**Improvements**

- Settings are laid out anew: the common ones as tiles at the top, the entries with coloured icons
- An unfolded policy group lists its nodes one a row, with the full name, protocol, download speed and latency
- "Everything else" and rule targets are picked on a page of their own, grouped into basic targets, policy groups and one node, searchable when there are many groups
- The direct DNS is a choice of encrypted DNS, the system DNS or a custom server
- A node whose address cannot be resolved shows "Lookup failed" instead of a timeout

**Fixes**

- Policy groups start with the fastest node of the last test and test once right after connecting; before, they waited for the next scheduled test
- "Cannot resolve the node address" is only shown for the node in use; before, any policy group member that failed to resolve brought it up
- The "Everything else" sheet jerked while scrolling when it had many choices

## What's new in 2.4.3

**Fixes**

- Some airports' nodes could not connect on some home broadband networks (the node address could not be resolved, or every test timed out), while they worked in other clients and on mobile data: the direct DNS was plain DNS (223.5.5.5), and some broadband networks intercept plain DNS queries and block the node names of some airports. The direct DNS is now AliDNS over HTTPS (`https://223.5.5.5/dns-query`) by default, and it also resolves the node names, which can no longer be intercepted; settings that still had the old default move to it on upgrade, a server you chose stays
- The DNS a subscription names in its config (Clash `proxy-server-nameserver`, or `nameserver` without it) now resolves that subscription's node addresses by itself, and the addresses its `hosts` give its nodes apply, as in Clash clients; it can be turned off in Subscription DNS
- The subscription User-Agent no longer names sing-box: some airports then sent a config written for their own sing-box version, which the core does not accept. Subscriptions are now fetched in the Clash Meta format; a custom User-Agent stays
- Subscriptions sent gzip or zlib compressed without saying so are read
- Nodes of a Clash subscription that dial through another node (`dialer-proxy`) and `relay` groups now connect as chain proxies; before, they connected to the exit server directly, which usually failed
- A subscription's `proxy-providers` apply `override` (name prefix and suffix, skipping certificate verification, UDP, relaying, Hysteria bandwidth) and `exclude-type`

**Improvements**

- Policy groups can use "In order": the first node in the list that works, moving back when an earlier one recovers, as a Clash fallback group; fallback groups of a Clash subscription become this
- TCP keep-alive starts after 15 seconds idle and repeats every 30 (5 minutes and 75 seconds before), so long connections on mobile networks are cut and delayed less
- When Clash rules are imported, mrs rule-sets of MetaCubeX's database use the .srs of the same source; `DST-PORT`, `NETWORK`, `SRC-IP-CIDR`, `DOMAIN-WILDCARD` and `PROCESS-PATH` are converted, and rules gain Port, Network and Source IP
- The latency test timeout is 8 seconds by default (5 before, which failed nodes with slow handshakes); a custom timeout stays

## What's new in 2.4.2

**New**

- Policy groups can pick the node that downloads fastest ("Fastest download"): the latency of every node is tested first, then the download speed of the few with the lowest latency (5 by default), and the fastest is used. It moves only to a node more than 20% faster, and at once when the current one stops working. The editor shows how much traffic a test uses at most
- Policy groups can test at fixed times each day (for example 21:00; several times allowed), not only every few minutes; "Fastest" is now called "Lowest latency"

**Improved**

- Policy group cards fold: folded, they show only the node in use, how many nodes there are, how many work and the lowest latency, so many nodes no longer make the page long

**Fixes**

- Some Trojan nodes (and VLESS, VMess and other TLS nodes) could not connect, though other clients used them: the subscription named the browser fingerprint by the uTLS library's own name (like `fp=hellochrome_120`), and the core, which knows only names like `chrome` and `firefox`, refused to load the config. Such names are now turned into the core's, also for nodes already imported, without importing them again
- Every node of a subscription served as a sing-box config (as servers often do when the User-Agent says sing-box) timed out: the nodes named a DNS server of that config (`domain_resolver`), which NextBox's config does not have, so the core refused to load it. It is now left out, and NextBox's own DNS resolves the nodes' server names, also for nodes already imported
- Tapping Fastest latency or Fastest download on the group card of the node page did not sort
- Check for updates never told of a new version: it ran only when the app's process started, and the VPN keeps the process running. It now runs when you come back to the app (at most every 6 hours), daily while connected, and again after connecting when a check failed; on by default for new installs. A new version shows a dot on Settings → About

## What's new in 2.4.1

**Fixes**

- Some Hysteria2 nodes (and Hysteria, TUIC) could not connect and timed out in tests: the subscription gave them a browser fingerprint (uTLS), which the core does not support over QUIC, so every connection failed. It is now left out on import, and for nodes already imported when the config is made, without importing them again
- Nodes whose server is trusted by a certificate pin (Clash `fingerprint`, Hysteria2 `pinSHA256`) could not connect: they mostly use self-signed certificates, and the core can only pin a certificate's public key, which the pin cannot be turned into. Such nodes now skip the certificate check, as with "skip certificate verification"; update the subscription once for it to apply
- Trojan and VLESS nodes without an SNI (common for WebSocket nodes behind a CDN) could not connect: TLS used the server address instead of the site's name. As with VMess, the transport's Host is now used when there is no SNI
- HTTPUpgrade nodes of Clash subscriptions written as `ws-opts: v2ray-http-upgrade` were taken for WebSocket and could not connect
- Some nodes stopped the whole core from starting (connecting failed, tests gave errors): NaiveProxy nodes with TLS options NaiveProxy does not take, Hysteria2 nodes with an obfs but no obfs password, Xray's form of the Vision flow (`xtls-rprx-vision-udp443`), and other names of Shadowsocks methods (like `chacha20-poly1305` or `AEAD_AES_128_GCM`). They are now put right on import, and for nodes already imported when the config is made
- Hysteria 1 share links (`hysteria://`) can be imported; TUIC's `reduce-rtt` and `disable-sni` and Shadowsocks' `udp-over-tcp` of Clash subscriptions now apply
- Nodes the core does not support (TUIC v4, Hysteria over FakeTCP, unknown Shadowsocks methods) say why when imported, instead of failing after import

## What's new in 2.4.0

**New**

- "Bypass mainland China" has a smart resolve, now the default: a site on neither list is looked up with the direct DNS first and its answer kept when it is in mainland China (the CDN node nearest to you), else the remote DNS answers through the proxy
- Activity has a Usage tab: the memory and CPU NextBox itself uses (the interface, VPN and core run in one process), with the last minute as a chart, the connections and the core goroutines
- In-app update: when a new version is found it asks first, downloads to Download/NextBox (with progress, can be cancelled), offers to install it, and shows what changed afterwards
- Unlock check: whether a node can use Netflix, Disney+, YouTube Premium, ChatGPT, Gemini and TikTok, from the long-press menu of a node or for a whole group
- Create a Cloudflare WARP node with one click (it takes the place of manual entry in Add)
- Snell nodes (v4, v5 and v6), also from the Snell lines of a Surge config; a single sing-box outbound pasted as JSON is imported as a node
- A rule or rule set can send its traffic to one node
- "Block ads" can use other lists: anti-AD, AdRules, 217heidai (full or lite) and AWAvenue; a third-party list downloads in the background after connecting and updates once a day
- Activity has an Apps tab: the traffic of each app for this connection or today; tap one to see its connections
- The group menu has a subscription QR code; the QR window has the logo in the middle and can save the image or share it
- The long-press menu of a node can test its download speed
- A policy group card tests the latency and download speed of its own nodes: tap "Lowest latency" or "Fastest download" to sort, the icon in the tile to test; its nodes show their download speed too
- Usage and expiry entries of a subscription are marked "Info": they cannot be selected and are left out of tests
- "Edit subscription" has a node domain DNS: the DNS that looks up only this subscription's node addresses, for providers that require their own DNS; other subscriptions and sites keep the direct DNS
- When a node address cannot be looked up with the direct DNS, a hint says so and opens the subscription's edit dialog
- The DNS override list shows how many nodes each override also resolves, and the editor shows it as you type

**Improved**

- sing-box 1.14.7
- The group card: tap "Lowest latency" or "Fastest download" to sort (low to high or high to low, then back to the default order); page dots show where you are; swiping no longer clips its edges; long-press the group name for the group menu
- Sorting: "By latency" moved onto the group card and download speed was added; "By name" sorts numbers in names by value
- The long-press menus of nodes and of the group card open where the finger is, in one go: to the lower right, to the left on the right half of the screen, above the finger when there is no room below, and clear of the screen edges and system bars
- The long-press menu of a node no longer has "Copy share link": the QR code window has "Copy link"
- The quick settings tile shows "Connecting…" at once, long-press opens the app, and when the system does not let it start the connection the app opens and connects
- The notification shows two lines also where the system folds it (vivo and others): the node, then the speed and today's traffic
- Changing the apps of the proxy scope while connected sets the VPN up again, and changing the routing closes old connections so they reconnect under the new rules
- Proxy scope opens at once: the app list is kept and refreshed in the background; app presets are folded by default
- A new About page with the logo, version and update check; Usage and Activity have a gradient header
- Switching the rule cards between Simple and Detailed animates both ways (the steps below now follow a card that gets shorter smoothly); "Try it" lights up the steps one by one down to the one that takes the site
- Long values in settings rows no longer break the layout; the home chart has legend dots
- Glass effects are off for new installs (an existing install keeps its setting)
- "Country" is now "Region" everywhere
- Backups keep the rules that point to policy groups or single nodes pointing to the right ones after an import
- DNS overrides now also resolve node addresses, before the subscription's own DNS; a node address is always looked up directly, even when the override goes through the proxy
- The latency and speed tests resolve node addresses the same way as the connection; nodes with their own DNS get a URL test instead of a TCP test
- Each hop of a chain proxy uses the DNS of its own subscription
- Adding a Clash subscription takes only its DNS for node addresses by default; its remote DNS is a separate choice, off by default. Subscriptions already using it are unchanged

**Fixed**

- Changing the proxy scope while connected did not take effect
- The quick settings tile sometimes did nothing after the app had been cleared from memory
- WireGuard nodes could not start with the current core (sing-box 1.13 and later need them as endpoints)
- The home chart line could dip below its baseline
- With a subscription's own remote DNS, sites that DNS did not know (NXDOMAIN) could not be opened at all: the lookup before routing now uses the global remote DNS

2.3.4 brought the download speed test, the group card, a new node search and app presets for the proxy scope. See [Releases](https://github.com/Efah-Dev/NextBox-Android/releases) for the full history.

Every release is on the [Releases](https://github.com/Efah-Dev/NextBox-Android/releases) page.

## Features

**Routing**

- The route path: ad blocking, bypassing mainland China, rules and rule sets in one order you can drag around
- "Try it": type a URL or pick an app and see the step that catches it
- Rule sets: domains, IPs, apps, site categories, IP regions and online rule sets grouped under one target
- Per-app proxy: all apps, only the chosen ones, or all but the chosen ones
- Policy groups by region, keyword or hand-picked, using the fastest node or a chosen one

**Subscriptions and nodes**

- Base64, Clash and sing-box subscriptions; a Clash subscription's groups, rules and DNS can come along
- Import by QR code, clipboard or a tapped share link
- Latency tests, with sorting by latency afterwards; long-press to reorder
- A subscription's own DNS server is used for its nodes only
- When a provider requires its own DNS for its nodes, set the node domain DNS in "Edit subscription"; other subscriptions and sites are not affected. DNS overrides also apply to node addresses and show how many nodes they cover

**Every day**

- Home fits one screen: the connect button, exit IP, region and network (ASN)
- Check whether a node unlocks Netflix, ChatGPT and more; Activity counts the traffic of each app
- In-app updates, WARP nodes with one click
- Live speed and traffic in the notification, a quick settings tile
- One process and FakeIP, light on the battery
- Password-protected backups that move between Android and Windows

The full list and an FAQ are in [Features and FAQ](FEATURES_EN.md).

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
4. To reach sites in mainland China directly, turn on "Bypass mainland China" on Home; to proxy only some apps, use *Apps → Only selected* on Home.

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

sing-box is the official module `github.com/sagernet/sing-box v1.14.9`, unchanged, built with the tags `with_gvisor, with_quic, with_utls, with_naive_outbound, with_wireguard`.

<details>
<summary>Layout</summary>

```
core/             builds sing-box libbox, nbcore and nbtest into one AAR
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

- [SagerNet/sing-box](https://github.com/SagerNet/sing-box), the proxy core; some Android platform code follows [sing-box-for-android](https://github.com/SagerNet/sing-box-for-android)
- [MatsuriDayo/nekoray](https://github.com/MatsuriDayo/nekoray), the project NextBox started from
- [SagerNet/sing-geosite](https://github.com/SagerNet/sing-geosite) and [sing-geoip](https://github.com/SagerNet/sing-geoip), the rule sets
- Developed with help from Claude (Anthropic)

Licenses of all components are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## License

[GPL-3.0-or-later](LICENSE). Use it in line with the laws where you live.
