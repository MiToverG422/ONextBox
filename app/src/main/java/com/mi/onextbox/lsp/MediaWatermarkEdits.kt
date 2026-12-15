package com.mi.onextbox.lsp

import java.lang.reflect.Field

/** A conversion can re-use a mutable parameter object. Keep the journal local to this call. */
internal class MediaWatermarkEdits(private val failure: (Throwable) -> Unit) {
    private val before = ArrayList<Triple<Any, Field, Any?>>()

    fun set(owner: Any, field: Field, value: Any?) {
        val old = field.get(owner)
        if (old == value) return
        field.set(owner, value)
        before.add(Triple(owner, field, old))
    }

    private fun rollback() {
        for (index in before.indices.reversed()) {
            val (owner, field, value) = before[index]
            runCatching { field.set(owner, value) }.onFailure(failure)
        }
        before.clear()
    }

    fun <T> temporarily(prepare: MediaWatermarkEdits.() -> Unit, convert: () -> T): T {
        return try {
            try {
                prepare()
            } catch (error: Exception) {
                rollback()
                failure(error)
            }
            // Never retry a camera conversion or swallow an exception from native processing.
            convert()
        } finally {
            rollback()
        }
    }

    fun commit(edit: MediaWatermarkEdits.() -> Unit) {
        try {
            edit()
            before.clear()
        } catch (error: Exception) {
            failure(error)
        } finally {
            rollback()
        }
    }
}
