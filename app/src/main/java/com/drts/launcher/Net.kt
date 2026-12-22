package com.drts.launcher

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import java.net.Inet4Address

data class NetInfo(val connected: Boolean, val kind: String, val ip: String)

fun readNet(ctx: Context): NetInfo {
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return NetInfo(false, "Нет сети", "")
    val n = try { cm.activeNetwork } catch (_: Exception) { null } ?: return NetInfo(false, "Нет сети", "")
    val caps = try { cm.getNetworkCapabilities(n) } catch (_: Exception) { null }
    val lp = try { cm.getLinkProperties(n) } catch (_: Exception) { null }
    val ip = lp?.linkAddresses?.firstOrNull {
        it.address is Inet4Address && !it.address.isLoopbackAddress
    }?.address?.hostAddress ?: ""
    val kind = when {
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "Ethernet"
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Моб. сеть"
        else -> "Сеть"
    }
    val ok = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    return NetInfo(ok, if (ok) kind else "Без интернета", ip)
}

@Composable
fun rememberNetInfo(): NetInfo {
    val ctx = LocalContext.current
    var net by remember { mutableStateOf(readNet(ctx)) }
    LaunchedEffect(Unit) {
        while (true) {
            net = readNet(ctx)
            delay(2000)
        }
    }
    return net
}
