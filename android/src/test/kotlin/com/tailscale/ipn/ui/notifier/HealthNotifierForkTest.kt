// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause

package com.tailscale.ipn.ui.notifier

import androidx.core.app.NotificationManagerCompat
import com.tailscale.ipn.UninitializedApp
import com.tailscale.ipn.ui.model.Health
import com.tailscale.ipn.ui.model.Health.UnhealthyState
import com.tailscale.ipn.ui.model.Ipn
import com.tailscale.ipn.util.TSLog
import com.tailscale.ipn.util.TSLog.LibtailscaleWrapper
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doNothing
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify

@OptIn(ExperimentalCoroutinesApi::class)
class HealthNotifierForkTest {

  private lateinit var originalWrapper: LibtailscaleWrapper
  private lateinit var notifications: NotificationManagerCompat

  @Before
  fun setUp() {
    val logMock = mock(LibtailscaleWrapper::class.java)
    doNothing().`when`(logMock).sendLog(anyString(), anyString())
    originalWrapper = TSLog.libtailscaleWrapper
    TSLog.libtailscaleWrapper = logMock

    notifications = mock(NotificationManagerCompat::class.java)
    UninitializedApp.notificationManager = notifications
  }

  @After
  fun tearDown() {
    TSLog.libtailscaleWrapper = originalWrapper
  }

  /** A healthy backend (Warnings = null) must also cancel the Android notification. */
  @Test
  fun nullWarningsCancelTheNotification() = runTest {
    val code = "exit-node-unresponsive"
    val warning =
        UnhealthyState(
            WarnableCode = code,
            Severity = Health.Severity.medium, // high would need a real App to post
            Title = "Exit node unresponsive",
            Text = "The exit node has not responded.",
        )
    val healthFlow = MutableStateFlow<Health.State?>(null)
    HealthNotifier(healthFlow, MutableStateFlow(Ipn.State.Running), backgroundScope)
    runCurrent()

    healthFlow.value = Health.State(Warnings = mapOf(code to warning))
    advanceTimeBy(4000)
    runCurrent()

    healthFlow.value = Health.State(Warnings = null)
    advanceTimeBy(4000)
    runCurrent()

    verify(notifications).cancel(code.hashCode())
  }
}
