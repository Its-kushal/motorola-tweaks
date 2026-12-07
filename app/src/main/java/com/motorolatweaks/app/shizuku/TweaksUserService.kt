package com.motorolatweaks.app.shizuku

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

    override fun destroy() {
        exitProcess(0)
    }
}
