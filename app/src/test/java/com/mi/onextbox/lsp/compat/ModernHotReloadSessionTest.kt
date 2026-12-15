package com.mi.onextbox.lsp.compat

import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ModernHotReloadSessionTest {
    @Test fun directAndKeyedHandlesRetireOnceEvenAfterManualRemovalAndReplacement() {
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(false, installer::install)
        val owner = HookActivationScope("feature")
        owner.run {
            val manual = session.install(target("first"), hooker("manual"))
            manual.unhook()
            session.install(target("first"), hooker("replace")).replaceHook(hooker("new"))
            session.install(target("second"), hooker("keyed"), "feature:keyed")
        }
        owner.close()
        owner.close()
        assertEquals(listOf(1, 0, 1), installer.installed.map { it.unhookCalls })
        assertEquals(1, installer.installed[1].replacement!!.unhookCalls)
        assertFalse(session.healthy)
    }

    @Test fun scopedSlotsSurviveOffOnCyclesAndLeaveSharedMethodsIndependent() {
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(false, installer::install)
        val method = target("first")
        val core = session.install(method, hooker("always"))
        val keys = mutableListOf<String?>()
        repeat(3) {
            val feature = HookActivationScope("foo")
            feature.run { keys += session.install(method, hooker("foo")).id }
            feature.close()
        }
        val other = HookActivationScope("bar")
        other.run { assertFalse(session.install(method, hooker("bar")).id in keys) }
        assertEquals(1, keys.distinct().size)
        assertFalse(core.id in keys)
        assertEquals(id(1), session.install(method, hooker("another core")).id)
    }

    @Test fun directCallbackMigrationRetainsBothSharedSlotsAndTheNewHandleOwner() {
        val installer = RecordingInstaller()
        val method = target("first")
        val old = listOf(FakeHandle(method, id(0)), FakeHandle(method, id(1)))
        val session = ModernHotReloadSession.Session(true, installer::install, old.map { method },
            previousKeys = old.map { HotReloadHookKey(method, it.id!!) }, migrateDirectIds = true)
        val owner = HookActivationScope("foo")
        owner.run { session.install(method, hooker("foo")) }
        session.install(method, hooker("core"))
        session.commit(old)
        owner.close()
        assertEquals(1, installer.installed.single().unhookCalls)
        assertTrue(old.first().replacement!!.active)
        assertEquals(1, old.last().unhookCalls)
    }

    @Test fun onlyAnUnsharedFirstSlotCanRetireWithoutMaterializingItsDisabledOwner() {
        val method = target("first")
        val installer = RecordingInstaller()
        val old = FakeHandle(method, id(0))
        val session = ModernHotReloadSession.Session(true, installer::install, listOf(method),
            previousKeys = listOf(HotReloadHookKey(method, id(0))))
        assertTrue(session.ownsSingleLegacySlot(method))
        assertFalse(session.ownsSingleLegacySlot(target("second")))
        session.acceptEmptyHookSet()
        session.retireLegacyFirstSlot(method)
        session.commit(listOf(old))
        assertEquals(1, old.unhookCalls)
        assertTrue(installer.installed.isEmpty())
        for (ids in listOf(listOf(id(0), id(1)), listOf("stable"), listOf(id(1)))) {
            val shared = ModernHotReloadSession.Session(true, installer::install, ids.map { method },
                previousKeys = ids.map { HotReloadHookKey(method, it) })
            assertFalse(shared.ownsSingleLegacySlot(method))
        }
    }

    @Test fun positionalHookCanMoveIntoOneDirectOwnerButNeverGuessBetweenOwners() {
        val method = target("first")
        for (owners in 1..2) {
            val old = FakeHandle(method, id(0))
            val installer = RecordingInstaller()
            val session = ModernHotReloadSession.Session(true, installer::install, listOf(method),
                previousKeys = listOf(HotReloadHookKey(method, id(0))))
            repeat(owners) { n ->
                HookActivationScope("feature$n").run { session.install(method, hooker("direct$n")) }
            }
            if (owners == 1) {
                session.commit(listOf(old))
                assertEquals(1, old.unhookCalls)
                assertTrue(installer.installed.single().id!!.startsWith(HookActivationScope.ID_PREFIX))
            } else {
                assertThrows(IllegalStateException::class.java) { session.commit(listOf(old)) }
                assertUntouched(old)
                assertTrue(installer.installed.isEmpty())
            }
        }
    }

    @Test fun uniqueLegacySlotCanBecomeARegistryKeyButAmbiguousAndUnrelatedHooksAreProtected() {
        val method = target("first")
        val key = ModernHookRegistry.FEATURE_ID_PREFIX + "divider"
        fun migrate(old: List<FakeHandle>, second: Boolean = false) {
            val installer = RecordingInstaller()
            val session = ModernHotReloadSession.Session(true, installer::install, old.map { it.executable },
                previousKeys = old.map { HotReloadHookKey(it.executable, it.id!!) })
            session.install(method, hooker("divider"), key)
            if (second) session.install(method, hooker("second"), "$key:other")
            session.commit(old)
        }
        val unique = FakeHandle(method, id(0))
        migrate(listOf(unique))
        assertEquals(1, unique.unhookCalls)
        for ((old, second) in listOf(
            listOf(FakeHandle(method, id(0)), FakeHandle(method, id(1))) to false,
            listOf(FakeHandle(method, id(0))) to true,
            listOf(FakeHandle(method, "$key:old")) to false,
            listOf(FakeHandle(method, id(0)), FakeHandle(method, "$key:old")) to false,
            listOf(FakeHandle(target("second"), id(0))) to false,
        )) {
            assertThrows(IllegalStateException::class.java) { migrate(old, second) }
            assertUntouched(*old.toTypedArray())
        }
    }

    @Test
    fun stagingExposesOnlyACopyOfPreviousHostTargetsUntilCommit() {
        val installer = RecordingInstaller()
        val oldTargets = arrayListOf<Executable>(target("first"))
        val session = ModernHotReloadSession.Session(true, installer::install, oldTargets)
        oldTargets.clear()
        assertEquals(listOf(target("first")), session.previousTargets)
        session.install(target("first"), hooker("replacement"))
        session.commit(listOf(FakeHandle(target("first"), id(0))))
        assertTrue(session.previousTargets.isEmpty())
    }

    @Test
    fun initialAndFailedSessionsDoNotRetainPreviousTargets() {
        val targets = listOf<Executable>(target("first"))
        val initial = ModernHotReloadSession.Session(false, previousTargets = targets)
        assertTrue(initial.previousTargets.isEmpty())
        val staged = ModernHotReloadSession.Session(true, previousTargets = targets)
        assertEquals(targets, staged.previousTargets)
        staged.markFailed()
        assertTrue(staged.previousTargets.isEmpty())
    }

    @Test
    fun initialInstallAssignsStableIdsPerExecutable() {
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(false, installer::install)
        val firstHooker = hooker("first")
        val secondHooker = hooker("second")
        val thirdHooker = hooker("third")

        val first = session.install(target("first"), firstHooker)
        val second = session.install(target("first"), secondHooker)
        val third = session.install(target("second"), thirdHooker)

        assertEquals(listOf(id(0), id(1), id(0)), installer.calls.map { it.id })
        assertEquals(listOf(target("first"), target("first"), target("second")),
            installer.calls.map { it.executable })
        assertSame(firstHooker, installer.calls[0].hooker)
        assertSame(secondHooker, installer.calls[1].hooker)
        assertSame(thirdHooker, installer.calls[2].hooker)
        assertEquals(id(0), first.id)
        assertEquals(id(1), second.id)
        assertEquals(id(0), third.id)
        assertTrue(session.healthy)
        assertTrue(session.hasCommittedHooks)
    }

    @Test
    fun stagingBuildsHandlesWithoutInstallingHooks() {
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(true, installer::install)

        assertFalse(session.healthy)
        assertFalse(session.hasCommittedHooks)
        val pending = session.install(target("first"), hooker("pending"))

        assertEquals(target("first"), pending.executable)
        assertEquals(id(0), pending.id)
        assertTrue(installer.calls.isEmpty())
        assertTrue(session.healthy)
        assertFalse(session.hasCommittedHooks)
    }

    @Test
    fun commitAtomicallyReplacesPreviousHooksWithoutUnhookOrReinstall() {
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(true, installer::install)
        val old = FakeHandle(target("first"), id(0))
        val replacementHooker = hooker("replacement")
        val pending = session.install(target("first"), replacementHooker)

        session.commit(listOf(old))

        assertEquals(1, old.replaceCalls.size)
        assertSame(replacementHooker, old.replaceCalls.single())
        assertFalse(old.active)
        assertNotNull(old.replacement)
        assertTrue(old.replacement!!.active)
        assertEquals(0, old.unhookCalls)
        assertTrue(installer.calls.isEmpty())
        assertTrue(session.healthy)
        assertTrue(session.hasCommittedHooks)

        // The staged handle now delegates to the new generation, never the invalid old handle.
        pending.unhook()
        pending.unhook()
        assertEquals(1, old.replacement!!.unhookCalls)
        assertEquals(0, old.unhookCalls)
    }

    @Test
    fun commitUsesInstallerOnlyForNewTargets() {
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(true, installer::install)
        val old = FakeHandle(target("first"), id(0))
        val addedHooker = hooker("added")
        session.install(target("first"), hooker("replacement"))
        session.install(target("second"), addedHooker)

        session.commit(listOf(old))

        assertEquals(1, old.replaceCalls.size)
        assertEquals(1, installer.calls.size)
        assertEquals(target("second"), installer.calls.single().executable)
        assertEquals(id(0), installer.calls.single().id)
        assertSame(addedHooker, installer.calls.single().hooker)
        assertEquals(0, old.unhookCalls)
    }

    @Test
    fun explicitlyRetiredLegacySlotIsRemovedOnlyAfterAllOtherHooksAreCovered() {
        val keep = FakeHandle(target("first"), id(0))
        val retired = FakeHandle(target("second"), id(0))
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(true, installer::install, listOf(keep.executable, retired.executable))
        session.install(keep.executable, hooker("replacement"))
        session.retireLegacyFirstSlot(retired.executable)
        session.commit(listOf(keep, retired))
        assertEquals(1, keep.replaceCalls.size)
        assertEquals(1, retired.unhookCalls)
        assertTrue(installer.calls.isEmpty())
    }

    @Test
    fun completedInactiveDispatchCanReplaceAnEmptyGeneration() {
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(true, installer::install)
        assertFalse(session.healthy)

        session.acceptEmptyHookSet()
        session.commit(emptyList())

        assertTrue(session.healthy)
        assertTrue(installer.calls.isEmpty())
    }

    @Test
    fun inactiveDispatchMayRetireItsFinalHookButCannotOmitUnrelatedCoverage() {
        val executable = target("first")
        val ownedId = "onextbox.systemui.v1:old-optimization"
        val old = FakeHandle(executable, ownedId)
        val keep = FakeHandle(executable, id(0))
        val installer = RecordingInstaller()

        val rejected = ModernHotReloadSession.Session(true, installer::install, listOf(executable, executable))
        rejected.acceptEmptyHookSet()
        rejected.retireStableHook(executable, ownedId)
        assertThrows(IllegalStateException::class.java) { rejected.commit(listOf(old, keep)) }
        assertUntouched(old, keep)

        val accepted = ModernHotReloadSession.Session(true, installer::install, listOf(executable))
        accepted.acceptEmptyHookSet()
        accepted.retireStableHook(executable, ownedId)
        accepted.commit(listOf(old))
        assertEquals(1, old.unhookCalls)
        assertTrue(accepted.hasCommittedHooks)
        assertTrue(accepted.healthy)
        assertTrue(installer.calls.isEmpty())
    }

    @Test
    fun explicitLegacySlotsCanMigrateIndependentCallbacksOnTheSameMethod() {
        val executable = target("first")
        val oldFirst = FakeHandle(executable, id(0))
        val oldSecond = FakeHandle(executable, id(1))
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(
            true, installer::install, listOf(executable, executable),
            previousKeys = listOf(HotReloadHookKey(executable, id(0)), HotReloadHookKey(executable, id(1))),
        )
        session.install(executable, hooker("second"), "feature:second", legacySlot = 1)
        session.install(executable, hooker("first"), "feature:first", legacySlot = 0)

        session.commit(listOf(oldFirst, oldSecond))

        assertEquals(listOf("feature:second", "feature:first"), installer.calls.map { it.id })
        assertEquals(1, oldFirst.unhookCalls)
        assertEquals(1, oldSecond.unhookCalls)
    }

    @Test
    fun stablePredecessorWinsEvenIfAnotherOwnerHasItsOldPositionalSlot() {
        val executable = target("first")
        val existing = FakeHandle(executable, "feature:first")
        val other = FakeHandle(executable, id(0))
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(
            true, installer::install, listOf(executable, executable),
            previousKeys = listOf(HotReloadHookKey(executable, "feature:first"), HotReloadHookKey(executable, id(0))),
        )
        session.install(executable, hooker("stable"), "feature:first", legacySlot = 0)
        session.install(executable, hooker("positional"))

        session.commit(listOf(existing, other))

        assertTrue(installer.calls.isEmpty())
        assertEquals(1, existing.replaceCalls.size)
        assertEquals(1, other.replaceCalls.size)
    }

    @Test
    fun aSharedLegacyTargetCannotBeDropped() {
        val handles = listOf(FakeHandle(target("first"), id(0)), FakeHandle(target("first"), id(1)))
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(true, installer::install, handles.map { it.executable })
        session.retireLegacyFirstSlot(target("first"))
        session.install(target("second"), hooker("new"))
        assertThrows(IllegalStateException::class.java) { session.commit(handles) }
        assertUntouched(*handles.toTypedArray())
        assertTrue(installer.calls.isEmpty())
    }

    @Test
    fun bothPreviousVisibilitySlotsCanBeRetiredWithoutReplacingTheirTarget() {
        val retired = listOf(FakeHandle(target("first"), id(0)), FakeHandle(target("first"), id(1)))
        val keep = FakeHandle(target("second"), id(0))
        val handles = retired + keep
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(true, installer::install, handles.map { it.executable })
        session.retireLegacySlots(retired.first().executable, 2)
        session.install(keep.executable, hooker("replacement"))

        session.commit(handles)

        assertEquals(listOf(1, 1), retired.map { it.unhookCalls })
        assertEquals(1, keep.replaceCalls.size)
        assertTrue(installer.calls.isEmpty())
    }

    @Test
    fun migrateFeatureToStableIdWhenItSharedAnOldPositionalTarget() {
        val executable = target("first")
        val oldFeature = FakeHandle(executable, id(0))
        val oldCore = FakeHandle(executable, id(1))
        val featureId = "onextbox.systemui.v1:feature"
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(
            true, installer::install, listOf(executable, executable), migratePositionalIds = true,
        )
        val feature = session.install(executable, hooker("feature"), stableId = featureId)
        val core = hooker("core")
        session.install(executable, core)
        session.commit(listOf(oldFeature, oldCore))

        assertSame(core, oldFeature.replaceCalls.single())
        assertEquals(1, oldCore.unhookCalls)
        assertEquals(featureId, installer.calls.single().id)

        feature.unhook()
        val reenabled = session.install(executable, hooker("reenabled"), stableId = featureId)
        assertEquals(featureId, reenabled.id)
    }

    @Test
    fun missingPreviousTargetAbortsBeforeChangingAnyHook() {
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(true, installer::install)
        val first = FakeHandle(target("first"), id(0))
        val missing = FakeHandle(target("second"), id(0))
        session.install(target("first"), hooker("replacement"))
        session.install(target("third"), hooker("addition"))

        assertThrows(IllegalStateException::class.java) { session.commit(listOf(first, missing)) }

        assertUntouched(first, missing)
        assertTrue(installer.calls.isEmpty())
        assertFalse(session.hasCommittedHooks)
        assertFalse(session.healthy)
    }

    @Test
    fun untaggedPreviousHandleAbortsBeforeChangingAnyHook() {
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(true, installer::install)
        val tagged = FakeHandle(target("first"), id(0))
        val untagged = FakeHandle(target("second"), null)
        session.install(target("first"), hooker("replacement"))
        session.install(target("second"), hooker("replacement"))

        assertThrows(IllegalStateException::class.java) { session.commit(listOf(tagged, untagged)) }

        assertUntouched(tagged, untagged)
        assertTrue(installer.calls.isEmpty())
        assertFalse(session.hasCommittedHooks)
        assertFalse(session.healthy)
    }

    @Test
    fun duplicatePreviousKeysAbortBeforeChangingAnyHook() {
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(true, installer::install)
        val first = FakeHandle(target("first"), id(0))
        val duplicate = FakeHandle(target("first"), id(0))
        session.install(target("first"), hooker("replacement"))

        assertThrows(IllegalStateException::class.java) { session.commit(listOf(first, duplicate)) }

        assertUntouched(first, duplicate)
        assertTrue(installer.calls.isEmpty())
        assertFalse(session.hasCommittedHooks)
        assertFalse(session.healthy)
    }

    @Test
    fun canceledStagedAdditionIsNotInstalledDuringCommit() {
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(true, installer::install)
        val old = FakeHandle(target("first"), id(0))
        session.install(target("first"), hooker("replacement"))
        val canceled = session.install(target("second"), hooker("canceled"))

        canceled.unhook()
        canceled.unhook()
        session.commit(listOf(old))

        assertEquals(1, old.replaceCalls.size)
        assertTrue(installer.calls.isEmpty())
        assertTrue(session.healthy)
        assertTrue(session.hasCommittedHooks)
    }

    @Test
    fun cancelingARequiredReplacementDoesNotSatisfyCoverage() {
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(true, installer::install)
        val required = FakeHandle(target("first"), id(0))
        val canceled = session.install(target("first"), hooker("canceled"))
        session.install(target("second"), hooker("addition"))
        canceled.unhook()

        assertThrows(IllegalStateException::class.java) { session.commit(listOf(required)) }

        assertUntouched(required)
        assertTrue(installer.calls.isEmpty())
        assertFalse(session.hasCommittedHooks)
    }

    @Test
    fun swallowedInitialInstallFailureStillMarksSessionUnhealthy() {
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(false, installer::install)
        session.install(target("first"), hooker("working"))
        installer.failFor = target("second")

        val failed = runCatching { session.install(target("second"), hooker("failure")) }
        session.install(target("third"), hooker("later success"))

        assertTrue(failed.isFailure)
        assertSame(installer.failure, failed.exceptionOrNull())
        assertFalse(session.healthy)
        assertTrue(session.hasCommittedHooks)
        assertEquals(3, installer.calls.size)
        assertTrue(installer.installed.all { it.active && it.unhookCalls == 0 })
    }

    @Test
    fun explicitlyFailedStagingSessionDoesNotReplaceWorkingHooks() {
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(true, installer::install)
        val old = FakeHandle(target("first"), id(0))
        session.install(target("first"), hooker("replacement"))
        session.markFailed()

        assertThrows(IllegalStateException::class.java) { session.commit(listOf(old)) }

        assertUntouched(old)
        assertTrue(installer.calls.isEmpty())
        assertFalse(session.hasCommittedHooks)
    }

    @Test
    fun midCommitFailurePreservesSuccessfulReplacementsAndUntouchedOldHooks() {
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(true, installer::install)
        val first = FakeHandle(target("first"), id(0))
        val failing = FakeHandle(target("second"), id(0))
        val untouched = FakeHandle(target("third"), id(0))
        val failure = IllegalStateException("native replacement failed")
        failing.replaceFailure = failure
        session.install(target("first"), hooker("replacement one"))
        session.install(target("second"), hooker("replacement two"))
        session.install(target("third"), hooker("replacement three"))

        val thrown = assertThrows(IllegalStateException::class.java) {
            session.commit(listOf(first, failing, untouched))
        }

        assertSame(failure, thrown)
        assertFalse(first.active)
        assertTrue(first.replacement!!.active)
        assertEquals(0, first.unhookCalls)
        assertEquals(0, first.replacement!!.unhookCalls)
        assertTrue(failing.active)
        assertEquals(1, failing.replaceCalls.size)
        assertEquals(0, failing.unhookCalls)
        assertNull(failing.replacement)
        assertUntouched(untouched)
        assertTrue(installer.calls.isEmpty())
        assertTrue(session.hasCommittedHooks)
        assertFalse(session.healthy)

        // A failed partially committed generation cannot repeat replacement against invalid handles.
        assertThrows(IllegalStateException::class.java) {
            session.commit(listOf(first, failing, untouched))
        }
        assertEquals(1, first.replaceCalls.size)
        assertEquals(1, failing.replaceCalls.size)
        assertUntouched(untouched)
    }

    @Test
    fun newTargetInstallFailureDoesNotRemoveEarlierSuccessfulReplacements() {
        val installer = RecordingInstaller().apply { failFor = target("second") }
        val session = ModernHotReloadSession.Session(true, installer::install)
        val old = FakeHandle(target("first"), id(0))
        session.install(target("first"), hooker("replacement"))
        session.install(target("second"), hooker("addition"))

        assertThrows(IllegalStateException::class.java) { session.commit(listOf(old)) }

        assertTrue(old.replacement!!.active)
        assertEquals(0, old.unhookCalls)
        assertEquals(0, old.replacement!!.unhookCalls)
        assertEquals(1, installer.calls.size)
        assertTrue(session.hasCommittedHooks)
        assertFalse(session.healthy)
    }

    @Test
    fun aSuccessfulCommitCannotBeRepeated() {
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(true, installer::install)
        val old = FakeHandle(target("first"), id(0))
        session.install(target("first"), hooker("replacement"))
        session.commit(listOf(old))

        assertThrows(IllegalStateException::class.java) { session.commit(listOf(old)) }

        assertEquals(1, old.replaceCalls.size)
        assertEquals(0, old.unhookCalls)
        assertTrue(installer.calls.isEmpty())
        assertTrue(session.healthy)
        assertTrue(session.hasCommittedHooks)
    }

    @Test
    fun emptyStagingSessionCannotCommit() {
        val installer = RecordingInstaller()
        val session = ModernHotReloadSession.Session(true, installer::install)

        assertThrows(IllegalStateException::class.java) { session.commit(emptyList()) }

        assertFalse(session.healthy)
        assertFalse(session.hasCommittedHooks)
        assertTrue(installer.calls.isEmpty())
    }

    @Test fun legacyNetworkArtworkKeepsItsOwnSlotAndRunsAfterLateFiveGaValidation() {
        for (oldFiveGa in listOf(false, true)) {
            val method = target("first")
            val old = (0..if (oldFiveGa) 1 else 0).map { FakeHandle(method, id(it)) }
            val installer = RecordingInstaller()
            val replacement = ModernHotReloadSession.Session(
                true, installer::install, old.map { method },
                previousKeys = old.map { HotReloadHookKey(method, it.id!!) },
            )
            if (oldFiveGa) replacement.install(method, hooker("validate"), "fiveGa", legacySlot = 0)
            replacement.install(method, hooker("artwork"), "artwork", legacySlot = old.lastIndex,
                priority = XposedInterface.PRIORITY_DEFAULT - 1)
            replacement.commit(old)
            if (!oldFiveGa) replacement.install(method, hooker("validate"), "fiveGa")
            val installed = installer.calls.associateBy { it.id }
            assertTrue(installed.getValue("fiveGa").priority > installed.getValue("artwork").priority)
            assertTrue(old.all { it.unhookCalls == 1 })
        }
    }

    private data class Installation(
        val executable: Executable,
        val id: String,
        val hooker: XposedInterface.Hooker,
        val priority: Int,
    )

    private class RecordingInstaller {
        val calls = mutableListOf<Installation>()
        val installed = mutableListOf<FakeHandle>()
        val failure = IllegalStateException("installer failed")
        var failFor: Executable? = null

        fun install(executable: Executable, id: String, hooker: XposedInterface.Hooker, priority: Int): FakeHandle {
            calls += Installation(executable, id, hooker, priority)
            if (executable == failFor) throw failure
            return FakeHandle(executable, id).also(installed::add)
        }
    }

    /** Models native handle invalidation: replacement failures leave the old hook active. */
    private class FakeHandle(
        private val target: Executable,
        private val hookId: String?,
    ) : XposedInterface.HookHandle {
        var active = true
            private set
        var unhookCalls = 0
            private set
        val replaceCalls = mutableListOf<XposedInterface.Hooker>()
        var replaceFailure: Throwable? = null
        var replacement: FakeHandle? = null
            private set

        override fun getExecutable(): Executable = target
        override fun getId(): String? = hookId

        override fun unhook() {
            unhookCalls++
            active = false
        }

        override fun replaceHook(hooker: XposedInterface.Hooker): XposedInterface.HookHandle {
            check(active) { "Native hook handle is no longer valid" }
            replaceCalls += hooker
            replaceFailure?.let { throw it }
            active = false
            return FakeHandle(target, hookId).also { replacement = it }
        }
    }

    private fun assertUntouched(vararg handles: FakeHandle) {
        handles.forEach {
            assertTrue(it.active)
            assertEquals(0, it.unhookCalls)
            assertTrue(it.replaceCalls.isEmpty())
            assertNull(it.replacement)
        }
    }

    private fun hooker(label: String): XposedInterface.Hooker = XposedInterface.Hooker { label }
    private fun target(name: String): Executable = Fixture::class.java.getDeclaredMethod(name)
    private fun id(slot: Int): String = "onextbox.reload.v1:$slot"

    @Suppress("unused")
    private class Fixture {
        fun first() = Unit
        fun second() = Unit
        fun third() = Unit
    }
}
