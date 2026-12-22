package dev.efah.nextbox.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.data.Prefs
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.Motion
import dev.efah.nextbox.ui.NbAlertDialog
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType

/**
 * Common apps of mainland China, by kind, for 代理范围 → 排除选中的: one tap
 * ticks the installed ones of a kind, so that they connect directly. Only a
 * quick way to tick: what is kept is still the app list (Prefs.perAppList),
 * so backups need nothing new. Apps that are not installed are never added.
 */
object AppPresets {
    /** [inAll]: part of 全部常用 (video and games are left to a tap of their own). */
    data class Kind(val name: String, val packages: List<String>, val inAll: Boolean = true)

    val kinds: List<Kind> get() = listOf(
        Kind(T("聊天社交"), listOf(
            "com.tencent.mm", "com.tencent.mobileqq", "com.tencent.tim", "com.tencent.wework", "com.alibaba.android.rimet", "com.ss.android.lark",
            "com.immomo.momo", "cn.soulapp.android",
        )),
        Kind(T("资讯社区"), listOf(
            "com.zhihu.android", "com.baidu.tieba", "com.douban.frodo", "com.xingin.xhs", "com.sina.weibo", "com.ss.android.article.news",
            "com.baidu.searchbox", "com.netease.newsreader.activity", "com.tencent.news", "com.hupu.games", "com.smzdm.client.android",
            "com.ss.android.auto", "com.cubic.autohome",
        )),
        Kind(T("支付"), listOf(
            "com.eg.android.AlipayGphone", "com.unionpay", "com.jd.jrapp", "com.chinatelecom.bestpayclient", "cn.gov.pbc.dcep",
        )),
        Kind(T("银行"), listOf(
            "com.icbc", "com.chinamworld.main", "com.android.bankabc", "com.chinamworld.bocmbci", "com.bankcomm.Bankcomm", "cmb.pb",
            "com.cmbchina.ccd.pluto.cmbActivity", "com.yitong.mbank.psbc", "cn.com.spdb.mobilebank.per", "com.ecitic.bank.mobile",
            "cn.com.cmbc.newmbank", "com.cebbank.mobile.cemb", "com.cib.cibmb", "com.pingan.paces.ccms", "com.cgbchina.xpt",
            "com.bankofbeijing.mobilebanking", "com.webank.wemoney",
        )),
        Kind(T("外卖与生活"), listOf(
            "com.sankuai.meituan", "com.sankuai.meituan.takeoutnew", "me.ele", "com.dianping.v1", "com.wudaokou.hippo", "com.yaya.zone",
        )),
        Kind(T("购物"), listOf(
            "com.taobao.taobao", "com.tmall.wireless", "com.jingdong.app.mall", "com.xunmeng.pinduoduo", "com.taobao.idlefish",
            "com.achievo.vipshop", "com.shizhuang.duapp", "com.suning.mobile.ebuy", "com.alibaba.wireless",
        )),
        Kind(T("出行"), listOf(
            "com.autonavi.minimap", "com.baidu.BaiduMap", "com.tencent.map", "com.sdu.didi.psnger", "com.MobileTicket", "ctrip.android.view",
            "com.Qunar", "com.taobao.trip", "com.jingyao.easybike", "com.umetrip.android.msky.app",
        )),
        Kind(T("学习办公"), listOf(
            "cn.xuexi.android", "com.chaoxing.mobile", "com.tencent.wemeet.app", "cn.wps.moffice_eng", "com.tencent.docs",
            "com.baidu.homework", "com.youdao.dict", "com.jiongji.andriod.card", "com.netease.edu.ucmooc",
        )),
        Kind(T("网盘与工具"), listOf(
            "com.baidu.netdisk", "com.alicloud.databox", "com.quark.browser", "com.UCMobile", "com.xunlei.downloadprovider",
            "com.tencent.mtt", "com.snda.wifilocating",
        )),
        Kind(T("智能家居"), listOf(
            "com.xiaomi.smarthome", "com.huawei.smarthome", "com.midea.ai.appliances", "com.haier.uhome.uplus", "com.tuya.smart", "com.videogo",
        )),
        Kind(T("政务与运营商"), listOf(
            "cn.gov.tax.its", "com.tmri.app.main", "com.greenpoint.android.mc10086.activity", "com.sinovatech.unicom.ui", "com.ct.client",
        )),
        // fast inside China, but some play through an accelerator or the proxy: not in 全部常用
        Kind(T("游戏"), listOf(
            "com.tencent.tmgp.sgame", "com.tencent.tmgp.pubgmhd", "com.miHoYo.Yuanshen", "com.miHoYo.hkrpg", "com.netease.party",
            "com.tencent.jkchess", "com.tencent.lolm", "com.netease.onmyoji", "com.netease.my", "com.netease.x19", "com.taptap",
        ), inAll = false),
        // fast inside China, but some want them through the proxy (Hong Kong / Taiwan editions): not in 全部常用
        Kind(T("影音"), listOf(
            "tv.danmaku.bili", "com.ss.android.ugc.aweme", "com.smile.gifmaker", "com.qiyi.video", "com.tencent.qqlive", "com.youku.phone",
            "com.hunantv.imgo.activity", "com.netease.cloudmusic", "com.tencent.qqmusic", "com.kugou.android", "com.ximalaya.ting.android",
        ), inAll = false),
    )
}

