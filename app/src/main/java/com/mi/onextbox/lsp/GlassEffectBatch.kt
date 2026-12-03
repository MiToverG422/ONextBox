package com.mi.onextbox.lsp

import java.util.IdentityHashMap

/** A RenderEffect snapshots its shader uniforms. Share that snapshot only within this update. */
internal inline fun <T, S : Any, E : Any> rebindGlassEffects(
    targets: List<T>,
    shaderOf: (T) -> S,
    snapshot: (S) -> E,
    bind: (T, E) -> Unit,
    onFailure: (Throwable) -> Unit,
) {
    val snapshots = if (targets.size > 1) IdentityHashMap<S, E>() else null
    for (target in targets) {
        try {
            val shader = shaderOf(target)
            val effect = snapshots?.get(shader) ?: snapshot(shader).also { snapshots?.put(shader, it) }
            bind(target, effect)
        } catch (error: Throwable) {
            onFailure(error)
        }
    }
}
