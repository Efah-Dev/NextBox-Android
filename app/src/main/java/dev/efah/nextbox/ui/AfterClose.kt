package dev.efah.nextbox.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Work a dialog starts as it closes. The dialog's own scope (rememberCoroutineScope) ends when
 * the dialog leaves the screen, and takes along whatever was started on it and has not finished:
 * with the VPN up, where saving first compares the config, 删除失效节点 closed and deleted
 * nothing (3.0.4). What must outlive the dialog is started here; it runs on the main thread, so
 * the toast at its end is shown as before.
 */
val AfterClose: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
