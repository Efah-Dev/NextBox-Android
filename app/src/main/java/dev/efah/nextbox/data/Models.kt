package dev.efah.nextbox.data

import dev.efah.nextbox.ui.T
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.Serializable

/** JSON shapes produced by nbcore (same as the Windows data files). */

val NbJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

@Serializable
data class SubUsage(
    val upload: Long = 0,
    val download: Long = 0,
    val total: Long = 0,
    val expire: Long = 0,
)

/** What an import left out (store.SkipSummary): the reasons, the commonest first, and the entries (the first 200). */
@Serializable
data class Skipped(val count: Int = 0, val reasons: List<SkipReason> = emptyList(), val items: List<SkipItem> = emptyList())

@Serializable
data class SkipReason(val reason: String = "", val count: Int = 0)

@Serializable
data class SkipItem(val name: String = "", val reason: String = "")

/**
 * The duplicate nodes an update of a subscription left out (nbcore Deduped): how many, and
 * each (the first 200) with the node that stayed in its place.
 */
@Serializable
data class Deduped(val group: String = "", val groupId: Long = 0, val count: Int = 0, val items: List<DedupedItem> = emptyList())

/** A node that was left out, and the name of the node it connects the same way as. */
@Serializable
data class DedupedItem(val name: String = "", val same: String = "")

@Serializable
data class Group(
    val id: Long,
    val name: String,
    val url: String = "",
    val userAgent: String = "",
    val updatedAt: Long = 0,
    val usage: SubUsage? = null,
    /** When [usage] came (unix seconds); older than [updatedAt] when the last update brought none. */
    val usageAt: Long = 0,
    val default: Boolean = false,
    /** How the nodes are sorted (store.SortGroup): a key, and "asc" / "desc", or "" for the normal order. */
    val sortBy: String = "",
    val sortDir: String = "",
    /** The parts of a Clash subscription taken over on updates; null until asked. */
    val clash: ClashImport? = null,
    /** The subscription's own DNS (订阅专属 DNS); null = the global one. */
    val dns: GroupDns? = null,
    /** The DNS the subscription names, as of its last update (offered in Settings → 高级 → DNS). */
    val suggestedDns: GroupDns? = null,
    /** The user turned the suggested DNS off. */
    val noSubDns: Boolean = false,
    /** What the last update left out and why; null when it took every node. */
    val skipped: Skipped? = null,
    /** Nodes ("type|name") deleted as dead and kept out of later updates (store.Exclude). */
    val excluded: List<String> = emptyList(),
    /** 隐藏失效节点: the nodes whose last test failed are left out of the group's list (3.0.5). */
    val hideDead: Boolean = false,
    /** Why the last update of the subscription failed, in a few words; "" once one got through (3.0.6). */
    val updateError: String = "",
    /** The further links of the subscription (3.0.6); [url] is the first. */
    val moreUrls: List<String> = emptyList(),
    /** An update keeps the nodes the subscription no longer lists while their last test got through. */
    val keepWorking: Boolean = false,
    /** 前置代理 and 落地代理 (3.1): the nodes, by id, every node of the group is dialed through and leaves through; 0 = none. */
    val front: Long = 0,
    val landing: Long = 0,
    /** How the last update went for each link, in the order of [links]; empty with one link. */
    val linkState: List<LinkState> = emptyList(),
    /** The last update read only part of the subscription (the nodes it had are kept); null once one read all of it. */
    val partial: PartialRead? = null,
) {
    /** Every link of the subscription, the first one first. */
    val links: List<String> get() = if (url.isEmpty()) emptyList() else listOf(url) + moreUrls
    val isSubscription: Boolean get() = url.isNotEmpty()
    /**
     * Nothing set and not turned off: the server the subscription names
     * resolves its node names by itself (store.Group.AutoResolver), as Clash
     * clients do; "" otherwise.
     */
    val autoResolver: String get() =
        if (dns?.isSet == true || noSubDns) "" else suggestedDns?.resolver?.ifEmpty { suggestedDns.remote }.orEmpty()
    val displayName: String get() = if (default) T("默认分组") else name
}

