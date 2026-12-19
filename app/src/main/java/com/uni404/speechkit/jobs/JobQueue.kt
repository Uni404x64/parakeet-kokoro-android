package com.uni404.speechkit.jobs

/**
 * Bookkeeping for the share-action queue (plain JVM, unit tested): at most [cap] items waiting
 * or running, no duplicates of the same source and action while one is queued, and counts for
 * "2 of 3" that reset once the queue empties.
 */
class JobQueue<T>(private val cap: Int, private val key: (T) -> String) {
    sealed interface Offer {
        /** Accepted; [position] counts from 1 including the one running. */
        data class Accepted(val position: Int) : Offer
        data object Full : Offer
        data object Duplicate : Offer
    }

    private val items = ArrayList<T>()
    /** Items finished (or failed) since the queue was last empty. */
    var batchDone = 0; private set
    /** Items accepted since the queue was last empty. */
    var batchTotal = 0; private set

    val size get() = items.size
    val isEmpty get() = items.isEmpty()

    @Synchronized
    fun offer(item: T): Offer {
        val k = key(item)
        if (items.any { key(it) == k }) return Offer.Duplicate
        if (items.size >= cap) return Offer.Full
        if (items.isEmpty()) { batchDone = 0; batchTotal = 0 }
        items += item
        batchTotal++
        return Offer.Accepted(items.size)
    }

    /** The item finished, failed or was cancelled. */
    @Synchronized
    fun done(item: T) {
        if (items.remove(item)) batchDone++
    }

    /** Drops everything; returns what was dropped. */
    @Synchronized
    fun clear(): List<T> {
        val all = items.toList()
        items.clear()
        batchDone = 0; batchTotal = 0
        return all
    }

    @Synchronized
    fun snapshot(): List<T> = items.toList()

    /** 1-based number of the running item in this batch, like "2" in "2 of 3". */
    val runningNumber get() = batchDone + 1
}
