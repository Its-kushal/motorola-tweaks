package com.motorolatweaks.app.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.motorolatweaks.app.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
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

    suspend fun executeCommand(context: Context, vararg command: String): CommandResult {
        if (!isShizukuRunning()) {
            return CommandResult(-1, "Shizuku is not running")
        }
        if (!hasPermission()) {
            return CommandResult(-1, "Shizuku permission not granted")
        }

        return withContext(Dispatchers.IO) {
            val service = getOrBindService(context)
                ?: return@withContext CommandResult(-1, "Failed to bind Shizuku UserService")

            try {
                val raw = service.runCommand(command)
                parseResponse(raw)
            } catch (t: Throwable) {
                cachedService = null
                CommandResult(-1, t.message ?: "IPC failure")
            }
        }
    }

    private suspend fun getOrBindService(context: Context): ITweaksUserService? = serviceMutex.withLock {
        val current = cachedService
        if (current != null && current.asBinder().pingBinder()) {
            return@withLock current
        }
        cachedService = null

        val deferred = CompletableDeferred<ITweaksUserService?>()
        val args = Shizuku.UserServiceArgs(
            ComponentName(context.packageName, TweaksUserService::class.java.name)
        )
            .daemon(false)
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
