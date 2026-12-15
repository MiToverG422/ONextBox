package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookBridge
import android.hardware.Sensor
import android.hardware.SensorEvent
import com.mi.onextbox.lsp.compat.ModernReflect
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

/** Scope native input to handles that loaded a 3D mesh; never change shared sensor events. */
internal object WallpaperMotionHooker {
    private const val TAG = "ONextBox-3D"
    fun hook(loader: ClassLoader?) {
        val engine = ModernReflect.findClassIfExists("com.oplus.vfxsdk.naive.coe.engine.NativeEngine", loader) ?: return
        val message = ModernReflect.findClassIfExists("com.oplus.vfxsdk.naive.coe.engine.Message", loader) ?: return
        runCatching {
            val name = message.getMethod("getName")
            val eventConstructor = SensorEvent::class.java.getDeclaredConstructor(Int::class.javaPrimitiveType)
                .apply { isAccessible = true }
            val eventFields = SensorEvent::class.java.fields.filter {
                !Modifier.isStatic(it.modifiers) && !Modifier.isFinal(it.modifiers) && it.name != "values"
            }
            val send = engine.getDeclaredMethod("nativeSendMessage", Long::class.javaPrimitiveType, message)
            val input = engine.getDeclaredMethod("nativeSensorEvent", Long::class.javaPrimitiveType, SensorEvent::class.java)
            val destroy = engine.getDeclaredMethod("nativeDestroyEngine", Long::class.javaPrimitiveType)
            val stateKey = "$TAG:engines@" + System.identityHashCode(loader)
            val handles = ConcurrentHashMap.newKeySet<Long>()
            // A live engine need not reload its mesh after a module update or an off/on cycle.
            // Keep just the two lifecycle callbacks. Never export native events or module code.
            HotReloadLifecycle.register(stateKey, capture = { handles.toLongArray() }, restore = {
                (it as? LongArray)?.forEach(handles::add)
            })
            ModernHookBridge.hookMethodFast(send) { chain ->
                val result = chain.proceed()
                val handle = chain.getArg(0) as? Long
                val key = runCatching { name.invoke(chain.getArg(1)) }.getOrNull()
                if (handle != null && handle != 0L &&
                    (key == "loadWallpaper3DData" || key == "loadWallpaper3DDataMeshDepth")
                ) handles.add(handle)
                result
            }
            ModernHookBridge.hookMethodFast(destroy) { chain ->
                (chain.getArg(0) as? Long)?.let(handles::remove)
                chain.proceed()
            }
            SystemUiHookActivation.installReversible(
                "$stateKey:sensor", setOf(WallpaperMotionSettings.ENABLED, WallpaperMotionSettings.AMOUNT),
                enabled = { WallpaperMotionSettings.percentXposed() != 100 },
                legacyTarget = { it == input },
            ) {
                ModernHookBridge.hookMethodFast(input) { chain ->
                    val handle = chain.getArg(0) as? Long
                    val event = chain.getArg(1) as? SensorEvent
                    if (handle == null || !handles.contains(handle) || event == null ||
                        event.sensor?.type != Sensor.TYPE_GYROSCOPE || event.values.size < 3
                    ) return@hookMethodFast chain.proceed()
                    val percent = WallpaperMotionSettings.percentXposed()
                    if (percent == 100) return@hookMethodFast chain.proceed()
                    val copy = runCatching {
                        eventConstructor.newInstance(event.values.size).also { copy ->
                            eventFields.forEach { it.set(copy, it.get(event)) }
                            event.values.copyInto(copy.values)
                            for (index in 0..2) {
                                copy.values[index] = WallpaperMotionSettings.scaleGyro(event.values[index], percent)
                            }
                        }
                    }.getOrNull() ?: return@hookMethodFast chain.proceed()
                    chain.proceed(arrayOf(handle, copy))
                }
            }
            HookLog.i(TAG, "Native 3D input hooks installed; original angle limits preserved")
        }.onFailure { HookLog.w(TAG, "3D input hooks unavailable", it) }
    }
}
