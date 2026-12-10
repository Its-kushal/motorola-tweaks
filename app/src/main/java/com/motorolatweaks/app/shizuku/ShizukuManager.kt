package com.motorolatweaks.app.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.motorolatweaks.app.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

data class CommandResult(
    val exitCode: Int,
    val output: String
) {
    val success: Boolean get() = exitCode == 0
}

object ShizukuManager {

    private const val REQUEST_CODE_PERMISSION = 1001
    private val serviceMutex = Mutex()
    private val prewarmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var cachedService: ITweaksUserService? = null

    fun isShizukuRunning(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) {
        false
    }

    fun hasPermission(): Boolean = try {
        isShizukuRunning() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    fun requestPermission() {
        if (isShizukuRunning() && !hasPermission()) {
            Shizuku.requestPermission(REQUEST_CODE_PERMISSION)
        }
    }

    fun prewarm(context: Context) {
        if (!hasPermission()) return
        val current = cachedService
        if (current != null && runCatching { current.asBinder().pingBinder() }.getOrDefault(false)) {
            return
        }
        val appContext = context.applicationContext
        prewarmScope.launch {
            getOrBindService(appContext)
        }
    }

    suspend fun executeCommand(context: Context, vararg command: String): CommandResult {
        return withService(context) { service ->
            parseResponse(service.runCommand(command))
        } ?: CommandResult(-1, unavailableMessage())
    }

    suspend fun setUserDataEnabled(context: Context, subId: Int, enabled: Boolean): Result<Unit> {
        val raw = withService(context) { service ->
            service.setUserDataEnabled(subId, enabled)
        } ?: return Result.failure(IllegalStateException(unavailableMessage()))

        return if (raw == "OK") {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException(raw.removePrefix("ERR:").ifBlank { raw }))
        }
    }

    suspend fun getAllowedNetworkTypesBitmask(context: Context, subId: Int): Result<Long> {
        val raw = withService(context) { service ->
            service.getAllowedNetworkTypesBitmask(subId)
        } ?: return Result.failure(IllegalStateException(unavailableMessage()))

        return if (raw.startsWith("OK:")) {
            val mask = raw.removePrefix("OK:").toLongOrNull()
            if (mask != null) {
                Result.success(mask)
            } else {
                Result.failure(IllegalStateException("Invalid bitmask: $raw"))
            }
        } else {
            Result.failure(IllegalStateException(raw.removePrefix("ERR:").ifBlank { raw }))
        }
    }

    suspend fun setAllowedNetworkTypesBitmask(context: Context, subId: Int, bitmask: Long): Result<Unit> {
        val raw = withService(context) { service ->
            service.setAllowedNetworkTypesBitmask(subId, bitmask)
        } ?: return Result.failure(IllegalStateException(unavailableMessage()))

        return if (raw == "OK") {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException(raw.removePrefix("ERR:").ifBlank { raw }))
        }
    }

    private fun unavailableMessage(): String = when {
        !isShizukuRunning() -> "Shizuku is not running"
        !hasPermission() -> "Shizuku permission not granted"
        else -> "Failed to bind Shizuku UserService"
    }

    private suspend fun <T> withService(context: Context, block: (ITweaksUserService) -> T): T? {
        if (!isShizukuRunning() || !hasPermission()) return null

        return withContext(Dispatchers.IO) {
            repeat(2) { attempt ->
                val service = getOrBindService(context) ?: return@withContext null
                try {
                    return@withContext block(service)
                } catch (_: Throwable) {
                    cachedService = null
                    if (attempt == 1) return@withContext null
                }
            }
            null
        }
    }

    private suspend fun getOrBindService(context: Context): ITweaksUserService? = serviceMutex.withLock {
        val current = cachedService
        if (current != null && runCatching { current.asBinder().pingBinder() }.getOrDefault(false)) {
            return@withLock current
        }
        cachedService = null

        val deferred = CompletableDeferred<ITweaksUserService?>()
        val args = Shizuku.UserServiceArgs(
            ComponentName(context.packageName, TweaksUserService::class.java.name)
        )
            .daemon(true)
            .processNameSuffix("tweaks_service")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)

        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val service = binder?.let { ITweaksUserService.Stub.asInterface(it) }
                cachedService = service
                if (!deferred.isCompleted) {
                    deferred.complete(service)
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                cachedService = null
                if (!deferred.isCompleted) {
                    deferred.complete(null)
                }
            }
        }

        try {
            Shizuku.bindUserService(args, connection)
        } catch (_: Throwable) {
            return@withLock null
        }

        withTimeoutOrNull(5000L) {
            deferred.await()
        }
    }

    private fun parseResponse(raw: String): CommandResult {
        val firstNewline = raw.indexOf('\n')
        return if (raw.startsWith("EXIT:") && firstNewline > 5) {
            val code = raw.substring(5, firstNewline).toIntOrNull() ?: -1
            val body = raw.substring(firstNewline + 1)
            CommandResult(code, body)
        } else {
            CommandResult(-1, raw)
        }
    }
}