@Serializable
data class Profile(
    val id: Long = 0,
    val groupId: Long = 0,
    val name: String = "",
    val type: String = "",
    val outbound: JsonObject = JsonObject(emptyMap()),
    val latency: Int = 0,
    val latencyError: String = "",
    val testedAt: Long = 0,
    val upload: Long = 0,
    val download: Long = 0,
    val latencyKind: String = "",
    /** The last download speed test: bytes per second (0 = not tested, or failed with [speedError]) and when (unix seconds). */
    val speed: Long = 0,
    val speedError: String = "",
    /** Why the download test failed, in a word of the core ("timeout", "http:403", "connect", "nodata"); see ui.speedWhy. */
    val speedReason: String = "",
    val speedAt: Long = 0,
    /** Member node ids of a chain proxy, entry first. */
    val chain: List<Long> = emptyList(),
    /** Members of a chain proxy as nbcore describes them (not saved back). */
    val members: List<ChainHop> = emptyList(),
    /** ISO code of the node's region, from the desktop app's detection or the name. */
    val region: String = "",
    /** An information entry of the subscription ("剩余流量…"), not a node (store.IsInfo). */
    val info: Boolean = false,
    /** The user's star (3.0.6): kept when an update of its subscription no longer lists it. */
    val favorite: Boolean = false,
    /** The front and landing proxy its group gives it (set by the core, see [Group.front]); 0 = none. */
    val front: Long = 0,
    val landing: Long = 0,
    /** The subscription no longer lists it; it stays as a favourite, or because it still works. */
    val gone: Boolean = false,
    /** Which link of its subscription it came from, from 0. */
    val link: Int = 0,
    /** What the node's own parameters make risky, the worst first: "plain", "insecure", "weak" (store.Risks). */
    val risk: List<String> = emptyList(),
    /** The last unlock check: one result per service, and when (unix seconds). */
    val unlock: List<UnlockResult>? = null,
    val unlockAt: Long = 0,
) {
    val isChain: Boolean get() = type == "chain"
}

/** What one service said in an unlock check (package unlock). */
@Serializable
data class UnlockResult(val service: String = "", val status: String = "", val region: String = "", val note: String = "")

@Serializable
data class ChainHop(val id: Long, val name: String = "", val type: String = "", val groupId: Long = 0, val missing: Boolean = false)

@Serializable
data class Rule(
    val kind: String,
    val values: List<String> = emptyList(),
    val target: String = "proxy",
    val disabled: Boolean = false,
    /** The service of the desktop app's catalog the rule was set from ("youtube"); kept for the way back. */
    val app: String = "",
    /** What the user calls the rule (shown on the activity page); every rule set (kind "set") has one. */
    val name: String = "",
    /** A rule set's contents: values of several kinds, any of which matches; all go to [target]. */
    val items: List<SetItem> = emptyList(),
    /** The subscription whose Clash rules made this rule set (0 = the user); its updates replace it. */
    val from: Long = 0,
) {
    val isStep: Boolean get() = kind == "ads" || kind == "scene"
    val isSet: Boolean get() = kind == "set"

    /** Whether the rule matches anything yet (values, or a rule set's items). */
    val filled: Boolean get() = if (isSet) items.any { it.values.isNotEmpty() } else values.isNotEmpty()
}

/** One kind of values in a rule set (store.RuleItem); kind "url" is a sing-box rule-set at an address. */
@Serializable
data class SetItem(val kind: String, val values: List<String> = emptyList())

/** One node kept and its copies that go (store.DupSet). */
@Serializable
data class DupSet(val keep: Profile, val drop: List<Profile> = emptyList(), val running: Boolean = false)

@Serializable
data class Scene(val id: String, val enabled: Boolean = false, val target: String = "proxy")

@Serializable
data class Policy(
    val id: Long = 0,
    val name: String = "",
    val match: String = "country", // country | keyword | manual | all (every node of [groupId])
    val country: String = "",
    val keyword: String = "",
    val members: List<Long> = emptyList(),
    val groupId: Long = 0,
    val mode: String = "auto", // auto (lowest latency) | speed (fastest download) | fallback (the first that works) | select
    val selected: Long = 0,
    /** The member the user fixed in an automatic group (0 = none): kept while its tests go on. */
    val pinned: Long = 0,
    /** The subscription whose Clash proxy group made it (0 = the user). */
    val from: Long = 0,
    /** Minutes between the tests of an automatic group (0 = 10; a speed group at least 30). */
    val interval: Int = 0,
    /** "" tests every interval, "daily" at [times] ("HH:MM"). */
    val schedule: String = "",
    val times: List<String> = emptyList(),
    /** How many members a speed group tests the download of (0 = 5). */
    val speedTop: Int = 0,
    /** A group that chooses by itself leaves the nodes with a security hint out (3.0.6). */
    val skipRisky: Boolean = false,
)

