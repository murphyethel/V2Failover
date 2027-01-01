package com.example.core

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import libXray.DialerController
import libXray.LibXray
import org.json.JSONObject

data class LibXrayResponse(
    val success: Boolean,
    val data: Any?,
    val error: String
)

/**
 * Thread-safe wrapper around the embedded XTLS/libXray (Xray-core 26.6.27) Go library.
 *
 * Crash-prevention guarantees for libgojni.so (`runtime.raise.abi0` on Android 16 / HyperOS):
 * 1. Lazy-loads native library on first explicit start/scan (never on cold app launch).
 * 2. Registers ONE permanent delegating [DialerController] held in a strong static reference and
 *    NEVER calls `LibXray.registerDialerController(null)` (avoids CGO nil-deref / callback race).
 * 3. Serializes every `LibXray` lifecycle transition with [lifecycleMutex] and inserts a brief
 *    settle delay after `stopXray()` before restarting or closing a TUN file descriptor.
 */
object XrayCoreEngine {

    private const val BUNDLED_VERSION = "26.6.27"
    private val lifecycleMutex = Mutex()
    private val jniLock = Any()

    @Volatile
    private var coreLoaded: Boolean = false

    @Volatile
    private var controllerRegistered: Boolean = false

    @Volatile
    private var protectDelegate: ((Int) -> Boolean)? = null

    // Keep strong reference so ART never collects the gomobile proxy across JNI
    private val permanentController: DialerController = object : DialerController {
        override fun protectFd(fd: Long): Boolean {
            val fn = protectDelegate ?: return true
            return try {
                fn(fd.toInt())
            } catch (_: Throwable) {
                false
            }
        }
    }

    @Volatile
    private var cachedVersion: String = BUNDLED_VERSION

    @Volatile
    private var lastError: String? = null

    fun version(): String {
        if (!coreLoaded) return cachedVersion
        return synchronized(jniLock) {
            try {
                val resp = decodeResponse(LibXray.xrayVersion())
                val resolved = if (resp.success) {
                    resp.data?.toString().orEmpty().ifBlank { BUNDLED_VERSION }
                } else {
                    BUNDLED_VERSION
                }
                cachedVersion = resolved
                resolved
            } catch (_: Throwable) {
                cachedVersion
            }
        }
    }

    fun isRunning(): Boolean {
        if (!coreLoaded) return false
        return synchronized(jniLock) {
            try {
                LibXray.getXrayState()
            } catch (_: Throwable) {
                false
            }
        }
    }

    fun getLastError(): String? = lastError

    fun registerSocketProtector(protectFn: ((Int) -> Boolean)?) {
        // Only swap the Kotlin lambda reference — never deregister with null over JNI.
        protectDelegate = protectFn
        if (protectFn != null) {
            ensureControllerRegistered()
        }
    }

    private fun ensureControllerRegistered() {
        synchronized(jniLock) {
            if (controllerRegistered) return
            try {
                coreLoaded = true
                LibXray.registerDialerController(permanentController)
                controllerRegistered = true
            } catch (_: Throwable) {
                // Safe ignore if native library is unavailable (e.g. host JVM tests)
            }
        }
    }

    suspend fun startFromJson(
        context: Context,
        configJson: String,
        tunFd: Int? = null,
        protectFn: ((Int) -> Boolean)? = null
    ): Result<Unit> = lifecycleMutex.withLock {
        try {
            coreLoaded = true
            // Always update protector delegate BEFORE stopping/starting
            if (protectFn != null) {
                protectDelegate = protectFn
            }
            ensureControllerRegistered()

            val wasRunning = stopInternal()
            if (wasRunning) {
                // Allow Go goroutines / socket listeners / TUN reader to unwind completely
                delay(180L)
            }

            if (protectFn == null) {
                protectDelegate = null
            }

            val finalJson = if (tunFd != null && tunFd > 0) {
                synchronized(jniLock) { runCatching { LibXray.setTunFd(tunFd) } }
                injectTunEnv(configJson, tunFd)
            } else {
                synchronized(jniLock) { runCatching { LibXray.setTunFd(0) } }
                configJson
            }

            val datDir = context.filesDir.absolutePath
            val rawResp = synchronized(jniLock) {
                val req = LibXray.newXrayRunFromJSONRequest(datDir, finalJson)
                LibXray.runXrayFromJSON(req)
            }
            val parsed = decodeResponse(rawResp)
            if (parsed.success) {
                lastError = null
                cachedVersion = version()
                Result.success(Unit)
            } else {
                val msg = parsed.error.ifBlank { "Xray failed to start" }
                lastError = msg
                Result.failure(IllegalStateException(msg))
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Throwable) {
            val msg = e.message ?: e.javaClass.simpleName
            lastError = msg
            Result.failure(if (e is Exception) e else IllegalStateException(msg, e))
        }
    }

    /**
     * Stops Xray-core cleanly and clears `tunFd` and `protectDelegate` while holding
     * [lifecycleMutex], so callers can safely close `ParcelFileDescriptor` immediately after.
     */
    suspend fun stop(): Result<Unit> = lifecycleMutex.withLock {
        try {
            val wasRunning = stopInternal()
            if (coreLoaded) {
                synchronized(jniLock) {
                    runCatching { LibXray.setTunFd(0) }
                }
            }
            if (wasRunning) {
                delay(150L)
            }
            protectDelegate = null
            Result.success(Unit)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Throwable) {
            Result.failure(if (e is Exception) e else IllegalStateException(e.message ?: "Stop error", e))
        }
    }

    private fun stopInternal(): Boolean {
        if (!coreLoaded) return false
        return synchronized(jniLock) {
            try {
                if (LibXray.getXrayState()) {
                    LibXray.stopXray()
                    true
                } else {
                    false
                }
            } catch (_: Throwable) {
                false
            }
        }
    }

    internal fun injectTunEnv(rawJson: String, tunFd: Int): String {
        val root = JSONObject(rawJson)
        val env = root.optJSONObject("env") ?: JSONObject()
        env.put("xray.tun.fd", tunFd.toString())
        root.put("env", env)
        return root.toString()
    }

    internal fun decodeResponse(base64Resp: String?): LibXrayResponse {
        if (base64Resp.isNullOrBlank()) {
            return LibXrayResponse(false, null, "Empty response from libXray")
        }
        return try {
            val decoded = if (base64Resp.trimStart().startsWith("{")) {
                base64Resp
            } else {
                String(Base64.decode(base64Resp, Base64.DEFAULT), Charsets.UTF_8)
            }
            val json = JSONObject(decoded)
            LibXrayResponse(
                success = json.optBoolean("success", false),
                data = json.opt("data"),
                error = json.optString("error", "")
            )
        } catch (e: Exception) {
            LibXrayResponse(false, null, e.message ?: "Invalid libXray response")
        }
    }
}
