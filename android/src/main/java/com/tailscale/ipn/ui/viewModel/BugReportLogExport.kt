// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause

// Fork-only: log export actions for the bug report screen, kept out of
// BugReportViewModel.kt so that file stays identical to upstream.

package com.tailscale.ipn.ui.viewModel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.tailscale.ipn.App
import com.tailscale.ipn.util.LogExport
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Fetches a /localapi/v0/metrics snapshot to prepend to an export, giving the absolute counters at
 * export time to cross-check metricslog's deltas against. Export must still work if the backend
 * can't answer in time, so this returns null on any failure rather than propagating one. The outer
 * timeout also covers waits the LocalAPI timeout does not (`callLocalAPI` blocks on backend
 * readiness before its own deadline starts), so a stuck backend never blocks the export.
 */
@OptIn(ExperimentalCoroutinesApi::class)
private suspend fun BugReportViewModel.metricsSnapshot(): String? =
    withTimeoutOrNull(METRICS_SNAPSHOT_TIMEOUT_MILLIS) { requestMetricsSnapshot() }

private const val METRICS_SNAPSHOT_TIMEOUT_MILLIS = 4000L

// Calls the backend directly: upstream's localapi Request class is private to Client.kt, and the
// blocking call runs in its own job so the caller's timeout can abandon it.
@OptIn(ExperimentalCoroutinesApi::class)
private suspend fun BugReportViewModel.requestMetricsSnapshot(): String? =
    suspendCancellableCoroutine { cont ->
      viewModelScope.launch(Dispatchers.IO) {
        val body = runCatching {
          val resp =
              App.get().getLibtailscaleApp().callLocalAPI(3000, "GET", "/localapi/v0/metrics", null)
          if (resp.statusCode() >= 400) null else resp.bodyBytes()?.decodeToString()
        }
            .getOrNull()
        if (cont.isActive) cont.resume(body, onCancellation = null)
      }
    }

fun BugReportViewModel.exportLogs(context: Context, onResult: (File?) -> Unit) {
  val appContext = context.applicationContext
  viewModelScope.launch {
    val header = metricsSnapshot()
    val file = withContext(Dispatchers.IO) { LogExport.export(appContext, header) }
    onResult(file)
  }
}

fun BugReportViewModel.saveLogsTo(context: Context, uri: Uri, onResult: (Boolean) -> Unit) {
  val appContext = context.applicationContext
  viewModelScope.launch {
    val header = metricsSnapshot()
    val success =
        withContext(Dispatchers.IO) {
          val files = LogExport.bufferFiles(appContext.filesDir)
          if (files.isEmpty()) {
            false
          } else {
            runCatching {
              appContext.contentResolver.openOutputStream(uri)?.use {
                LogExport.writeTo(files, it, header)
              } ?: throw IOException("openOutputStream returned null for $uri")
            }
                .isSuccess
          }
        }
    onResult(success)
  }
}
