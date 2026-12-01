package com.lightos.iv.home

/**
 * Splits [available] between items that want [wanted] each. Everything fits if it can;
 * otherwise short ones keep their full width and the longest share what's left equally.
 */
internal fun shareWidth(wanted: List<Int>, available: Int): List<Int> {
    val out = IntArray(wanted.size)
    var left = available.coerceAtLeast(0)
    wanted.indices.sortedBy { wanted[it] }.forEachIndexed { done, i ->
        out[i] = minOf(wanted[i], left / (wanted.size - done))
        left -= out[i]
    }
    return out.toList()
}