/**
 * The preset card above the app list (excluding apps): kinds with how many
 * of each are installed; a tap ticks or unticks a kind, a long press shows
 * its apps. The card folds away to one line (remembered).
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun AppPresetCard(selected: Set<String>, onChange: (Set<String>) -> Unit) {
    val c = Nb.c
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<Map<String, String>>(emptyMap()) } // package → name, installed
    LaunchedEffect(Unit) { apps = InstalledApps.load(ctx).associate { it.pkg to it.label } }
    var open by remember { mutableStateOf(Prefs.uiFlag("presets_open", false)) }
    var showing by remember { mutableStateOf<AppPresets.Kind?>(null) }
    val kinds = AppPresets.kinds.map { k -> k to k.packages.filter { it in apps } }.filter { it.second.isNotEmpty() }
    if (kinds.isEmpty()) return
    val ticked = kinds.flatMap { it.second }.distinct().count { it in selected }
    NbCard(Modifier.padding(bottom = 10.dp), padding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable {
                open = !open
                Prefs.setUiFlag("presets_open", open)
            }.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(T("常用应用预设"), style = NbType.bodyBold, color = c.text)
            if (!open && ticked > 0) Text(" · " + T("已勾 %d 个", ticked), style = NbType.small, color = c.muted)
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            val turn by animateFloatAsState(if (open) 180f else 0f, Motion.base(), label = "fold")
            Icon(NbIcons.ChevronDown, if (open) T("收起") else T("展开"), tint = c.muted, modifier = Modifier.size(20.dp).rotate(turn))
        }
        AnimatedVisibility(open, enter = Motion.reveal(), exit = Motion.conceal()) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    kinds.forEach { (k, list) ->
                        val on = list.all { it in selected }
                        PresetChip(k.name, list.size, on, onLongClick = { showing = k }) {
                            onChange(if (on) selected - list.toSet() else selected + list)
                        }
                    }
                }
                val common = kinds.filter { it.first.inAll }.flatMap { it.second }
                val allOn = common.isNotEmpty() && common.all { it in selected }
                Text(
                    if (allOn) T("取消全部常用") else T("全部常用"),
                    color = c.accentInk, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    modifier = Modifier.padding(top = 10.dp).clip(RoundedCornerShape(10.dp))
                        .clickable { onChange(if (allOn) selected - common.toSet() else selected + common) }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
        }
    }
    // a long press: the installed apps of the kind, each ticked on its own
    showing?.let { k ->
        val list = k.packages.filter { it in apps }
        NbAlertDialog(
            onDismissRequest = { showing = null },
            title = { Text(k.name) },
            text = {
                Column {
                    list.forEach { pkg ->
                        val on = pkg in selected
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onChange(if (on) selected - pkg else selected + pkg) }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            dev.efah.nextbox.ui.SelectTick(true, on)
                            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                                Text(apps[pkg] ?: pkg, style = NbType.body, color = c.text, maxLines = 1)
                                Text(pkg, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = c.muted, maxLines = 1)
                            }
                        }
                    }
                }
            },
            confirmButton = { NbButton(T("完成"), { dismiss() }, kind = BtnKind.Primary) },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PresetChip(name: String, count: Int, on: Boolean, onLongClick: () -> Unit, onClick: () -> Unit) {
    val c = Nb.c
    val bg by animateColorAsState(if (on) c.accentSoft else c.card, Motion.base(), label = "chip")
    val border by animateColorAsState(if (on) c.accent.copy(alpha = 0.5f) else c.line, Motion.base(), label = "chipb")
    Row(
        Modifier.clip(RoundedCornerShape(999.dp)).background(bg).border(1.dp, border, RoundedCornerShape(999.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, fontSize = 12.5.sp, color = dev.efah.nextbox.ui.selColor(on, c.accentInk, c.text), fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
        Text(" $count", fontSize = 11.sp, color = c.muted, fontFamily = FontFamily.Monospace)
    }
}
