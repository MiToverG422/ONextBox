package com.mi.onextbox.lsp.compat

import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class HookInterceptorTest {
    private class Host(val error: Throwable? = null) {
        var calls = 0
        var copies = 0
        val method = String::class.java.getMethod("equals", Any::class.java)
        val chain = Proxy.newProxyInstance(
            javaClass.classLoader, arrayOf(XposedInterface.Chain::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getExecutable" -> this.method
                "getThisObject" -> "host"
                "getArgs" -> listOf("original")
                "getArg" -> "original"
                "proceed" -> {
                    calls++
                    error?.let { throw it }
                    if (args.isNullOrEmpty()) "original" else {
                        copies++
                        (args[0] as Array<*>).single()
                    }
                }
                else -> error(method.name)
            }
        } as XposedInterface.Chain
    }

    @Test fun earlyReturnsIncludingNullStillRunThePostprocessor() {
        for (answer in listOf("replacement", null)) {
            val host = Host()
            val result = HookInterceptor(before = { it.result = answer }, after = {
                it.result = listOf(it.result)
            }).intercept(host.chain)
            assertEquals(listOf(answer), result)
            assertEquals(0, host.calls)
        }
    }

    @Test fun oneWriteCopiesArgumentsAndPreservesExplicitNull() {
        val host = Host()
        val seen = mutableListOf<Any?>()
        val value = HookInterceptor(before = {
            seen.add(it[0])
            it[0] = null
            seen.add(it.argOrNull(0))
        }, after = { seen.add(it[0]) }).intercept(host.chain)
        assertNull(value)
        assertEquals(listOf("original", null, null), seen)
        assertEquals(1, host.copies)
        assertEquals(1, host.calls)
    }

    @Test fun readsDoNotCopyAndFailedEditsCannotLeakIntoTheOriginal() {
        for (fail in listOf(true, false)) {
            val host = Host()
            val seen = mutableListOf<Any?>()
            val result = HookInterceptor(before = {
                seen.add(it.method)
                seen.add(it.thisObject)
                seen.add(it.argOrNull(0))
                seen.add(it.argOrNull(1))
                if (fail) {
                    it[0] = "partial"
                    it.result = "partial"
                    error("before")
                }
            }, after = { seen.add(it[0]) }).intercept(host.chain)
            assertEquals(listOf(host.method, "host", "original", null, "original"), seen)
            assertEquals("original", result)
            assertEquals(1, host.calls)
            assertEquals(0, host.copies)
        }
    }

    @Test fun postprocessorFailureRestoresOriginalValueOrExceptionWithoutReplaying() {
        for (failure in listOf(null, IllegalArgumentException("host"))) {
            val host = Host(failure)
            val result = runCatching {
                HookInterceptor(after = { it.result = "changed"; error("after") }).intercept(host.chain)
            }
            if (failure == null) assertEquals("original", result.getOrThrow())
            else assertSame(failure, result.exceptionOrNull())
            assertEquals(1, host.calls)
        }
    }

    @Test fun explicitRecoveryAndRejectionArePreserved() {
        val failure = IllegalStateException("original")
        val host = Host(failure)
        assertEquals("ok", HookInterceptor(after = {
            if (it.throwable === failure) it.result = "ok"
        }).intercept(host.chain))
        assertSame(failure, runCatching {
            HookInterceptor(before = { it.throwable = failure }).intercept(host.chain)
        }.exceptionOrNull())
        assertEquals(1, host.calls)
    }

    @Test fun recursiveCleanupIsLocalLifoAndSurvivesHostOrCleanupFailure() {
        val order = mutableListOf<String>()
        val host = Host(IllegalArgumentException())
        lateinit var hook: HookInterceptor
        var nested = false
        hook = HookInterceptor(before = { call ->
            val label = if (nested) "nested" else "outer"
            call.attachment = label
            call.onExit { order.add(label) }
            call.onExit { order.add("release"); error("cleanup") }
            if (!nested) {
                nested = true
                runCatching { hook.intercept(host.chain) }
            }
        }, after = { order.add(it.attachment.toString()) })
        assertSame(host.error, runCatching { hook.intercept(host.chain) }.exceptionOrNull())
        assertEquals(listOf("nested", "release", "nested", "outer", "release", "outer"), order)
    }
}
