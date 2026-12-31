package com.afkhw.study.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** Безопасное чтение полей JSON от API ЭПОС (типы полей бывают неоднородными). */

internal fun JsonElement?.objOrNull(): JsonObject? = this as? JsonObject

internal fun JsonElement?.arrOrEmpty(): JsonArray = this as? JsonArray ?: JsonArray(emptyList())

internal fun JsonElement?.asStr(): String? = when (this) {
    null, is JsonNull -> null
    is JsonPrimitive -> this.content
    else -> null
}

internal fun JsonElement?.asLongOrNull(): Long? = when (this) {
    null, is JsonNull -> null
    is JsonPrimitive -> this.longOrNull ?: this.doubleOrNull?.toLong()
    else -> null
}

internal fun JsonElement?.asIntOrNull(): Int? = when (this) {
    null, is JsonNull -> null
    is JsonPrimitive -> this.intOrNull ?: this.doubleOrNull?.toInt()
    else -> null
}

internal fun JsonElement?.asDoubleOrNull(): Double? = when (this) {
    null, is JsonNull -> null
    is JsonPrimitive -> this.doubleOrNull ?: this.longOrNull?.toDouble()
    else -> null
}

internal fun JsonElement?.asBool(): Boolean = when (this) {
    null, is JsonNull -> false
    is JsonPrimitive -> this.booleanOrNull ?: (this.content == "1" || this.content.equals("true", ignoreCase = true))
    else -> false
}

internal fun JsonObject.str(key: String): String? = this[key].asStr()
internal fun JsonObject.long(key: String): Long? = this[key].asLongOrNull()
internal fun JsonObject.int(key: String): Int? = this[key].asIntOrNull()
internal fun JsonObject.dbl(key: String): Double? = this[key].asDoubleOrNull()
internal fun JsonObject.bool(key: String): Boolean = this[key].asBool()
internal fun JsonObject.obj(key: String): JsonObject? = this[key].objOrNull()
internal fun JsonObject.arr(key: String): JsonArray = this[key].arrOrEmpty()

/**
 * Поиск первого числового значения в глубину по заданным ключам (порт findNumber из scripts/epos/lib/client.mjs).
 */
internal fun findNumber(root: JsonElement?, keys: List<String>, depth: Int = 0): Long? {
    if (root == null || root is JsonNull || depth > 8) return null
    when (root) {
        is JsonArray -> {
            for (item in root) {
                val r = findNumber(item, keys, depth + 1)
                if (r != null) return r
            }
            return null
        }
        is JsonObject -> {
            for (k in keys) {
                val v = root[k]
                if (v is JsonPrimitive && v !is JsonNull) {
                    v.longOrNull?.let { return it }
                    if (v.content.isNotEmpty() && v.content.all { it.isDigit() }) v.content.toLongOrNull()?.let { return it }
                }
            }
            for (v in root.values) {
                if (v is JsonObject || v is JsonArray) {
                    val r = findNumber(v, keys, depth + 1)
                    if (r != null) return r
                }
            }
            return null
        }
        else -> return null
    }
}

/**
 * Собирает id предметных групп ученика из массива `groups` / `student_groups` профиля
 * (порт collectGroupIds из scripts/epos/lib/client.mjs).
 */
internal fun collectGroupIds(root: JsonElement?, depth: Int = 0, out: MutableList<Long> = mutableListOf()): List<Long> {
    if (root == null || root is JsonNull || depth > 8) return out
    when (root) {
        is JsonArray -> for (item in root) collectGroupIds(item, depth + 1, out)
        is JsonObject -> {
            for ((key, value) in root) {
                if ((key == "groups" || key == "student_groups") && value is JsonArray) {
                    for (g in value) {
                        val o = g as? JsonObject ?: continue
                        val id = o["id"].asLongOrNull() ?: continue
                        // как в JS: typeof g.id === 'number' и есть признак предмета/названия
                        val hasSubject = o.containsKey("subject_id") || o.containsKey("subject_name") || o.containsKey("name")
                        if (hasSubject && o["id"] is JsonPrimitive && (o["id"] as JsonPrimitive).longOrNull != null) out.add(id)
                    }
                } else if (value is JsonObject || value is JsonArray) {
                    collectGroupIds(value, depth + 1, out)
                }
            }
        }
        else -> Unit
    }
    return out
}
