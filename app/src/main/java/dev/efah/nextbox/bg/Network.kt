// Default network tracking and the platform DNS resolver for sing-box.
// Adapted from sing-box-for-android (GPL-3.0), which itself builds on
// shadowsocks-android's DefaultNetworkListener.
package dev.efah.nextbox.bg

import android.net.ConnectivityManager
import android.net.DnsResolver
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.HandlerThread
import android.system.ErrnoException
import dev.efah.nextbox.App
import dev.efah.nextbox.libbox.ExchangeContext
import dev.efah.nextbox.libbox.InterfaceUpdateListener
import dev.efah.nextbox.libbox.LocalDNSTransport
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.Dispatchers

/** Whether the phone is on mobile data now (the download test warns before it uses data). */
fun onMobileData(ctx: android.content.Context): Boolean {
    val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
    // with the VPN on, the active network is the VPN: look at the one under it
    val net = DefaultNetworkMonitor.defaultNetwork ?: cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(net) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
}

/** Follows the underlying (non-VPN) default network and reports it to sing-box. */
object DefaultNetworkMonitor {
    @Volatile
    var defaultNetwork: Network? = null
        private set

    @Volatile
    private var listener: InterfaceUpdateListener? = null
    private var registered = false

    private val handler by lazy { Handler(HandlerThread("network-monitor").apply { start() }.looper) }

    private val request = NetworkRequest.Builder()
        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
        .build()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            defaultNetwork = network
            notifyListener(network)
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            if (network == defaultNetwork) notifyListener(network)
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            if (network == defaultNetwork) notifyListener(network)
        }

        override fun onLost(network: Network) {
            if (network == defaultNetwork) {
                defaultNetwork = null
                notifyListener(null)
            }
        }
    }

    @Synchronized
    fun start() {
        if (registered) return
        // registerDefaultNetworkCallback would report the VPN itself, so ask
        // for the best matching real network instead.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            App.connectivity.registerBestMatchingNetworkCallback(request, callback, handler)
        } else {
            App.connectivity.requestNetwork(request, callback, handler)
        }
        registered = true
        if (defaultNetwork == null) defaultNetwork = App.connectivity.activeNetwork
    }

    @Synchronized
    fun stop() {
        if (!registered) return
        runCatching { App.connectivity.unregisterNetworkCallback(callback) }
        registered = false
        defaultNetwork = null
        last = null
        lost = false
    }

    fun setListener(l: InterfaceUpdateListener?) {
        listener = l
        notifyListener(defaultNetwork)
    }

    @Synchronized
    fun removeListener(l: InterfaceUpdateListener) {
        if (listener === l) listener = null
    }

    /**
     * Called when the default network stays on the same interface but is
     * not the same any more: another Wi-Fi or cell (a new Network) or new
     * addresses. sing-box only resets its connections when the interface
     * name or index changes, so without this a long-lived connection (the
     * QUIC session of Hysteria2, say) keeps sending from an address that no
     * longer works until it times out.
     */
    @Volatile
    var onSameInterfaceChange: (() -> Unit)? = null

    /**
     * Called when the phone is on another network than before: another
     * network or interface, new addresses, or a network again after none.
     * Not for the first report after start().
     */
    @Volatile
    var onNetworkChange: (() -> Unit)? = null

    /** Whether the network was lost since start(): the next one is a change. */
    private var lost = false

    /** The network, interface and addresses last reported. */
    private var last: Triple<Network, String, List<String>>? = null

    private fun notifyListener(network: Network?) {
        val l = listener ?: return
        if (network == null) {
            if (last != null) lost = true
            last = null
            l.updateDefaultInterface("", -1, false, false)
            return
        }
        repeat(10) {
            val lp = App.connectivity.getLinkProperties(network)
            val index = runCatching { NetworkInterface.getByName(lp?.interfaceName).index }.getOrNull()
            if (lp != null && index != null) {
                val caps = App.connectivity.getNetworkCapabilities(network)
                val expensive = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false
                l.updateDefaultInterface(lp.interfaceName, index, expensive, false)
                val now = Triple(network, lp.interfaceName.orEmpty(), lp.linkAddresses
                    // IPv6 privacy addresses rotate on their own: they do not mean a new network
                    .filter { (it.flags and android.system.OsConstants.IFA_F_TEMPORARY) == 0 && !it.address.isLinkLocalAddress }
                    .map { it.address.hostAddress.orEmpty() }.sorted())
                val before = last
                last = now
                if (before != null && before.second == now.second && (before.first != now.first || before.third != now.third)) {
                    onSameInterfaceChange?.invoke()
                }
                if ((before != null && before != now) || (before == null && lost)) {
                    lost = false
                    onNetworkChange?.invoke()
                }
                return
            }
            Thread.sleep(100)
        }
    }
}

