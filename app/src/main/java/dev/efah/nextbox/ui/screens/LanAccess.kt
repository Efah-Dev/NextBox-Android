package dev.efah.nextbox.ui.screens

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.NbAlertDialog
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.T

// Android 17 (API 37): an app that targets it sends and receives on the local network only with
// this permission, asked for while the app runs (it is in the "nearby devices" group). Without it
// the connections fail without a word: a computer never found the phone that was sharing.
private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"
private const val LOCAL_NETWORK_SINCE = 37

/**
 * For what talks to other devices on the local network (和电脑之间传送): the function it
 * returns runs its block once the phone lets the app use the local network. On Android 17 and
 * later it asks for the permission when it is missing; refused, the block is not run and a short
 * explanation offers the app's page of the system settings. Earlier versions run the block at once.
 */
@Composable
fun rememberLanAccess(): (then: () -> Unit) -> Unit {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    var refused by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val then = pending
        pending = null
        if (granted) then?.invoke() else refused = true
    }
    if (refused) {
        NbAlertDialog(
            onDismissRequest = { refused = false },
            title = { Text(T("需要本地网络权限")) },
            text = { Text(T("和电脑传送要访问局域网。请在系统设置里允许 NextBox 使用「附近的设备」权限。")) },
            confirmButton = {
                NbButton(T("去设置"), {
                    close {
                        refused = false
                        runCatching {
                            ctx.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }
                })
            },
            dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
        )
    }
    return remember(ctx, launcher) {
        { then ->
            if (Build.VERSION.SDK_INT < LOCAL_NETWORK_SINCE || ContextCompat.checkSelfPermission(ctx, LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED) {
                then()
            } else {
                pending = then
                launcher.launch(LOCAL_NETWORK)
            }
        }
    }
}
