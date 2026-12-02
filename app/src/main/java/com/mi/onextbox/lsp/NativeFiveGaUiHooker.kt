package com.mi.onextbox.lsp

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.telephony.ServiceState
import android.telephony.TelephonyDisplayInfo
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import com.mi.onextbox.lsp.compat.ModernHotReloadSession
import com.mi.onextbox.lsp.compat.SafeModeRuntime
import com.mi.onextbox.lsp.compat.ModernReflect as Reflect
import io.github.libxposed.api.XposedInterface
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import java.lang.reflect.Executable
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal object NativeFiveGaUiHooker {
    private const val TAG = "ONextBox-Native5GA-UI"
    private const val REPO = "com.android.systemui.statusbar.pipeline.mobile.data.repository.prod.MobileConnectionRepositoryImpl"
    private const val RESOLVED = "com.android.systemui.statusbar.pipeline.mobile.data.model.ResolvedNetworkType"
    private const val TEXT = "com.android.systemui.statusbar.pipeline.mobile.domain.model.OplusNetworkTypeTextModel"
    private const val GROUP = "com.android.settingslib.SignalIcon\$MobileIconGroup"

    private const val OWNER = "native-fivega:ui"
    private const val INPUTS = "native-fivega:stock-inputs"
    // Only ROM-owned observations survive a toggle or generation change. The phone must qualify again.
    private val stockInputs = WeakIdentityMap<List<Any?>>()

    fun replacingLegacyUi() =
        HotReloadLifecycle.hasRestoredState(OWNER) && !HotReloadLifecycle.hasRestoredState(INPUTS)

    fun hook(loader: ClassLoader) {
        (HotReloadLifecycle.restoredState(INPUTS) as? List<*>)?.forEach { item ->
            val row = item as? List<*> ?: return@forEach
            val repo = row.firstOrNull() ?: return@forEach
            if (row.size == 5) stockInputs[repo] = row.drop(1)
        }
        HotReloadLifecycle.register(INPUTS, capture = {
            stockInputs.entries().map { (repo, input) -> listOf(repo) + input }
        })
        if (replacingLegacyUi()) {
            ModernHotReloadSession.current?.let { previous ->
                previous.previousTargets.filter(::oldFlowFactory).forEach(previous::retireLegacyFirstSlot)
            }
        }
        SystemUiHookActivation.installReversible(
            OWNER, setOf(NativeFiveGaSettings.ENABLED),
            { NativeFiveGaSettings.getEnabled() && !SafeModeRuntime.blocked },
        ) { Runtime(loader).install() }
    }

    internal class Projection {
        var owned: Any? = null
            private set

        fun select(native: Any, current: Any?, enhance: Boolean, make: () -> Any): Any {
            if (!enhance) {
                owned = null
                return native
            }
            val candidate = owned ?: make()
            // StateFlow retains its OLD instance on equality. Adopt that exact instance
            // when the ROM hands a genuine 5GA display back to the module.
            return (current?.takeIf { it == candidate } ?: candidate).also { owned = it }
        }

        fun canReplace(current: Any, native: Any) = current === owned || current == native
        fun showsNative(current: Any?, native: Any?, stockIsFiveGa: Boolean) =
            stockIsFiveGa && current != null && current == native
    }

    private fun oldFlowFactory(method: Executable): Boolean {
        val parameters = method.parameterTypes.map { it.name }
        return when (method.declaringClass.name) {
            REPO -> method is java.lang.reflect.Constructor<*> && parameters.size == 15 &&
                parameters[0] == "int" && parameters[1] == "android.content.Context" &&
                parameters[2] == "kotlinx.coroutines.flow.Flow" && parameters.last() == "kotlinx.coroutines.CoroutineScope"
            "kotlinx.coroutines.flow.FlowKt__ZipKt" -> method.name == "combine" &&
                parameters == List(5) { "kotlinx.coroutines.flow.Flow" } + "kotlin.jvm.functions.Function6"
            "kotlinx.coroutines.flow.FlowKt__ShareKt" -> method.name == "stateIn" &&
                parameters == listOf("kotlinx.coroutines.flow.Flow", "kotlinx.coroutines.CoroutineScope",
                    "kotlinx.coroutines.flow.SharingStarted", "java.lang.Object")
            else -> false
        }
    }

    private class Runtime(private val loader: ClassLoader) {
        private fun type(name: String) = HostClassLookup.load(name, false, loader)
        private val main = Handler(Looper.getMainLooper())
        private val sessions = WeakIdentityMap<Session>()
        private val emitting = ThreadLocal<Session>()
        private val resolvedTokens = WeakIdentityMap<Token>()
        private val groupTokens = WeakIdentityMap<Token>()
        private val modelTokens = WeakIdentityMap<Token>()
        private val iconTokens = WeakIdentityMap<Token>()
        private val textBindings = WeakIdentityMap<Bound>()
        private val iconBindings = WeakIdentityMap<Bound>()
        private val delivered = AtomicBoolean()
        private val renderedPaths = ConcurrentHashMap.newKeySet<String>()
        private val failed = AtomicBoolean()
        private val continuation = type("kotlin.coroutines.Continuation")
        private val repoType = type(REPO)
        private val transformType = type("$REPO\$resolvedNetworkType\$3")
        private val emitterType = type("kotlinx.coroutines.flow.FlowKt__ZipKt\$combine\$\$inlined\$combineUnsafe\$FlowKt__ZipKt\$3\$2")
        private val emitterTransform = emitterType.getDeclaredField("\$transform\$inlined").apply { isAccessible = true }
        private val emitterCollector = emitterType.getDeclaredField("L\$0").apply { isAccessible = true }
        private val emitterLabel = emitterType.getDeclaredField("label").apply { isAccessible = true }
        private val readOnly = type("kotlinx.coroutines.flow.ReadonlyStateFlow")
        private val delegate = readOnly.getDeclaredField("\$\$delegate_0").apply { isAccessible = true }
        private val stateImpl = type("kotlinx.coroutines.flow.StateFlowImpl")
        private val compareAndSet = stateImpl.getMethod("compareAndSet", Any::class.java, Any::class.java)
        private val getValue = type("kotlinx.coroutines.flow.StateFlow").getMethod("getValue")
        private val lookup = type(RESOLVED).getMethod("getLookupKey")
        private val overrideConstructor = type("$RESOLVED\$OverrideNetworkType").getConstructor(String::class.java)
        private val callbackField = repoType.getDeclaredField("callbackEvents").apply { isAccessible = true }
        private val resolvedField = repoType.getDeclaredField("resolvedNetworkType").apply { isAccessible = true }
        private val transformOwner = transformType.getDeclaredField("this\$0").apply { isAccessible = true }
        private val groupType = type(GROUP)
        private val groupConstructor = groupType.getConstructor(String::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        private val groupName = type("com.android.settingslib.SignalIcon\$IconGroup").getField("name")
        private val groupDescription = groupType.getField("dataContentDescription")
        private val groupDataType = groupType.getField("dataType")
        private val textType = type("$TEXT\$DefaultNetworkTypeText")
        private val textConstructor = textType.getConstructor(groupType)
        private val textGroup = textType.getMethod("getIconGroup")
        private val defaultIcon = type("com.android.systemui.statusbar.pipeline.mobile.domain.model.NetworkTypeIconModel\$DefaultIcon")
            .getConstructor(groupType)
        private val suspended = type("kotlin.coroutines.intrinsics.CoroutineSingletons").getField("COROUTINE_SUSPENDED").get(null)
        private val mobileCompanion = type("com.oplus.systemui.statusbar.policy.MobileIconSets").getField("Companion").get(null)
        private val gaKey = type("com.oplus.systemui.statusbar.policy.MobileIconSets\$Companion")
            .getMethod("toDisplayIconKey", Int::class.javaPrimitiveType).invoke(mobileCompanion, 105) as String
        private var subscription: AutoCloseable? = null
        private val receiptLock = Any()
        private var subscriber: Any? = null
        @Volatile private var bridgeContext: Context? = null
        private val repositoryContext = runCatching { repoType.getDeclaredField("context").apply { isAccessible = true } }.getOrNull()
        @Volatile private var snapshot: NativeFiveGaSnapshot? = null
        @Volatile private var installed = false
        @Volatile private var retired = false
        private val refreshTask = Runnable {
            HotReloadLifecycle.withHook({}) { if (!retired) refreshNow() }
        }

        private fun stateSink(repository: Any): Any? {
            val state = resolvedField.get(repository)
            return if (readOnly.isInstance(state)) delegate.get(state)?.takeIf(stateImpl::isInstance) else null
        }

        private inner class Session(repository: Any) {
            val owner = WeakReference(repository)
            private val lineages = HashMap<Int, NativeFiveGaUiLineage>()
            val subId = callInt(repository, "getSubId")
            @Volatile var lastPhoneId = -1
            @Volatile var lastDisplay: Any? = null
            @Volatile var lastService: Any? = null
            @Volatile private var stock: Any? = null
            @Volatile private var stockIsFiveGa = false
            private val projection = Projection()
            @Volatile var seedSubscriptions: Any? = null

            fun rememberStock(value: Any) {
                stock = value
                stockIsFiveGa = lookup.invoke(value) == gaKey
            }

            fun stockStillShowsFiveGa(): Boolean {
                if (!stockIsFiveGa) return false
                val sink = owner.get()?.let(::stateSink) ?: return false
                return projection.showsNative(getValue.invoke(sink), stock, stockIsFiveGa)
            }

            fun restoreInput(input: List<Any?>) {
                input[0]?.let(::rememberStock)
                lastDisplay = input[1]
                lastService = input[2]
                lastPhoneId = input[3] as Int
            }

            fun project(native: Any): Any {
                if (stockIsFiveGa) projection.owned?.let(resolvedTokens::remove)
                val token = if (stockIsFiveGa) null else token()
                val current = if (token != null) owner.get()?.let(::stateSink)?.let { getValue.invoke(it) } else null
                val output = projection.select(native, current, token != null) { overrideConstructor.newInstance(gaKey) }
                if (token == null) return output
                resolvedTokens[output] = token.withFallback(native)
                if (delivered.compareAndSet(false, true)) HookLog.i(TAG, "Original phone 5G-A qualification projected for sub=$subId")
                return output
            }

            // StateFlow compares by equality. An independently produced native 5GA may be
            // equal to our projection, but only the exact instance we published is ours.
            @Synchronized fun reconcile() {
                val native = stock ?: return
                val sink = owner.get()?.let(::stateSink) ?: return
                val current = getValue.invoke(sink) ?: return
                if (!projection.canReplace(current, native)) return
                val next = project(native)
                if (current !== next) compareAndSet.invoke(sink, current, next)
            }

            fun nativeCurrent(): Boolean = runCatching {
                val repo = owner.get() ?: return@runCatching false
                seedSubscriptions?.let { source ->
                    val model = modelForSub(source, subId) ?: return@runCatching false
                    if (callInt(model, "getPhoneId") != lastPhoneId) return@runCatching false
                }
                val aggregate = getValue.invoke(callbackField.get(repo)) ?: return@runCatching false
                val displayEvent = call(aggregate, "getOnDisplayInfoChanged") ?: return@runCatching false
                val serviceEvent = call(aggregate, "getOnServiceStateChanged") ?: return@runCatching false
                val display = call(displayEvent, "getTelephonyDisplayInfo") ?: return@runCatching false
                val service = call(serviceEvent, "getServiceState") ?: return@runCatching false
                display == lastDisplay && service == lastService &&
                    callInt(display, "getNetworkType") == 20 && callInt(display, "getOverrideNetworkType") == 5 &&
                    inService(service)
            }.getOrDefault(false)
            fun token(): Token? {
                val current = snapshot ?: return null
                val proof = current.slots.singleOrNull { it.subId == subId && it.phoneId == lastPhoneId } ?: return null
                if (!NativeFiveGaUiPolicy.matches(enabled(), current.source, current.source,
                        lastPhoneId, subId, proof.epoch, proof.phoneId, proof.subId, proof.epoch,
                        proof.ready, proof.qualified, proof.networkType, proof.overrideType, nativeCurrent())) return null
                val lineage = synchronized(lineages) {
                    if (snapshot !== current) return null
                    lineages.getOrPut(proof.phoneId) { NativeFiveGaUiLineage(proof.phoneId, subId) }.also {
                        if (!it.renew(current.source, proof.epoch, lastPhoneId, subId, true)) return null
                    }
                }
                return Token(this, lineage, null)
            }
        }

        private inner class Token(
            session: Session,
            val lineage: NativeFiveGaUiLineage,
            val fallback: Any?,
        ) {
            val session = WeakReference(session)
            val phoneId get() = lineage.phoneId
            val subId get() = lineage.subId
            fun withFallback(value: Any?) = Token(session.get() ?: error("Retired repository"), lineage, value)
        }
        private class Bound(val method: Method, val value: Any, val token: Any)

        private fun enabled() = installed && !retired && !SafeModeRuntime.blocked && NativeFiveGaSettings.getEnabled()
        private fun valid(token: Token): Boolean {
            val owner = token.session.get() ?: return false
            // The ROM can switch to its own equal 5GA model without a StateFlow emission.
            // That artwork is now native, even when our phone source disappears.
            if (owner.subId == token.subId && owner.lastPhoneId == token.phoneId && owner.stockStillShowsFiveGa()) return true
            val current = snapshot ?: return false
            val certified = token.lineage.current() ?: return false
            val proof = current.slots.singleOrNull { it.phoneId == token.phoneId && it.subId == token.subId } ?: return false
            return owner.lastPhoneId == token.phoneId && owner.subId == token.subId &&
                NativeFiveGaUiPolicy.matches(enabled(), current.source, certified.source,
                token.phoneId, token.subId, certified.epoch, proof.phoneId, proof.subId, proof.epoch,
                proof.ready, proof.qualified, proof.networkType, proof.overrideType, owner.nativeCurrent())
        }

        fun install() {
            check(gaKey.isNotEmpty())
            installProvenance()
            installFinalConsumers()
            installProjection()
            installed = true
            HotReloadLifecycle.register(OWNER, detach = ::stop, resumeAfterRejection = ::start)
            HotReloadLifecycle.afterCommit(::start)
        }

        private fun installProjection() {
            // This ROM's five-flow emitter synchronously calls the projector and StateFlowImpl.emit.
            // Pair those calls so a toggle cannot restore stock between projection and publication.
            val emit = emitterType.getDeclaredMethod("invokeSuspend", Any::class.java)
            val emitCaller = emitterType.getDeclaredMethod("invoke", *Array(3) { Any::class.java })
            val project = transformType.getDeclaredMethod("invoke", *Array(6) { Any::class.java })
            hook(emit, legacy = false) { chain ->
                val emitter = chain.thisObject ?: return@hook chain.proceed()
                val transform = emitterTransform.get(emitter)
                if (!transformType.isInstance(transform) || emitterLabel.getInt(emitter) != 0 || !enabled()) return@hook chain.proceed()
                val repo = transformOwner.get(transform) ?: return@hook chain.proceed()
                val sink = emitterCollector.get(emitter) ?: return@hook chain.proceed()
                if (stateSink(repo) !== sink) return@hook chain.proceed()
                if (bridgeContext == null) {
                    val context = repositoryContext?.get(repo) as? Context
                    bridgeContext = context?.applicationContext ?: context
                    refresh()
                }
                val session = sessions.getOrPut(repo) { Session(repo) }
                synchronized(session) {
                    val previous = emitting.get()
                    emitting.set(session)
                    try { chain.proceed() } finally {
                        if (previous == null) emitting.remove() else emitting.set(previous)
                    }
                }
            }
            hook(project, legacy = false) { chain ->
                val native = chain.proceed() ?: return@hook null
                val session = emitting.get() ?: return@hook native
                val repo = chain.thisObject?.let(transformOwner::get) ?: return@hook native
                if (session.owner.get() !== repo || native === suspended || !enabled()) return@hook native
                val sub = chain.getArg(2)
                session.lastDisplay = chain.getArg(0)?.let { call(it, "getTelephonyDisplayInfo") }
                session.lastService = chain.getArg(1)?.let { call(it, "getServiceState") }
                session.lastPhoneId = if (sub != null && callInt(sub, "getSubscriptionId") == session.subId)
                    callInt(sub, "getPhoneId") else -1
                session.seedSubscriptions = null
                session.rememberStock(native)
                stockInputs[repo] = listOf(native, session.lastDisplay, session.lastService, session.lastPhoneId)
                session.project(native)
            }
            val module = ModernHookRuntime.requireModule()
            module.deoptimize(emit)
            module.deoptimize(emitCaller)
            module.deoptimize(project)
        }

        private fun installProvenance() {
            val mapperType = type("com.android.systemui.statusbar.pipeline.mobile.domain.interactor.MobileIconInteractorImpl\$defaultNetworkType\$1")
            val mapper = mapperType.getDeclaredMethod("invoke", *Array(4) { Any::class.java })
            hook(mapper) { chain ->
                val token = chain.getArg(0)?.let { resolvedTokens[it] } ?: return@hook chain.proceed()
                if (!valid(token)) {
                    val args = chain.args.toTypedArray(); args[0] = token.fallback
                    return@hook chain.proceed(args)
                }
                val original = chain.proceed() ?: return@hook null
                runCatching {
                    val mappings = chain.getArg(1) as Map<*, *>
                    val fallback = requireNotNull(mappings[lookup.invoke(token.fallback)] ?: chain.getArg(2))
                    check(groupType.isInstance(original) && groupType.isInstance(fallback))
                    val copy = groupConstructor.newInstance(groupName.get(original), groupDescription.getInt(original), groupDataType.getInt(original))
                    groupTokens[copy] = token.withFallback(fallback)
                    copy
                }.getOrElse {
                    failure(it)
                    val args = chain.args.toTypedArray(); args[0] = token.fallback
                    chain.proceed(args)
                }
            }
            ModernHookRuntime.requireModule().deoptimize(mapper)
            val modelMapper = type("com.android.systemui.statusbar.pipeline.mobile.domain.interactor.MobileIconInteractorImpl\$networkTypeIconGroup\$1")
                .getDeclaredMethod("invoke", *Array(3) { Any::class.java })
            hook(modelMapper) { chain ->
                val token = chain.getArg(0)?.let { groupTokens[it] } ?: return@hook chain.proceed()
                val args = chain.args.toTypedArray(); args[0] = token.fallback
                if (!valid(token)) return@hook chain.proceed(args)
                val original = chain.proceed() ?: return@hook null
                val fallback = invokeHost(modelMapper, chain.thisObject, args)
                modelTokens[original] = token.withFallback(fallback)
                original
            }
            ModernHookRuntime.requireModule().deoptimize(modelMapper)
            for (name in listOf(
                "com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.CellularIconViewModel\$networkTypeIcon\$1",
                "com.oplus.systemui.statusbar.pipeline.mobile.ui.viewmodel.OplusCellularIconViewModelImpl\$networkTypeIcon\$1",
            )) {
                val owner = type(name)
                val method = owner.declaredMethods.single { it.name == "invoke" && it.parameterCount in setOf(3, 5) }
                hook(method) { chain ->
                    val model = chain.getArg(0) ?: return@hook chain.proceed()
                    val group = runCatching { call(model, "getIconGroup") }.getOrNull() ?: return@hook chain.proceed()
                    val groupToken = groupTokens[group] ?: return@hook chain.proceed()
                    val token = modelTokens[model]
                    val args = chain.args.toTypedArray()
                    args[0] = token?.fallback ?: defaultIcon.newInstance(groupToken.fallback)
                    if (token == null || !valid(token)) return@hook chain.proceed(args)
                    val result = chain.proceed()
                    if (result == null || result === suspended) return@hook result
                    iconTokens[result] = token.withFallback(null)
                    val stock = invokeHost(method, chain.thisObject, args)
                    iconTokens[result] = token.withFallback(stock)
                    result
                }
                ModernHookRuntime.requireModule().deoptimize(method)
            }
        }

        private fun installFinalConsumers() {
            val bindingType = type("com.oplus.systemui.statusbar.pipeline.mobile.ui.view.OplusStatusBarMobileViewBinder\$Os17Binding")
            val bind = bindingType.getDeclaredMethod("bindNetworkTypeText", type(TEXT))
            hook(bind) { chain ->
                val host = chain.thisObject ?: return@hook chain.proceed()
                val model = chain.getArg(0)
                val token = model?.takeIf { textType.isInstance(it) }?.let { textGroup.invoke(it) }?.let { groupTokens[it] }
                if (token == null) { textBindings.remove(host); return@hook chain.proceed() }
                val sub = callInt(requireNotNull(call(host, "getViewModel")), "getSubscriptionId")
                val stock = textConstructor.newInstance(token.fallback)
                if (!valid(token) || token.subId != sub) {
                    textBindings.remove(host)
                    val args = chain.args.toTypedArray(); args[0] = stock
                    return@hook chain.proceed(args)
                }
                textBindings[host] = Bound(bind, stock, token)
                rendered("text-view", token)
                chain.proceed()
            }
            val collector = type("com.android.systemui.statusbar.pipeline.mobile.ui.binder.MobileIconBinder\$bind\$2\$2\$1\$2\$2")
            val branch = collector.getDeclaredField("\$r8\$classId").apply { isAccessible = true }
            val viewModel = collector.getDeclaredField("\$viewModel").apply { isAccessible = true }
            val emit = collector.getDeclaredMethod("emit", Any::class.java, continuation)
            hook(emit) { chain ->
                val host = chain.thisObject ?: return@hook chain.proceed()
                if (branch.getInt(host) != 1) return@hook chain.proceed()
                val token = chain.getArg(0)?.let { iconTokens[it] }
                if (token == null) { iconBindings.remove(host); return@hook chain.proceed() }
                val sub = callInt(requireNotNull(viewModel.get(host)), "getSubscriptionId")
                if (!valid(token) || token.subId != sub) {
                    iconBindings.remove(host)
                    val args = chain.args.toTypedArray(); args[0] = token.fallback
                    return@hook chain.proceed(args)
                }
                iconBindings[host] = Bound(emit, chain.getArg(0)!!, token)
                rendered("resource-view", token)
                chain.proceed()
            }
            installComposeConsumer()
            listOf(bind, emit).forEach { ModernHookRuntime.requireModule().deoptimize(it) }
        }

        private fun installComposeConsumer() {
            val owner = type("com.android.systemui.statusbar.pipeline.shared.ui.composable.OplusStackedMobileIconLayoutStrategyKt")
            val method = owner.declaredMethods.single { it.name.startsWith("NetworkTypeText-") && it.parameterCount == 13 }
            hook(method) { chain ->
                val model = chain.getArg(1)
                val token = model?.takeIf { textType.isInstance(it) }?.let { textGroup.invoke(it) }?.let { groupTokens[it] }
                    ?: return@hook chain.proceed()
                val dual = chain.getArg(0)?.let { call(it, "getDualSim") }
                val member = dual != null && listOf("primarySubId", "secondarySubId").any {
                    dual.javaClass.getDeclaredField(it).apply { isAccessible = true }.getInt(dual) == token.subId
                }
                if (member && valid(token)) {
                    rendered("stacked-compose", token)
                    return@hook chain.proceed()
                }
                val args = chain.args.toTypedArray()
                args[1] = textConstructor.newInstance(token.fallback)
                args[11] = ((args[11] as Int) and 0x70.inv()) or 0x20
                chain.proceed(args)
            }
            ModernHookRuntime.requireModule().deoptimize(method)
        }

        private fun start() {
            retired = false
            if (bridgeContext == null) bridgeContext = runCatching {
                HostClassLookup.load("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as? Context
            }.getOrNull()
            // Only on activation / rollback. A static desktop may have no fresh radio events.
            if (enabled()) runCatching { existingInputs() }.onFailure {
                HookLog.w(TAG, "Existing native repositories unavailable; awaiting their next emission", it)
            }
            stockInputs.entries().forEach { (repo, inputs) ->
                if (repoType.isInstance(repo)) {
                    sessions.getOrPut(repo) { Session(repo).apply { restoreInput(inputs) } }
                }
            }
            refresh()
        }

        private fun modelForSub(subscriptions: Any, subId: Int): Any? =
            (getValue.invoke(subscriptions) as? List<*>)?.filterNotNull()?.singleOrNull {
                callInt(it, "getSubscriptionId") == subId
            }

        private fun existingInputs() {
            val app = bridgeContext ?: return
            val component = Reflect.getObjectField(app, "mSysUIComponent") ?: return
            val dump = call(component, "createDumpManager") ?: return
            val entries = call(dump, "getDumpables") as? Collection<*> ?: return
            val entry = entries.filterNotNull().singleOrNull { call(it, "getName") == "MobileConnectionsRepository" } ?: return
            val manager = call(entry, "getDumpable") ?: return
            val cache = call(manager, "getSubIdRepoCache") as? Map<*, *> ?: return
            val subscriptions = call(manager, "getSubscriptions") ?: return
            val dependency = type("com.android.systemui.statusbar.OplusStatusBarDependencyInstance").getField("INSTANCE").get(null) ?: return
            val extension = call(dependency, "getOplusStatusBarDependencyEx") ?: return
            val signal = call(extension, "getOplusMobileSignalEx") ?: return
            val iconKey = signal.javaClass.getMethod("getIconKeyEx", Int::class.javaPrimitiveType,
                TelephonyDisplayInfo::class.java, ServiceState::class.java, Int::class.javaPrimitiveType)
            val cells = repoType.getDeclaredField("s5GCellCount").apply { isAccessible = true }
            for ((key, weak) in cache) {
                val subId = key as? Int ?: continue
                val full = (weak as? WeakReference<*>)?.get() ?: continue
                val active = Reflect.getObjectField(full, "activeRepo") ?: continue
                val repo = getValue.invoke(active) ?: continue
                if (!repoType.isInstance(repo) || sessions[repo] != null || callInt(repo, "getSubId") != subId) continue
                val model = modelForSub(subscriptions, subId) ?: continue
                val phoneId = callInt(model, "getPhoneId")
                if (phoneId !in 0..1) continue
                val sink = stateSink(repo) ?: continue
                val native = getValue.invoke(sink) ?: continue
                val aggregate = getValue.invoke(callbackField.get(repo)) ?: continue
                val de = call(aggregate, "getOnDisplayInfoChanged") ?: continue
                val se = call(aggregate, "getOnServiceStateChanged") ?: continue
                val display = call(de, "getTelephonyDisplayInfo") as? TelephonyDisplayInfo ?: continue
                val service = call(se, "getServiceState") as? ServiceState ?: continue
                val count = getValue.invoke(cells.get(repo)) as? Int ?: continue
                // Match the installed ROM's original projection. Ignore a stale replay, another
                // subscription's entry, or a key that another adapter may have substituted.
                if (lookup.invoke(native) != iconKey.invoke(signal, phoneId, display, service, count)) continue
                if (getValue.invoke(active) !== repo || getValue.invoke(sink) !== native) continue
                sessions.getOrPut(repo) {
                    Session(repo).apply {
                        restoreInput(listOf(native, display, service, phoneId))
                        seedSubscriptions = subscriptions
                    }
                }
            }
        }

        private fun stop() {
            retired = true
            main.removeCallbacks(refreshTask)
            refreshNow()
        }

        private fun updateSubscription() {
            if (!enabled()) {
                val previous = subscription
                subscription = null
                synchronized(receiptLock) {
                    subscriber = null
                    snapshot = null
                }
                previous?.close()
            } else if (subscription == null) bridgeContext?.let { context ->
                val ticket = Any()
                synchronized(receiptLock) { subscriber = ticket }
                subscription = NativeFiveGaBridge.subscribe(context, ::enabled) { value ->
                    synchronized(receiptLock) {
                        if (subscriber !== ticket) return@subscribe
                        snapshot = if (enabled()) value else null
                    }
                    refresh()
                }
            }
        }

        private fun refresh() {
            if (!retired && !main.hasCallbacks(refreshTask)) main.post(refreshTask)
        }
        private fun refreshNow() {
            updateSubscription()
            sessions.entries().forEach { (_, session) -> runCatching { session.reconcile() }.onFailure(::failure) }
            textBindings.entries().forEach { (owner, binding) ->
                val token = binding.token as Token
                if (!valid(token)) runCatching {
                    binding.method.invoke(owner, binding.value)
                    textBindings.remove(owner)
                }.onFailure(::failure)
            }
            iconBindings.entries().forEach { (owner, binding) ->
                val token = binding.token as Token
                if (!valid(token)) runCatching {
                    binding.method.invoke(owner, token.fallback, null)
                    iconBindings.remove(owner)
                }.onFailure(::failure)
            }
        }

        private fun hook(target: Executable, legacy: Boolean = true, action: (NativeCall) -> Any?) {
            val id = "$OWNER:" + target.declaringClass.name + "#" + target.name
            val callback = XposedInterface.Hooker { chain ->
                val call = NativeCall(chain)
                try { action(call) }
                catch (error: Throwable) {
                    if (call.nativeFailure != null) throw error
                    installed = false
                    snapshot = null
                    failure(error)
                    refresh()
                    if (call.proceeded) call.result else chain.proceed()
                }
            }
            if (legacy && replacingLegacyUi()) {
                ModernHookRegistry.installFastMigrating(id, target, 0, callback)
            } else ModernHookRegistry.installFast(id, target, callback)
        }
        private fun invokeHost(method: Method, owner: Any?, args: Array<out Any?>): Any? =
            try { method.isAccessible = true; method.invoke(owner, *args) }
            catch (error: InvocationTargetException) { throw error.targetException }
        private fun call(owner: Any, name: String): Any? = owner.javaClass.getMethod(name).let {
            it.isAccessible = true; it.invoke(owner)
        }
        private fun callInt(owner: Any, name: String) = call(owner, name) as Int
        private fun inService(service: Any) = callInt(service, "getVoiceRegState") == 0 || callInt(service, "getDataRegState") == 0
        private fun rendered(path: String, token: Token) {
            if (renderedPaths.add(path)) HookLog.i(TAG, "Native 5G-A final consumer verified path=$path sub=${token.subId}")
        }
        private fun failure(error: Throwable) {
            if (failed.compareAndSet(false, true)) HookLog.w(TAG, "Native 5G-A UI path rejected; keeping its native result", error)
        }
    }

    private class NativeCall(private val chain: XposedInterface.Chain) {
        val thisObject: Any? get() = chain.thisObject
        val args: List<Any?> get() = chain.args
        var proceeded = false
            private set
        var result: Any? = null
            private set
        var nativeFailure: Throwable? = null
            private set
        fun getArg(index: Int): Any? = chain.getArg(index)
        fun proceed(): Any? = run { chain.proceed() }
        fun proceed(args: Array<out Any?>): Any? = run { chain.proceed(args) }
        private inline fun run(action: () -> Any?): Any? {
            proceeded = true
            try { return action().also { result = it } }
            catch (error: Throwable) { nativeFailure = error; throw error }
        }
    }

    private class WeakIdentityMap<V> {
        private class Key(value: Any, queue: ReferenceQueue<Any>? = null) : WeakReference<Any>(value, queue) {
            private val hash = System.identityHashCode(value)
            override fun hashCode() = hash
            override fun equals(other: Any?) = this === other || other is Key && get()?.let { it === other.get() } == true
        }
        private val queue = ReferenceQueue<Any>()
        private val values = HashMap<Key, V>()
        private fun clean() { while (true) values.remove(queue.poll() ?: break) }
        @Synchronized operator fun get(owner: Any): V? { clean(); return values[Key(owner)] }
        @Synchronized operator fun set(owner: Any, value: V) { clean(); values[Key(owner, queue)] = value }
        @Synchronized fun getOrPut(owner: Any, create: () -> V): V {
            clean()
            return values.getOrPut(Key(owner, queue), create)
        }
        @Synchronized fun remove(owner: Any) { clean(); values.remove(Key(owner)) }
        @Synchronized fun entries(): List<Pair<Any, V>> { clean(); return values.mapNotNull { (key, value) -> key.get()?.let { it to value } } }
    }
}
