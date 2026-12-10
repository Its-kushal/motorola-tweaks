package com.motorolatweaks.app.shizuku

import android.os.IBinder
import java.lang.reflect.Method
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

class TweaksUserService : ITweaksUserService.Stub() {

    override fun runCommand(command: Array<String>): String {
        return try {
            val process = ProcessBuilder(*command)
                .redirectErrorStream(true)
                .start()

            val finished = process.waitFor(10, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return "EXIT:-1\nCommand timed out"
            }

            val output = process.inputStream.bufferedReader().use { it.readText().trim() }
            val exitCode = process.exitValue()
            "EXIT:$exitCode\n$output"
        } catch (t: Throwable) {
            "EXIT:-1\n${t.message ?: t.javaClass.simpleName}"
        }
    }

    override fun setUserDataEnabled(subId: Int, enabled: Boolean): String {
        val binderResult = runCatching {
            val telephony = getITelephony() ?: error("ITelephony service unavailable")
            val methods = telephony.javaClass.methods

            // Prefer setDataEnabledForReason(subId, DATA_ENABLED_REASON_USER=0, enabled, callingPackage)
            val reasonMethod = methods.firstOrNull { m ->
                m.name == "setDataEnabledForReason" && matchesReasonDataSignature(m)
            }
            if (reasonMethod != null) {
                invokeReasonDataMethod(reasonMethod, telephony, subId, enabled)
                return@runCatching "OK"
            }

            // Fallback to setUserDataEnabled(subId, enabled)
            val userDataMethod = methods.firstOrNull { m ->
                m.name == "setUserDataEnabled" &&
                    m.parameterTypes.size == 2 &&
                    m.parameterTypes[0] == Int::class.javaPrimitiveType &&
                    m.parameterTypes[1] == Boolean::class.javaPrimitiveType
            }
            if (userDataMethod != null) {
                userDataMethod.invoke(telephony, subId, enabled)
                return@runCatching "OK"
            }

            error("No compatible setDataEnabled method on ITelephony")
        }

        if (binderResult.isSuccess) {
            return "OK"
        }

        // Shell fallback if ITelephony signature differs on this build
        val cmdRes = runCommand(arrayOf("cmd", "phone", "data", if (enabled) "enable" else "disable"))
        return if (cmdRes.startsWith("EXIT:0\n")) {
            "OK"
        } else {
            val err = binderResult.exceptionOrNull()?.let { unwrapInvocation(it) } ?: cmdRes
            "ERR:$err"
        }
    }

    override fun getAllowedNetworkTypesBitmask(subId: Int): String {
        val binderResult = runCatching {
            val telephony = getITelephony() ?: error("ITelephony service unavailable")
            val method = telephony.javaClass.methods.firstOrNull { m ->
                m.name == "getAllowedNetworkTypesForReason" &&
                    m.parameterTypes.size == 2 &&
                    m.parameterTypes[0] == Int::class.javaPrimitiveType &&
                    m.parameterTypes[1] == Int::class.javaPrimitiveType
            } ?: error("getAllowedNetworkTypesForReason not found")
            val mask = method.invoke(telephony, subId, REASON_USER) as Long
            "OK:$mask"
        }

        return binderResult.getOrElse { t ->
            "ERR:${unwrapInvocation(t)}"
        }
    }

    override fun setAllowedNetworkTypesBitmask(subId: Int, bitmask: Long): String {
        val binderResult = runCatching {
            val telephony = getITelephony() ?: error("ITelephony service unavailable")
            val method = telephony.javaClass.methods.firstOrNull { m ->
                m.name == "setAllowedNetworkTypesForReason" &&
                    m.parameterTypes.size == 3 &&
                    m.parameterTypes[0] == Int::class.javaPrimitiveType &&
                    m.parameterTypes[1] == Int::class.javaPrimitiveType &&
                    m.parameterTypes[2] == Long::class.javaPrimitiveType
            } ?: error("setAllowedNetworkTypesForReason not found")
            val result = method.invoke(telephony, subId, REASON_USER, bitmask)
            if (result is Boolean && !result) {
                error("setAllowedNetworkTypesForReason returned false")
            }
            "OK"
        }

        return binderResult.getOrElse { t ->
            "ERR:${unwrapInvocation(t)}"
        }
    }

    override fun destroy() {
        exitProcess(0)
    }

    private fun getITelephony(): Any? {
        val serviceManager = Class.forName("android.os.ServiceManager")
        val getService = serviceManager.getMethod("getService", String::class.java)
        val binder = getService.invoke(null, "phone") as? IBinder ?: return null
        val stubClass = Class.forName("com.android.internal.telephony.ITelephony\$Stub")
        val asInterface = stubClass.getMethod("asInterface", IBinder::class.java)
        return asInterface.invoke(null, binder)
    }

    private fun matchesReasonDataSignature(m: Method): Boolean {
        val p = m.parameterTypes
        return (p.size == 4 &&
            p[0] == Int::class.javaPrimitiveType &&
            p[1] == Int::class.javaPrimitiveType &&
            p[2] == Boolean::class.javaPrimitiveType &&
            p[3] == String::class.java) ||
            (p.size == 5 &&
                p[0] == Int::class.javaPrimitiveType &&
                p[1] == Int::class.javaPrimitiveType &&
                p[2] == Boolean::class.javaPrimitiveType &&
                p[3] == String::class.java &&
                p[4] == String::class.java)
    }

    private fun invokeReasonDataMethod(m: Method, telephony: Any, subId: Int, enabled: Boolean) {
        if (m.parameterTypes.size == 4) {
            m.invoke(telephony, subId, REASON_USER, enabled, SHELL_PACKAGE)
        } else {
            m.invoke(telephony, subId, REASON_USER, enabled, SHELL_PACKAGE, null)
        }
    }

    private fun unwrapInvocation(t: Throwable): String {
        val target = (t as? java.lang.reflect.InvocationTargetException)?.targetException ?: t
        return target.message ?: target.javaClass.simpleName
    }

    companion object {
        private const val REASON_USER = 0
        private const val SHELL_PACKAGE = "com.android.shell"
    }
}
