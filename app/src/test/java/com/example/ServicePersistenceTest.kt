package com.example

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import com.example.service.FailoverMonitorService
import com.example.service.ServiceKeepAlivePrefs
import com.example.service.V2FailoverVpnService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ServicePersistenceTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ServiceKeepAlivePrefs.setVpnDesiredRunning(context, false)
        ServiceKeepAlivePrefs.setMonitorDesiredRunning(context, false)
    }

    @Test
    fun manifestDeclaresStopWithTaskFalseOnVpnAndMonitorServices() {
        val pm = context.packageManager
        val vpnInfo = pm.getServiceInfo(ComponentName(context, V2FailoverVpnService::class.java), 0)
        val monInfo = pm.getServiceInfo(ComponentName(context, FailoverMonitorService::class.java), 0)

        assertEquals(0, vpnInfo.flags and ServiceInfo.FLAG_STOP_WITH_TASK)
        assertEquals(0, monInfo.flags and ServiceInfo.FLAG_STOP_WITH_TASK)
    }

    @Test
    fun keepAlivePrefs_persistsAndClearsDesiredStates() {
        assertFalse(ServiceKeepAlivePrefs.isVpnDesiredRunning(context))
        assertFalse(ServiceKeepAlivePrefs.isMonitorDesiredRunning(context))

        ServiceKeepAlivePrefs.setVpnDesiredRunning(context, true)
        ServiceKeepAlivePrefs.setMonitorDesiredRunning(context, true)
        assertTrue(ServiceKeepAlivePrefs.isVpnDesiredRunning(context))
        assertTrue(ServiceKeepAlivePrefs.isMonitorDesiredRunning(context))

        ServiceKeepAlivePrefs.setVpnDesiredRunning(context, false)
        ServiceKeepAlivePrefs.setMonitorDesiredRunning(context, false)
        assertFalse(ServiceKeepAlivePrefs.isVpnDesiredRunning(context))
        assertFalse(ServiceKeepAlivePrefs.isMonitorDesiredRunning(context))
    }

    @Test
    fun vpnService_nullIntentDoesNotRestartWhenUserStopped() {
        val controller = Robolectric.buildService(V2FailoverVpnService::class.java).create()
        val result = controller.get().onStartCommand(null, 0, 1)
        assertEquals(Service.START_NOT_STICKY, result)
        assertFalse(ServiceKeepAlivePrefs.isVpnDesiredRunning(context))
    }

    @Test
    fun vpnService_onTaskRemovedPreservesDesiredRunningState() {
        ServiceKeepAlivePrefs.setVpnDesiredRunning(context, true)
        val controller = Robolectric.buildService(V2FailoverVpnService::class.java).create()
        controller.get().onTaskRemoved(Intent(Intent.ACTION_MAIN))
        assertTrue(ServiceKeepAlivePrefs.isVpnDesiredRunning(context))
    }

    @Test
    fun vpnService_actionStopClearsDesiredStateAndReturnsNotSticky() {
        ServiceKeepAlivePrefs.setVpnDesiredRunning(context, true)
        val controller = Robolectric.buildService(V2FailoverVpnService::class.java).create()
        val stopIntent = Intent(context, V2FailoverVpnService::class.java).apply {
            action = V2FailoverVpnService.ACTION_STOP
        }
        val result = controller.get().onStartCommand(stopIntent, 0, 1)
        assertEquals(Service.START_NOT_STICKY, result)
        assertFalse(ServiceKeepAlivePrefs.isVpnDesiredRunning(context))
    }

    @Test
    fun monitorService_nullIntentRespectsDesiredRunningFlag() {
        val controller = Robolectric.buildService(FailoverMonitorService::class.java).create()
        val stoppedRes = controller.get().onStartCommand(null, 0, 1)
        assertEquals(Service.START_NOT_STICKY, stoppedRes)

        ServiceKeepAlivePrefs.setMonitorDesiredRunning(context, true)
        val restartRes = controller.get().onStartCommand(null, 0, 2)
        assertEquals(Service.START_STICKY, restartRes)

        controller.get().onTaskRemoved(Intent(Intent.ACTION_MAIN))
        assertTrue(ServiceKeepAlivePrefs.isMonitorDesiredRunning(context))

        val stopIntent = Intent(context, FailoverMonitorService::class.java).apply {
            action = FailoverMonitorService.ACTION_STOP
        }
        val stopRes = controller.get().onStartCommand(stopIntent, 0, 3)
        assertEquals(Service.START_NOT_STICKY, stopRes)
        assertFalse(ServiceKeepAlivePrefs.isMonitorDesiredRunning(context))
    }
}