/**
 * What the address of a rule-set holds (nbcore InspectRuleSetURL). [url]: the address really
 * used ([rewritten]: the page of a file on GitHub was given, this is the file's). [format]:
 * "binary" | "source" | "clash". [domains], [ips], [other]: how many entries match by domain,
 * by IP range, by something else; -1 when they cannot be counted. A Clash rule provider:
 * [skipped] lines were left out, of the rule types [skippedKinds].
 */
@Serializable
data class RuleSetInfo(
    val url: String = "", val rewritten: Boolean = false, val format: String = "",
    val domains: Int = -1, val ips: Int = -1, val other: Int = -1,
    val skipped: Int = 0, val skippedKinds: List<String> = emptyList(),
)

/** A rule-set that is not there: [name] as the user knows it (the rule set or rule that uses it, else the category or the file), its tag, and why. */
@Serializable
data class RuleSetMissing(val name: String = "", val tag: String = "", val reason: String = "")

/** The rule-sets the settings use (nbcore RuleSetStatus): how many, how many are there, and the ones that are not. */
@Serializable
data class RuleSetStatus(val needed: Int = 0, val present: Int = 0, val updatedAt: Long = 0, val missing: List<RuleSetMissing> = emptyList())

/** The policy group the connection uses, as the running config names it (Nbcore.policyRuntime). */
@Serializable
data class PolicyRuntime(val id: Long = 0, val name: String = "", val auto: Boolean = false, val tag: String = "", val nodes: Map<String, Long> = emptyMap())

@Serializable
data class PolicyNode(val id: Long, val name: String = "", val type: String = "", val latency: Int = 0, val region: String = "")

@Serializable
data class PolicyView(
    val id: Long = 0,
    val name: String = "",
    val match: String = "country",
    val country: String = "",
    val keyword: String = "",
    val members: List<Long> = emptyList(),
    val groupId: Long = 0,
    val mode: String = "auto",
    val selected: Long = 0,
    val pinned: Long = 0,
    val from: Long = 0,
    val interval: Int = 0,
    val schedule: String = "",
    val times: List<String> = emptyList(),
    val speedTop: Int = 0,
    val skipRisky: Boolean = false,
    val nodes: List<PolicyNode> = emptyList(),
    val rules: Int = 0,
) {
    fun toPolicy() = Policy(
        id = id, name = name, match = match, country = country, keyword = keyword, members = members, groupId = groupId,
        mode = mode, selected = selected, pinned = pinned, from = from, interval = interval, schedule = schedule, times = times, speedTop = speedTop,
        skipRisky = skipRisky,
    )
}

@Serializable
data class Place(val code: String, val name: String)

/**
 * What a text holds (link.Classify). For a subscription [name] is the name its link carries
 * when [named], else just the host of its address: only a name of the link's own (or one the
 * user typed) is given along when the subscription is added; without one it is called what its
 * server calls it.
 */
@Serializable
data class Classified(
    val kind: String = "none", val url: String = "", val name: String = "", val named: Boolean = false, val count: Int = 0, val likelyProxy: Boolean = false,
    /** With kind "none": what is wrong with the node the text holds, when it was read as one and cannot be used. */
    val why: String = "",
)

@Serializable
data class RouteMatch(
    val input: String = "",
    /** Step of the route: lan, ads, rule ([rule] is its index), scene ([scene]) or final. */
    val step: String = "",
    val scene: String = "",
    val target: String = "",
    /** Index of the matching rule in Settings.rules, -1 for other steps. */
    val rule: Int = -1,
    val kind: String = "",
    /** What matched: a domain, rule-set name, app package ... */
    val value: String = "",
    /** The address the domain was resolved to before the steps that match IP addresses. */
    val resolved: String = "",
    val note: String = "",
    /** The steps the test went past that also match by something it cannot judge (a port, TCP or UDP, the source address). */
    val unsure: List<RouteUnsure> = emptyList(),
)

/** A step the route tester could not judge all of: its index in Settings.rules and the rule kinds it could not check. */
@Serializable
data class RouteUnsure(val rule: Int = -1, val kinds: List<String> = emptyList())

@Serializable
data class DataSummary(val groups: Int = 0, val subscriptions: Int = 0, val nodes: Int = 0, val chains: Int = 0, val policies: Int = 0)

