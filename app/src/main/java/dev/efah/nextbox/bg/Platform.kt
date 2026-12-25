package dev.efah.nextbox.bg

import android.net.NetworkCapabilities
import android.os.Process
import android.system.OsConstants
import dev.efah.nextbox.App
import dev.efah.nextbox.libbox.ConnectionOwner
import dev.efah.nextbox.libbox.InterfaceUpdateListener
import dev.efah.nextbox.libbox.Libbox
import dev.efah.nextbox.libbox.LocalDNSTransport
import dev.efah.nextbox.libbox.NetworkInterface as BoxInterface
import dev.efah.nextbox.libbox.NetworkInterfaceIterator
import dev.efah.nextbox.libbox.PlatformInterface
import dev.efah.nextbox.libbox.StringIterator
import dev.efah.nextbox.libbox.TunOptions
import java.net.Inet6Address
import java.net.InetSocketAddress
import java.net.InterfaceAddress
import java.net.NetworkInterface

class StringArray(private val items: List<String>) : StringIterator {
    private var i = 0
    override fun len(): Int = items.size
    override fun hasNext(): Boolean = i < items.size
    override fun next(): String = items[i++]
}

fun StringIterator.toList(): List<String> = buildList { while (hasNext()) add(next()) }

/**
 * What the core needs from Android. What NextBox does not offer (root shells,
 * bridges, Wi-Fi names, Tailscale) is answered as unavailable in core/libbox
 * and never gets here.
 */
interface Platform : PlatformInterface {
    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun autoDetectInterfaceControl(fd: Int) {}

    override fun openTun(options: TunOptions): Int = error("android: TUN needs VPN mode")

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int,
    ): ConnectionOwner {
        // sing-box asks for every connection on Android, even when nothing
        // uses the answer: skip the binder call unless rules or the activity
        // page need it.
        if (!Box.ownerLookup) return ConnectionOwner().also { it.userId = -1 }
        val uid = App.connectivity.getConnectionOwnerUid(
            ipProtocol,
            InetSocketAddress(sourceAddress, sourcePort),
            InetSocketAddress(destinationAddress, destinationPort),
        )
        if (uid == Process.INVALID_UID) error("android: connection owner not found")
        val packages = App.app.packageManager.getPackagesForUid(uid)?.toList().orEmpty()
        return ConnectionOwner().also {
            it.userId = uid
            it.userName = packages.firstOrNull().orEmpty()
            it.setAndroidPackageNames(StringArray(packages))
        }
    }

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        DefaultNetworkMonitor.setListener(listener)
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        // on reload the new instance registers before the old one closes
        DefaultNetworkMonitor.removeListener(listener)
    }

    @Suppress("DEPRECATION") // allNetworks: no replacement that lists every network
    override fun getInterfaces(): NetworkInterfaceIterator {
        val javaInterfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        val list = mutableListOf<BoxInterface>()
        for (network in App.connectivity.allNetworks) {
            val lp = App.connectivity.getLinkProperties(network) ?: continue
            val caps = App.connectivity.getNetworkCapabilities(network) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            val ji = javaInterfaces.find { it.name == lp.interfaceName } ?: continue
            val bi = BoxInterface()
            bi.name = lp.interfaceName
            bi.index = ji.index
            runCatching { bi.mtu = ji.mtu }
            bi.dnsServer = StringArray(lp.dnsServers.mapNotNull { it.hostAddress })
            bi.gateway = StringArray(
                lp.routes.filter { it.destination.prefixLength == 0 }.mapNotNull { it.gateway }
                    .filterNot { it.isAnyLocalAddress }.mapNotNull { it.hostAddress },
            )
            bi.type = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Libbox.InterfaceTypeWIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Libbox.InterfaceTypeCellular
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Libbox.InterfaceTypeEthernet
                else -> Libbox.InterfaceTypeOther
            }
            bi.addresses = StringArray(ji.interfaceAddresses.map { it.toPrefix() })
            var flags = 0
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) flags = OsConstants.IFF_UP or OsConstants.IFF_RUNNING
            if (ji.isLoopback) flags = flags or OsConstants.IFF_LOOPBACK
            if (ji.isPointToPoint) flags = flags or OsConstants.IFF_POINTOPOINT
            if (ji.supportsMulticast()) flags = flags or OsConstants.IFF_MULTICAST
            bi.flags = flags
            bi.metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            list += bi
        }
        val it = list.iterator()
        return object : NetworkInterfaceIterator {
            override fun hasNext(): Boolean = it.hasNext()
            override fun next(): BoxInterface = it.next()
        }
    }

    override fun localDNSTransport(): LocalDNSTransport = LocalResolver

}

private fun InterfaceAddress.toPrefix(): String = if (address is Inet6Address) {
    "${Inet6Address.getByAddress(address.address).hostAddress}/$networkPrefixLength"
} else {
    "${address.hostAddress}/$networkPrefixLength"
}
