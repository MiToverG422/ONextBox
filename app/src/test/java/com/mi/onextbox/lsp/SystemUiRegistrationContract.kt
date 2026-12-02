package com.mi.onextbox.lsp

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** Shared source contract for features owned by the primary SystemUI dispatcher. */
internal fun assertSystemUiColorOs17Registration(hook: String) {
    fun source(name: String) = listOf(
        File("src/main/java/com/mi/onextbox/lsp/$name.kt"),
        File("app/src/main/java/com/mi/onextbox/lsp/$name.kt"),
    ).first { it.isFile }.readText()

    val entry = source("OosLspModuleEntry")
    val dispatcher = source("SystemUiHookDispatcher")
    val invocation = Regex("\\b${Regex.escape(hook)}\\.hook\\(")
    assertEquals("$hook must not retain the old entry registration", 0, invocation.findAll(entry).count())
    assertEquals("$hook must have one ColorOS 17 registration", 1, invocation.findAll(dispatcher).count())
    val colorOs17 = sourceBlock(dispatcher, dispatcher.indexOf("private fun installColorOs17(classLoader: ClassLoader)"))
    assertTrue("$hook must be inside the ColorOS 17 adapter", colorOs17.contains("$hook.hook(classLoader)"))

    val route = "SystemUiHookDispatcher.install(profile, classLoader, target.sourceDir, processName)"
    assertEquals("SystemUI must have one dispatcher route", 1, Regex(Regex.escape(route)).findAll(entry).count())
    val call = entry.indexOf(route)
    val systemUi = sourceBlock(entry, entry.lastIndexOf("if (packageName == PACKAGE_SYSTEM_UI)", call))
    assertTrue("Dispatcher route must be restricted to SystemUI", systemUi.contains(route))
    assertTrue("SystemUI must return before generic package dispatch", Regex("\\breturn\\b").containsMatchIn(systemUi.substringAfter(route)))
}

private fun sourceBlock(source: String, declaration: Int): String {
    assertTrue("Expected declaration is missing", declaration >= 0)
    // Keep offsets while ignoring braces inside ordinary strings and comments.
    val code = Regex("/\\*.*?\\*/|//[^\\r\\n]*|\"(?:\\\\.|[^\"\\\\])*\"", RegexOption.DOT_MATCHES_ALL)
        .replace(source) { " ".repeat(it.value.length) }
    val start = code.indexOf('{', declaration)
    assertTrue("Expected declaration body is missing", start >= 0)
    var depth = 0
    for (index in start until code.length) {
        when (code[index]) {
            '{' -> depth++
            '}' -> if (--depth == 0) return source.substring(start, index + 1)
        }
    }
    error("Unterminated declaration body")
}