@Serializable
data class BackupInfo(
    val encrypted: Boolean = false,
    val needPassword: Boolean = false,
    val platform: String = "",
    val version: Int = 0,
    val hasNodes: Boolean = false,
    val hasRules: Boolean = false,
    /** Settings other than the routing rules and the look. */
    val hasSettings: Boolean = false,
    /** The look of the app (theme, colours, language). */
    val hasAppearance: Boolean = false,
    val summary: DataSummary = DataSummary(),
    val rules: Int = 0,
    /** How many routing schemes it holds (their rules are all counted in [rules]). */
    val schemes: Int = 1,
    /** Program rules of the desktop app: kept, but only Windows uses them. */
    val desktopRules: Int = 0,
    /** The desktop app's scenes that are on and become rule sets here ("ai", "media"). */
    val scenes: List<String> = emptyList(),
)

/** The parts of a backup to save or to take from one. */
@Serializable
data class BackupParts(
    val nodes: Boolean = true,
    val rules: Boolean = true,
    val settings: Boolean = true,
    /** The look: theme, colours, language, glass (a part of its own since 2.0). */
    val appearance: Boolean = true,
    val password: String = "",
    val replace: Boolean = false,
)

/**
 * A stall as lists and cards show it (nextbox/internal/stall). [end] 0: it is going on now (the
 * record is kept from the moment the stall is declared). [endedBy]: what ended it when that was not
 * the connection coming back (another node, another network, the app going away: [interrupted]).
 * [noReport]: not worth sending to us whatever the verdict says.
 */
@Serializable
data class StallBrief(
    val id: String = "", val start: Long = 0, val end: Long = 0, val seconds: Int = 0, val dur: String = "",
    val verdict: String = "", val label: String = "", val text: String = "",
    val endedBy: String = "", val noReport: Boolean = false, val interrupted: Boolean = false,
)

@Serializable
data class StallState(val now: StallBrief? = null, val last: StallBrief? = null)

@Serializable
data class StallMark(val at: Long = 0, val s: Int = 0)

@Serializable
data class StallCheck(val kind: String = "", val ok: Boolean = false, val ms: Int = 0, val label: String = "", val result: String = "", val err: String = "")

@Serializable
data class StallNote(val at: Long = 0, val text: String = "")

@Serializable
data class StallInfo(
    val mode: String = "", val route: String = "", val nodeType: String = "", val nodeName: String = "", val network: String = "",
    /** The node reaches its server over UDP only. */
    val udp: Boolean = false,
)

/** One stall in full. */
@Serializable
data class StallRecord(
    val id: String = "", val start: Long = 0, val end: Long = 0, val seconds: Int = 0, val dur: String = "",
    val verdict: String = "", val label: String = "", val text: String = "", val info: StallInfo = StallInfo(),
    val pending: Int = 0, val probes: List<StallMark>? = null, val checks: List<StallCheck>? = null,
    val notes: List<StallNote>? = null, val logs: List<String>? = null, val snapshot: Boolean = false, val endedBy: String = "",
    val noReport: Boolean = false, val interrupted: Boolean = false,
)