/** Resolves "local" DNS servers through Android's DnsResolver on the real network. */
@Suppress("DEPRECATION") // DnsResolver.getInstance: still the only entry point below API 37
object LocalResolver : LocalDNSTransport {
    override fun raw(): Boolean = true

    override fun exchange(ctx: ExchangeContext, message: ByteArray) {
        val network = DefaultNetworkMonitor.defaultNetwork ?: error("missing default interface")
        val done = CountDownLatch(1)
        val finished = AtomicBoolean(false)
        var failure: Throwable? = null
        val signal = CancellationSignal()
        ctx.onCancel {
            signal.cancel()
            if (finished.compareAndSet(false, true)) done.countDown()
        }
        DnsResolver.getInstance().rawQuery(
            network, message, DnsResolver.FLAG_NO_RETRY, Dispatchers.IO.asExecutor(), signal,
            object : DnsResolver.Callback<ByteArray> {
                override fun onAnswer(answer: ByteArray, rcode: Int) {
                    if (!finished.compareAndSet(false, true)) return
                    if (rcode == 0) ctx.rawSuccess(answer) else ctx.errorCode(rcode)
                    done.countDown()
                }

                override fun onError(error: DnsResolver.DnsException) {
                    if (!finished.compareAndSet(false, true)) return
                    val cause = error.cause
                    if (cause is ErrnoException) ctx.errnoCode(cause.errno) else failure = error
                    done.countDown()
                }
            },
        )
        done.await()
        failure?.let { throw it }
    }

    override fun lookup(ctx: ExchangeContext, network: String, domain: String) {
        val net = DefaultNetworkMonitor.defaultNetwork ?: error("missing default interface")
        val done = CountDownLatch(1)
        val finished = AtomicBoolean(false)
        var failure: Throwable? = null
        val signal = CancellationSignal()
        ctx.onCancel {
            signal.cancel()
            if (finished.compareAndSet(false, true)) done.countDown()
        }
        val callback = object : DnsResolver.Callback<List<InetAddress>> {
            override fun onAnswer(answer: List<InetAddress>, rcode: Int) {
                if (!finished.compareAndSet(false, true)) return
                if (rcode == 0) {
                    ctx.success(answer.mapNotNull { it.hostAddress }.joinToString("\n"))
                } else {
                    ctx.errorCode(rcode)
                }
                done.countDown()
            }

            override fun onError(error: DnsResolver.DnsException) {
                if (!finished.compareAndSet(false, true)) return
                val cause = error.cause
                if (cause is ErrnoException) ctx.errnoCode(cause.errno) else failure = error
                done.countDown()
            }
        }
        val executor = Dispatchers.IO.asExecutor()
        when {
            network.endsWith("4") -> DnsResolver.getInstance().query(
                net, domain, DnsResolver.TYPE_A, DnsResolver.FLAG_NO_RETRY, executor, signal, callback,
            )
            network.endsWith("6") -> DnsResolver.getInstance().query(
                net, domain, DnsResolver.TYPE_AAAA, DnsResolver.FLAG_NO_RETRY, executor, signal, callback,
            )
            else -> DnsResolver.getInstance().query(
                net, domain, DnsResolver.FLAG_NO_RETRY, executor, signal, callback,
            )
        }
        done.await()
        failure?.let { throw it }
    }
}
