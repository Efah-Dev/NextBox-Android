# Third-Party Notices

NextBox for Android is licensed under the GNU General Public License v3.0 or later (see `LICENSE`).
It includes the following third-party software.

## Native library (`libbox.so`, built by `core/build-core.ps1`)

| Component | Version | License | Source |
|---|---|---|---|
| NextBox-core (proxy core, `experimental/libbox`), a modified sing-box | 1.0.3, based on sing-box 1.15.0-beta.6 | GPL-3.0-or-later, with sing-box's additional naming clause (see below) | https://github.com/Efah-Dev/NextBox-core |
| sing-box, which NextBox-core is a modified version of | 1.15.0-beta.6 | GPL-3.0-or-later, with an additional naming clause (see below) | https://github.com/SagerNet/sing-box/tree/v1.15.0-beta.6 |
| VLESS encryption in NextBox-core (`common/vlessenc`), taken from Xray-core | 26.11.9 | MPL-2.0 | https://github.com/XTLS/Xray-core |
| mieru protocol in NextBox-core (the `mieru` outbound uses mieru's own code through its API for other programs) | 3.41.0 | GPL-3.0 | https://github.com/enfein/mieru |
| Juicity and TrustTunnel outbounds in NextBox-core (`protocol/juicity`, `protocol/trusttunnel`): NextBox-core's own code for the protocols of Juicity and of TrustTunnel, which it follows as of the versions named | Juicity 0.5.0, TrustTunnel 1.3.1 | GPL-3.0-or-later (as NextBox-core) | https://github.com/juicity/juicity, https://github.com/TrustTunnel/TrustTunnel |
| XHTTP transport in NextBox-core (`transport/v2rayxhttp`): NextBox-core's own code for the protocol of Xray-core, which it follows as of the version named | 26.11.9 | GPL-3.0-or-later (as NextBox-core) | https://github.com/XTLS/Xray-core |
| WARP over MASQUE in NextBox-core (`protocol/masque/cloudflare.go`) and its registration (`internal/warp/masque.go`): own code for how Cloudflare WARP speaks MASQUE, as known from the open client usque, which it follows as of the version named | usque, December 2026 | GPL-3.0-or-later (as NextBox-core) | https://github.com/Diniboy1123/usque |
| gomobile bindings (`github.com/sagernet/gomobile`) | 0.1.12 | BSD-3-Clause | https://github.com/SagerNet/gomobile |
| cronet-go (NaiveProxy outbound, `with_naive_outbound`) | 0.0.0-20261126083600 | GPL-3.0-or-later | https://github.com/SagerNet/cronet-go |
| Cronet (Chromium network stack, statically linked by cronet-go) | as built by cronet-go | BSD-3-Clause (Chromium) | https://chromium.googlesource.com/chromium/src/+/main/components/cronet/ |
| Gorilla WebSocket (the gost-plugin relay) | 1.5.3 | BSD-2-Clause | https://github.com/gorilla/websocket |
| smux (the gost-plugin relay) | 1.5.50 | MIT | https://github.com/xtaci/smux |
| Simple Icons (brand icons of the services, `ui/ServiceIcons.kt`) | 16.40.0 | CC0-1.0; the brands belong to their owners | https://simpleicons.org |
| Other Go modules (see `core/go.mod` / `core/go.sum`) | — | MIT / BSD / Apache-2.0 / MPL-2.0 | — |

The core is NextBox-core, a **modified version** of sing-box v1.15.0-beta.6 (what is changed is listed in
NextBox-core's README), taken through the `replace` line in `core/go.mod`, which names the exact commit; its
complete corresponding source code is at the links above. The sing-box license adds:
*"no derivative work may use the name or imply association with this application without prior consent."*
NextBox is an independent project and is **not affiliated with or endorsed by** SagerNet or the sing-box project.

## Android app

| Component | License |
|---|---|
| Jetpack Compose, AndroidX (activity, lifecycle, core, CameraX) | Apache-2.0 |
| ZXing core (QR code scanning and generation) | Apache-2.0 |
| Kotlin standard library, kotlinx.coroutines, kotlinx.serialization | Apache-2.0 |

Parts of the Android platform integration (`bg/Network.kt`, `bg/Platform.kt`, `bg/Services.kt`) are adapted
from [sing-box-for-android](https://github.com/SagerNet/sing-box-for-android) (GPL-3.0), whose default network
listener in turn derives from [shadowsocks-android](https://github.com/shadowsocks/shadowsocks-android) (GPL-3.0).

## Rule-set data

| Data | License | Source |
|---|---|---|
| `geosite-cn.srs`, `geoip-cn.srs` (embedded, unmodified) | See the upstream repositories | `rule-set` branches of https://github.com/SagerNet/sing-geosite and https://github.com/SagerNet/sing-geoip |
| Other geosite / geoip rule-sets (downloaded on demand) | See the upstream repositories | same as above |
| Ad lists a user can choose in place of the built-in one: anti-AD, AdRules, 217heidai adblockfilters, AWAvenue Ads Rule (downloaded when chosen, not bundled) | See the upstream repositories | https://github.com/privacy-protection-tools/anti-ad.github.io, https://github.com/Cats-Team/AdRules, https://github.com/217heidai/adblockfilters, https://github.com/TG-Twilight/AWAvenue-Ads-Rule |

## Origin

NextBox is based on NekoBox for PC (nekoray, GPL-3.0) by MatsuriDayo: https://github.com/MatsuriDayo/nekoray