@Serializable
data class Settings(
    /** The User-Agent subscriptions are downloaded with (a subscription can have its own, Group.userAgent). */
    val subUserAgent: String = "",
    /** An update of a subscription keeps the nodes that connect the same way as another one of it (off: only the first of them stays). */
    val keepDuplicates: Boolean = false,
    /** The notice about policy groups of the same name (left by backups restored several times) was shown and answered. */
    val dupPoliciesAsked: Boolean = false,
    /**
     * The stall monitor is on unless set; stallQuiet: no card on the home page; stallNoRecover: it
     * only records, and drops no connection that went dead (自动恢复 off).
     */
    val stallMonitorOff: Boolean = false,
    val stallQuiet: Boolean = false,
    val stallNoRecover: Boolean = false,
    val theme: String = "auto",
    val accentColor: String = "#F472B6",
    /** "duo": two theme colours, accentColor and accentColor2; "" one */
    val themeStyle: String = "",
    val accentColor2: String = "#60A5FA",
    /** Custom accent colours, newest first (shared with NextBox for Windows). */
    val recentColors: List<String> = emptyList(),
    val language: String = "zh-CN",
    val mixedPort: Int = 2080,
    val allowLan: Boolean = false,
    /** The mixed port is open to the apps of this phone in VPN mode too (3.1.1). */
    val localPort: Boolean = false,
    val tunEnabled: Boolean = true,
    /** The daily backup on the phone is off (2.5.0; on by default). */
    val noLocalBackup: Boolean = false,
    val routeMode: String = "rule",
    val blockAds: Boolean = false,
    /** The list "block ads" uses: "" the built-in one, else an id of Repo.adSources (B11). */
    val adBlockSource: String = "",
    val rules: List<Rule> = emptyList(),
    /** The rules page hides the steps that are switched off (shared with NextBox for Windows). */
    val routeHideOff: Boolean = false,
    /** How names are resolved for the IP steps ("bypass mainland China"): "remote" (the default) or "direct" (Settings.ResolveDNS in the core). */
    /** How "bypass mainland China" resolves names: smart, remote or direct (ResolveDns). */
    val bypassResolve: String = "smart",
    val scenes: List<Scene> = emptyList(),
    /** Where the last step ("everything else") sends traffic in rule mode: "" = the selected node, "direct" or "policy:<id>" (Settings.FinalTarget). */
    val finalTarget: String = "",
    val remoteDns: String = "",
    /** Asked when [remoteDns] gives no answer; empty = chosen by NextBox (nbcore AutoBackupDNS). */
    val remoteDnsBackup: String = "",
    val directDns: String = "",
    val enableIpv6: Boolean = false,
    val testUrl: String = "https://www.gstatic.com/generate_204",
    val testTimeout: Int = 5000,
    val testConcurrency: Int = 16,
    /** How speed tests measure: "tcp" (the default) or "url"; UDP protocols and chain proxies always use URL. */
    val testMode: String = "url",
    /** After a speed test of a whole group: "default" (the subscription's order), "latency" or "none"; "" until chosen (asked once). */
    val sortAfterTest: String = "",
    /** Switches the marks on risky nodes ([Profile.risk]) off; shown unless set. Shared with Windows. */
    val hideRisk: Boolean = false,
    /** Keeps the server addresses out of the node lists and the home page (3.1). Shared with Windows. */
    val hideServer: Boolean = false,
    /** The connections through the node are closed when the network changes and when the phone wakes, unless these are set (3.1). */
    val noResetOnNetwork: Boolean = false,
    val noResetOnWake: Boolean = false,
    /** 订阅的复写不拦 FakeIP (3.1): with FakeIP on, overrides a subscription brought that are asked directly are not used. */
    val fakeOverSubDns: Boolean = false,
    /** The routing scheme in use (3.1); its table is [rules], [scenes] and [finalTarget]. */
    val schemeId: Long = 0,
    /** The download speed test: the file ("" = Cloudflare's), and at most how many seconds and MB per node (0 = 10 s, 100 MB). Shared with Windows. */
    val speedTestUrl: String = "",
    val speedTestSeconds: Int = 0,
    val speedTestMb: Int = 0,
    /** DNS 复写: domains answered by a DNS server of their own, or with fixed IPs. */
    val dnsOverrides: List<DnsOverride> = emptyList(),
) {
    val bypassCn: Boolean get() = scenes.firstOrNull { it.id == "cn" }?.enabled == true
}

/** DNS 复写 (store.DNSOverride): domains are suffixes with [server], full names with [ips]. */
@Serializable
data class DnsOverride(
    val domains: List<String> = emptyList(),
    val server: String = "",
    val viaProxy: Boolean = false,
    val ips: List<String> = emptyList(),
    val disabled: Boolean = false,
    /** the subscription whose Clash DNS settings made it (0 = the user) */
    val from: Long = 0,
)

/** Which parts of a Clash subscription besides its nodes are taken over. */
@Serializable
data class ClashImport(
    val groups: Boolean = false,
    val rules: Boolean = false,
    val dns: Boolean = false,
    /** the server the subscription names for its nodes' names */
    val subDns: Boolean = false,
    /** its other server, as the remote DNS while one of its nodes is connected */
    val subRemote: Boolean = false,
)

/** The nodes a DNS override looks up the server name of (nbcore DNSOverrideHits). */
@Serializable
data class OverrideHits(val count: Int = 0, val names: List<String>? = null)

/** A subscription's own DNS: [remote] while one of its nodes is connected, [resolver] for its nodes' addresses. */
@Serializable
data class GroupDns(val remote: String = "", val resolver: String = "") {
    val isSet: Boolean get() = remote.isNotEmpty() || resolver.isNotEmpty()
}

