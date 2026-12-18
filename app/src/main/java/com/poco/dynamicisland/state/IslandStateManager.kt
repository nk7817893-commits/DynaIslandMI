package com.poco.dynamicisland.state

import android.os.Handler
import android.os.Looper
import com.poco.dynamicisland.R
import com.poco.dynamicisland.model.ActivityType
import com.poco.dynamicisland.model.IslandSnapshot
import com.poco.dynamicisland.model.LiveActivity
import java.util.concurrent.CopyOnWriteArraySet

object IslandStateManager {

    interface Listener {
        fun onStateChanged(snapshot: IslandSnapshot)
        fun onLayoutConfigChanged()
    }

    private const val TEST_POPUP_ID = "test_popup"

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<Listener>()

    private val activities = LinkedHashMap<String, LiveActivity>()
    private var selectedId: String? = null
    private var isExpanded: Boolean = false

    private val testExpireRunnable = Runnable {
        removeActivity(TEST_POPUP_ID)
    }

    fun addListener(listener: Listener) {
        listeners.add(listener)
        val snap = getSnapshot()
        mainHandler.post { listener.onStateChanged(snap) }
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun upsertActivity(activity: LiveActivity, autoSelectIfHigherPriority: Boolean = true) {
        val snap: IslandSnapshot
        synchronized(lock) {
            val isNew = !activities.containsKey(activity.id)
            activities[activity.id] = activity

            val currentSelected = selectedId?.let { activities[it] }
            if (currentSelected == null) {
                selectedId = pickHighestPriorityId()
            } else if (isNew && autoSelectIfHigherPriority &&
                activity.type.priority > currentSelected.type.priority
            ) {
                selectedId = activity.id
            }
            snap = buildSnapshotLocked()
        }
        dispatchSnapshot(snap)
    }

    fun removeActivity(id: String) {
        val snap: IslandSnapshot
        synchronized(lock) {
            if (activities.remove(id) == null) return
            if (selectedId == id || selectedId !in activities) {
                selectedId = pickHighestPriorityId()
            }
            if (activities.isEmpty()) {
                isExpanded = false
            }
            snap = buildSnapshotLocked()
        }
        dispatchSnapshot(snap)
    }

    fun replaceByType(type: ActivityType, newItems: List<LiveActivity>) {
        val snap: IslandSnapshot
        synchronized(lock) {
            val prevIds = activities.values.filter { it.type == type }.map { it.id }.toSet()
            val newIds = newItems.map { it.id }.toSet()
            val addedNew = (newIds - prevIds).isNotEmpty()

            val iterator = activities.entries.iterator()
            while (iterator.hasNext()) {
                if (iterator.next().value.type == type) {
                    iterator.remove()
                }
            }
            for (item in newItems) {
                activities[item.id] = item
            }

            val currentSelected = selectedId?.let { activities[it] }
            if (currentSelected == null) {
                selectedId = pickHighestPriorityId()
            } else if (addedNew && type.priority > currentSelected.type.priority) {
                selectedId = newItems.firstOrNull()?.id ?: selectedId
            }

            if (activities.isEmpty()) {
                isExpanded = false
            }
            snap = buildSnapshotLocked()
        }
        dispatchSnapshot(snap)
    }

    fun selectActivity(id: String) {
        val snap: IslandSnapshot
        synchronized(lock) {
            if (!activities.containsKey(id)) return
            selectedId = id
            snap = buildSnapshotLocked()
        }
        dispatchSnapshot(snap)
    }

    fun cycleNext() {
        cycleBy(1)
    }

    fun cyclePrevious() {
        cycleBy(-1)
    }

    private fun cycleBy(delta: Int) {
        val snap: IslandSnapshot
        synchronized(lock) {
            val ordered = sortedItemsLocked()
            if (ordered.size <= 1) return
            val currentIdx = ordered.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
            val nextIdx = (currentIdx + delta + ordered.size) % ordered.size
            selectedId = ordered[nextIdx].id
            snap = buildSnapshotLocked()
        }
        dispatchSnapshot(snap)
    }

    fun setExpanded(expanded: Boolean) {
        val snap: IslandSnapshot
        synchronized(lock) {
            val target = if (activities.isEmpty()) false else expanded
            if (isExpanded == target) return
            isExpanded = target
            snap = buildSnapshotLocked()
        }
        dispatchSnapshot(snap)
    }

    fun triggerTestPopup(durationMs: Long = 6000L) {
        mainHandler.removeCallbacks(testExpireRunnable)
        upsertActivity(
            LiveActivity(
                id = TEST_POPUP_ID,
                type = ActivityType.TEST,
                title = "Dynamic Island",
                subtitle = "Alignment & Gesture Preview (6s)",
                badgeLabel = "Test",
                iconResId = R.drawable.ic_island_sparkle
            ),
            autoSelectIfHigherPriority = true
        )
        mainHandler.postDelayed(testExpireRunnable, durationMs)
    }

    fun notifyLayoutConfigChanged() {
        mainHandler.post {
            for (listener in listeners) {
                listener.onLayoutConfigChanged()
            }
        }
    }

    fun getSnapshot(): IslandSnapshot {
        synchronized(lock) {
            return buildSnapshotLocked()
        }
    }

    private fun sortedItemsLocked(): List<LiveActivity> {
        return activities.values.sortedWith(
            compareByDescending<LiveActivity> { it.type.priority }
                .thenBy { it.id }
        )
    }

    private fun pickHighestPriorityId(): String? {
        return sortedItemsLocked().firstOrNull()?.id
    }

    private fun buildSnapshotLocked(): IslandSnapshot {
        val ordered = sortedItemsLocked()
        if (ordered.isEmpty()) {
            selectedId = null
            isExpanded = false
            return IslandSnapshot(
                items = emptyList(),
                selectedItem = null,
                selectedIndex = -1,
                isExpanded = false
            )
        }
        val idx = ordered.indexOfFirst { it.id == selectedId }.let { if (it >= 0) it else 0 }
        val item = ordered[idx]
        selectedId = item.id
        return IslandSnapshot(
            items = ordered,
            selectedItem = item,
            selectedIndex = idx,
            isExpanded = isExpanded
        )
    }

    private fun dispatchSnapshot(snap: IslandSnapshot) {
        mainHandler.post {
            for (listener in listeners) {
                listener.onStateChanged(snap)
            }
        }
    }
}
