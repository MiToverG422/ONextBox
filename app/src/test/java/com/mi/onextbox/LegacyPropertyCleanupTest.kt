package com.mi.onextbox

import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LegacyPropertyCleanupTest {
    @get:Rule val workspace = TemporaryFolder()

    private val reported = listOf(
        "global_athena_policy", "launcher_region_mode", "notification_sinking",
        "notification_sinking_dp", "status_mobile_type", "status_mobile_type_hide_data_off",
        "status_mobile_type_hide_wifi",
    ).map { "persist.sys.oost.$it" }
    private val unknown = listOf("persist.sys.oost.status_mobile_type_extra", "oost.notification_sinking")

    @Test fun defaultPreviewListsEachReportedKeyOnceAndDoesNotWrite() {
        prepare()
        val output = runCleanup()
        assertEquals(reported, output.lines().filter { it.startsWith("persist.sys.oost.") })
        assertFalse(file("backup").exists())
        assertFalse(file("calls").exists())
    }

    @Test fun appCleansBothStoresWithoutCreatingBackupOrCallingSync() {
        prepare()
        stub("mktemp", "touch attempted-backup; exit 1")
        stub("sync", "touch attempted-sync; exit 1")
        file("allow-no-backup").createNewFile()
        val output = runCleanup("--apply-no-backup")
        assertEquals(reported.map { "-p --delete $it" }, file("calls").readLines())
        assertFalse(file("attempted-backup").exists())
        assertFalse(file("attempted-sync").exists())
        assertFalse(file("backup").exists())
        assertFalse(output.contains("private-value"))
        assertTrue(output.contains("名单内的旧属性已清除"))
        runCleanup("--apply-no-backup")
        assertEquals(reported.size, file("calls").readLines().size)
    }

    @Test fun appFailsVerificationWhenPropertiesRemain() {
        prepare()
        stub("resetprop", """
            if [ "$1" = -P ]; then cat disk; else echo "$*" >> calls; fi
        """)
        val output = runCleanup("--apply-no-backup", success = false)
        assertTrue(output.contains("仍有以下属性"))
        assertFalse(file("backup").exists())
    }

    @Test fun applyBacksUpBothValuesAndDeletesOnlyExactMatchesOnce() {
        prepare()
        val output = runCleanup("--apply")
        assertEquals(reported.map { "-p --delete $it" }, file("calls").readLines())
        for (store in listOf("disk", "live")) {
            assertEquals(reported.map { "$it=$store" }, file("backup/$store.txt").readLines())
        }
        for (name in unknown) assertEquals(1, output.lines().count { it.endsWith(" $name") })
        assertFalse(output.contains("private-value"))
        val repeat = runCleanup("--apply")
        assertTrue(repeat.contains("仅发现未识别的属性"))
        assertEquals(reported.size, file("calls").readLines().size)
    }

    @Test fun diskOnlyEmptyValueAndLiveAliasStillUseTheirOriginalDeleteModes() {
        prepare()
        file("disk").writeText("[persist.sys.oost.navigation_handle_color]: []\n")
        file("live").writeText("[oost.navigation_handle_color]: [1]\n")
        runCleanup("--apply")
        assertEquals(listOf("--delete oost.navigation_handle_color", "-p --delete persist.sys.oost.navigation_handle_color"),
            file("calls").readLines())
        assertEquals("persist.sys.oost.navigation_handle_color=", file("backup/disk.txt").readLines().single())
        assertEquals("oost.navigation_handle_color=1", file("backup/live.txt").readLines().single())
    }

    @Test fun unreadableDiskOrFailedBackupStopsBeforeDeletion() {
        prepare()
        file("disk").writeText("[ro.build.version.sdk]: [37]\n")
        runCleanup("--apply", success = false)
        assertFalse(file("backup").exists())
        file("disk").writeText("[${reported.first()}]: [1]\n")
        file("backup").mkdir()
        runCleanup("--apply", success = false)
        assertFalse(file("calls").exists())
    }

    private fun file(name: String) = File(workspace.root, name)

    private fun prepare() {
        for (store in listOf("disk", "live")) {
            file(store).writeText(reported.joinToString("") { "[$it]: [$store]\n" })
        }
        file("unrecognized").writeText(unknown.joinToString("") { "[$it]: [private-value]\n" })
        stub("id", "echo 0")
        stub("mktemp", "mkdir backup && echo ./backup")
        stub("sync", "true")
        stub("getprop", """
            echo '[ro.build.version.sdk]: [37]'
            cat unrecognized
            if [ ! -f calls ]; then cat live; fi
        """)
        stub("resetprop", """
            if [ "$1" = -P ]; then
                echo '[persist.other]: [1]'
                cat unrecognized
                if [ ! -f calls ]; then cat disk; fi
            else
                [ -f allow-no-backup ] || { [ -s backup/disk.txt ] && [ -s backup/live.txt ]; } || exit 1
                echo "$*" >> calls
            fi
        """)
    }

    private fun stub(name: String, body: String) {
        file(name).apply {
            writeText("#!/bin/bash\n" + body.trimIndent() + "\n")
            setExecutable(true)
        }
    }

    private fun runCleanup(vararg args: String, success: Boolean = true): String {
        val bash = listOf("C:/Program Files/Git/bin/bash.exe", "/bin/bash", "/usr/bin/bash")
            .map(::File).firstOrNull { it.isFile }
        assumeTrue("Bash required for property cleanup tests", bash != null)
        val script = listOf(File("../scripts"), File("scripts"))
            .map { File(it, "cleanup-onextbox-props.sh") }.first { it.isFile }
        val process = ProcessBuilder(requireNotNull(bash).path, "--noprofile", "--norc", "-s", "--", *args)
            .directory(workspace.root).redirectErrorStream(true).start()
        process.outputStream.bufferedWriter().use {
            it.write("""
                export PATH="${'$'}PWD:/usr/bin:/bin"
                for tool in id getprop resetprop mktemp sync; do
                    [ "${'$'}(command -v "${'$'}tool")" = "${'$'}PWD/${'$'}tool" ] || exit 99
                done
            """.trimIndent() + "\n")
            it.write(script.readText().replace("\r\n", "\n"))
        }
        if (!process.waitFor(15, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            error("Property cleanup test timed out")
        }
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(output, if (success) 0 else 1, process.exitValue())
        return output
    }
}