@Serializable
data class ClashPreview(
    val groups: List<String>? = null,
    val rules: Int = 0,
    val ruleTotal: Int = 0,
    val sets: Int = 0,
    val dns: Int = 0,
    val skipped: List<String>? = null,
    /** the subscription's own DNS servers, when its config names some */
    val subDns: GroupDns? = null,
)

/** What a Clash import would make, for the dialog that asks. */
@Serializable
data class ClashInfo(val nodes: Int = 0, val preview: ClashPreview = ClashPreview(), val current: ClashImport? = null)

/** Where the connected node's traffic leaves (the home page). */
@Serializable
data class ExitInfo(
    val ip: String = "",
    val country: String = "",
    val asn: Int = 0,
    val org: String = "",
    val latency: Int = 0,
    val error: String = "",
    /** "test" (no test address answered: the node is down) or "trace" (where it leaves is unknown) when it failed */
    val failed: String = "",
    /** The test address did not answer through the node but the fallback did: the node works. */
    val testError: String = "",
    /** What was asked and how it went, for the log. */
    val log: String = "",
) {
    /** The node answers (even if the test address or the location did not). */
    val nodeWorks: Boolean get() = failed != "test" && latency >= 0
}

@Serializable
data class AppState(
    val groups: List<Group> = emptyList(),
    val currentGroupId: Long = 0,
    val selectedId: Long = 0,
    /** The policy group the connection uses instead of the node (0 = none). */
    val selectedPolicy: Long = 0,
    val settings: Settings = Settings(),
)

/** A routing scheme (分流方案, 3.1) as the core lists it. */
@Serializable
data class SchemeInfo(val id: Long = 0, val name: String = "", val from: Long = 0, val active: Boolean = false, val steps: Int = 0, val rules: Int = 0)

/** The schemes, and how many subscriptions still have their rules in a scheme that is not their own. */
@Serializable
data class SchemesInfo(val list: List<SchemeInfo> = emptyList(), val mixed: Int = 0) {
    val current: SchemeInfo get() = list.firstOrNull { it.active } ?: SchemeInfo(active = true)
}

@Serializable
data class Traffic(val up: Long = 0, val down: Long = 0) {
    val total: Long get() = up + down
}

@Serializable
data class DayUsage(val date: String, val up: Long = 0, val down: Long = 0) {
    val total: Long get() = up + down
}

@Serializable
data class NodeUsage(
    val id: Long,
    val name: String,
    val type: String = "",
    val group: String = "",
    val region: String = "",
    val up: Long = 0,
    val down: Long = 0,
) {
    val total: Long get() = up + down
}

@Serializable
data class UsageReport(
    val today: Traffic = Traffic(),
    val period: Traffic = Traffic(),
    val periodFrom: String = "",
    val days: List<DayUsage> = emptyList(),
    val nodes: List<NodeUsage> = emptyList(),
)

/** Whether a node is an AmneziaWG one: a WireGuard node with `amnezia` settings (3.1.1). */
val Profile.isAmnezia: Boolean
    get() = type == "wireguard" && (outbound["amnezia"] as? JsonObject)?.isNotEmpty() == true

/** What a node's protocol is called. */
fun protocolName(p: Profile): String = if (p.isAmnezia) "AmneziaWG" else protocolName(p.type)

/** Display name of a sing-box outbound type. */
fun protocolName(type: String): String = when (type) {
    "shadowsocks" -> "Shadowsocks"
    "vmess" -> "VMess"
    "vless" -> "VLESS"
    "trojan" -> "Trojan"
    "hysteria2" -> "Hysteria2"
    "tuic" -> "TUIC"
    "anytls" -> "AnyTLS"
    "naive" -> "NaiveProxy"
    "mieru" -> "Mieru"
    "juicity" -> "Juicity"
    "trusttunnel" -> "TrustTunnel"
    "masque-client" -> "MASQUE"
    "openvpn-client" -> "OpenVPN"
    "wireguard" -> "WireGuard"
    "socks" -> "SOCKS"
    "http" -> "HTTP"
    "chain" -> T("链式代理")
    "shadowtls" -> "ShadowTLS"
    else -> type
}

/** How the last update went for one link of a subscription: how many nodes it listed, or why it could not be read. */
@Serializable
data class LinkState(val nodes: Int = 0, val error: String = "", val partial: PartialRead? = null)

/**
 * An update read only part of a subscription (store.PartialRead): its configuration names further
 * sources of nodes, and [failed] of those [sources] could not be downloaded.
 */
@Serializable
data class PartialRead(val sources: Int = 0, val failed: Int = 0)
