# NextBox for Android: features and FAQ

[Back to README](README_EN.md) · [简体中文](FEATURES.md)

- [Features](#features)
- [FAQ](#faq)
- [Known issues](#known-issues)
- [What each version added](#what-each-version-added)

## Features

### Nodes and subscriptions

- **Protocols**: Shadowsocks (incl. obfs, v2ray-plugin, ShadowTLS and Clash.Meta's gost-plugin), VMess, VLESS (incl. Reality / Vision), Trojan, Hysteria, Hysteria2, TUIC, AnyTLS, NaiveProxy (HTTPS and QUIC), Snell (v4, v5, v6), WireGuard, AmneziaWG (with the options of AmneziaWG 3; like WireGuard, it can be imported from a .conf file), OpenVPN (import a .ovpn file), Mieru, Juicity, TrustTunnel, SOCKS, HTTP; chain proxies; a Cloudflare WARP node can be created with one tap
- **Subscriptions**: Base64 link lists, Clash / Clash.Meta YAML, sing-box JSON; a Clash subscription's proxy-providers are downloaded too; used traffic and expiry date; automatic updates, in the background while you keep working. Updates keep your order and add new nodes at the end; when a source could not be downloaded, its earlier nodes are kept and the subscription says "Read only in part"; a node of your own is not taken over by a subscription's node of the same name on another server
- **Clash conversion**: the groups of a subscription become policy groups, its rules become rule sets (one per target), its DNS settings DNS overrides; you tick what to take the first time (rules are off by default), and it follows every update. *Groups and rules of the subscription* in the group menu (long-press a group) chooses again
- **Subscription DNS**: when a subscription names its provider's own DNS servers, the import offers them; they are used only for that subscription's nodes. Switch them per subscription in *Settings → Advanced → DNS → Subscription DNS*
- **Import**: QR codes, the clipboard, files, share links opened from other apps (confirmed first); `clash://` and `sing-box://` links too; when nodes are not imported, it lists which ones and why
- **Nodes**: form or JSON editing (WireGuard and WARP nodes can be edited and renamed too; when a node the connection uses is edited, deleted or changed by a subscription update, NextBox reconnects by itself), search, multi-select delete, test and copying share links, QR sharing; remove duplicates; flags before node names, protocol and server address below them; long-press and drag to reorder, or sort by default order, latency, name, protocol or region (the subscription card switches the direction); long-press the add button to test the nodes listed; in multi-select mode, long-press and drag to tick several at once; tapping the current node on Home opens its group; the group card at the top of the list shows usage and how the nodes are doing; swipe it to change groups, or tap the name for the group list (node counts, usage and last updates; long-press a group for its menu, or hold and drag it to reorder); search filters by usable nodes, region and protocol, and can cover all groups
- **Info entries**: usage and expiry entries of a subscription are marked "Info"; they cannot be selected and are left out of tests
- **Unlock check**: whether a node can use Netflix, Disney+, YouTube Premium, ChatGPT, Gemini and TikTok, from the long-press menu of a node or the group menu; the results are kept on the node
- **Chain proxies**: 2 to 8 nodes in turn; or long-press a node and pick *Connect through other nodes*
- **Front and landing proxies**: one node each, chosen on the page of a group or a subscription; its nodes connect through the front node first and go out through the landing node
- **Download speed test**: downloads a test file through each node in turn, the same way as the Windows app; the time and data per node can be set (10 s / 100 MB by default); the test file is chosen in *Settings → Test*: Cloudflare, CacheFly or one of your own; a download the node throttles shows "Throttled", and the other file is tried; mobile data is warned about first. Latency and speed results are kept on the nodes and can be cleared from the nodes page's menu
- **Latency tests**: by URL (the default for new installs) or TCP, the same setting as in the Windows app; UDP protocols and chains always use the URL test. After testing a whole group the nodes go back to the order of the subscription, keep their order or are sorted by latency, asked once on the first test and changed later in *Settings → Test*
- **Automatic node choice** (optional): if the selected node does not answer when connecting, the fastest working node of its group is used; when the test URL does not open, a fallback URL is tried first, so a working node is not switched away from

### Routing

- **Route modes**: global / rule / direct, as on Windows
- **Route path**: every connection is checked from top to bottom. The first step (LAN) and the last (everything else) stay in place (in VPN mode, LAN and local addresses stay outside the VPN, as without it); in rule mode, everything else can go direct or to a policy group; ad blocking, bypass mainland China, rules and rule sets are long-pressed and dragged into order, shown compact or detailed; AI services, streaming and other sites are one tap away in a rule set's site categories, and steps that are off can be hidden
- **Routing schemes**: the route path can be kept as several schemes, switched by tapping the scheme's name at the top of the Routing page; the rules a Clash subscription brings go into a scheme of their own
- **Rules**: sites (common services in one tap), apps (searchable, or type a package name), IPs and IP regions; rules can be named; an optional text mode
- **Rule sets**: domains, IPs, apps, site categories, IP regions and online sing-box rule-sets or Clash rule providers (YAML / text) in one named set with one target
- **Tester**: type an address or pick an app, and the path shows the step that catches it, and why
- **Bypass mainland China**: built-in Chinese domain and IP rules, no download. Known foreign sites and sites on the mainland China list are not resolved; the rest are resolved with the remote DNS through the proxy (the default of a new installation: never poisoned), smartly (the direct DNS first, its answer kept when it is in mainland China, else the remote DNS through the proxy) or with the direct DNS, switched with the small tag on the home page
- **Policy groups**: nodes picked by region, keywords or by hand, the fastest or a chosen one; you can connect through a policy group: Home shows the node it uses and the group's name before the exit IP, and traffic is still counted per node; an automatic group has its own test interval and is tested again right after a network change, WireGuard and WARP members included; the node picker can test and sort by latency; each policy group card tests and sorts its own nodes by latency and download speed
- **Proxy scope**: all apps, only the selected apps, or all but the selected apps; *Only selected* with no app chosen proxies no app, and the page says so; leaving apps out, common apps of mainland China can be ticked by kind (chat, payment, banks, food, shopping, travel, study and work …)

### Everyday use

- **Home page**: one screen, no scrolling; once connected, the status shows the exit IP (masked, tap to show), region, network (ASN) and latency; the result is kept, so coming back does not check again; yellow means the node works but the test URL does not open, red that the node does not answer (tap for the reason)
- **Swipe** between Home, Nodes, Routing, Activity and Settings
- **DNS overrides**: chosen domains answered by another DNS server, or given fixed IPs
- **Notification**: live speed, session / today / month usage; disconnect, switch nodes or the bypass from it
- **Quick settings tile**: connect / disconnect in one tap
- **Usage**: today, this month (billing day of your choice), the last 30 days, and per node; a node's traffic is everything that went through the proxy, in rule mode also what a rule sent there
- **Activity**: live connections (with the matched rule and exit node) and the core log; tap a connection to add its site or app to a rule; copy the whole log at once
- **Stall monitor**: when the connection is up but nothing gets through, it records what happened and finds the cause: node not responding, slow node, node connection lost, a short break, the local network, or the core's connection being stuck. With *Recover automatically* on, when only the old connections to the node turn out to be dead, the connections of the node in use are reset first, then all proxied ones if that does not help; direct connections are left alone. A record is kept even when the app exits during a stall. It works only while the screen is on; the switches and the records are in *Settings → Stall monitor*
- **Mode**: always a VPN; with *Open the port to this phone* in *Settings → Advanced* on, other apps on the phone can use NextBox as a local HTTP / SOCKS5 proxy (off by default); the port can also be opened to the LAN
- **Appearance**: light / dark / system, custom accent colour or a two-colour theme; glass effect (can be turned off); can be hidden from the recent apps; *Hide server addresses* in *Settings → Theme and background* keeps the addresses out of the node list
- **Backups**: shared with the Windows app; nodes and subscriptions, routing rules, appearance and other settings each optional; local settings such as ports and TUN stay as they are; an import that fails leaves the nodes and settings as they were
- **Updates**: check in *About*, or turn on the automatic check (off by default)
- **Languages**: Simplified Chinese, Traditional Chinese, English

### Light

- One process, only the protocols in use compiled in
- FakeIP saves a DNS round trip through the proxy
- No lookup of the app behind each connection by default; the core logs warnings only
- The speed stops refreshing with the screen off; the exit check runs only while the home page is shown

## FAQ

**A Chinese site still goes through the proxy with the bypass on?** Sites on the mainland China list go direct; others are resolved first and judged by the region of their IP.
A new installation resolves through the proxy, which can make a Chinese site look foreign; smart resolve asks the direct DNS first, so Chinese sites get the address nearest to you. If one still looks foreign, add a direct rule for it.

**What is subscription DNS?** Some providers name their own DNS servers in Clash or sing-box subscriptions. NextBox offers them on import (ticked by default);
while one of that subscription's nodes is connected they replace the remote DNS and look up its nodes' addresses. Other subscriptions are not affected.

**Do the rules of a Clash subscription replace mine?** No. They are not imported by default; when ticked they become rule sets after your own rules, and updates replace only those.

**Does a subscription update undo my order?** No. Your order stays, new nodes go to the end, nodes the subscription dropped are removed.

**Do backups work on the PC?** Yes, in both directions, with the same rule order, rule sets and rule names; from the other system only settings that mean the same are taken.

**Why is the exit info right even with only some apps in the VPN?** The exit check goes through the app's own local entrance (random port and password), always through the connected node, whatever the proxy scope.

## Known issues

- Subscriptions update automatically only while the app is open or connected.
- The form covers the common fields of each protocol; the rest need the JSON editor.
- Checking for updates while disconnected goes straight to GitHub and can fail; connect and check again.

## What each version added

- **3.1.2**: a fix release. Stopping a test no longer records unfinished nodes as failed; a test started by hand, automatic selection and group tests no longer cancel each other; half a round no longer switches the node; the list stays smooth while testing and the group sorted is the one the test started in; nodes behind a front or landing proxy are tested over the whole path; importing a Clash load-balance group says that it came in as lowest latency; NextBox-core 1.0.7 (sing-box 1.15.0-beta.8)
- **3.1.1**: AmneziaWG; new verdicts and *Recover automatically* in the stall monitor; *Open the port to this phone*; *Only selected* with no app chosen proxies no app; WireGuard and WARP nodes can be edited and renamed; node traffic counts everything that went through the proxy; node servers go direct only on the nodes' own ports; a choice of test file; the ad list comes with the app; *Hide server addresses* moved to *Theme and background*; NextBox-core 1.0.6
- **3.1.0**: routing schemes, front and landing proxies, a DNS protocol picker, subscriptions updated at the same time, hiding server addresses, OpenVPN and WireGuard nodes of Clash subscriptions
- **3.0.0**: the core is NextBox-core (sing-box 1.15); the XHTTP transport, VLESS encryption, Mieru, Juicity and TrustTunnel nodes and WARP over MASQUE; routing is a tab of its own and the usage is part of Activity; the nodes page has Nodes and Policy groups side by side; switching subscriptions is a full page with a search; a lower group card with a sort menu; backups interchangeable with NextBox for Windows 3.0
- **2.5.1**: imports list the nodes that were left out and why; the app list follows installs and removals; fixes for node configurations that kept the core from starting; better share-link compatibility.
- **2.5.0**: fixed nodes in policy groups, LAN sharing, WebDAV backups, daily local backups, a choice of notification style, grouped settings panels, the search kept, sing-box 1.14.9
- **2.4.0**: smart resolve, a Usage tab in Activity, tests and sorting on policy group cards, in-app updates, unlock check, WARP nodes, Snell, rules to a single node, ad-blocking lists, traffic by app in Activity, subscription QR codes, node domain DNS, sing-box 1.14.7
- **2.3.0**: connecting through a policy group, test interval for policy groups, URL test by default for new installs, sing-box 1.14.5
- **2.2.0**: long-press to reorder, a group menu on long press, protocol and server address under nodes, the subscription order after a test, background subscription updates, LAN outside the VPN
- **2.1.0**: Clash conversion, subscription DNS, DNS overrides, exit IP and ASN on the home page, a one-screen home page, swiping between pages, sorting by latency after a test, updates keep the order
- **2.0.0**: routing as on Windows (route path, drag to reorder), rule sets, rule names, IP regions, the resolving choice, matched rules on the activity page, appearance in backups
- **1.1.3**: removing duplicate nodes, custom accent colours, backups compatible with Windows 2.2
