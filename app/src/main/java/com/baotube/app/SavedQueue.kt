package com.baotube.app

/**
 * Hàng đợi phát danh sách "Đã lưu": theo thứ tự hoặc ngẫu nhiên (không lặp bài cho tới khi hết vòng).
 * Hết bài thì tự chuyển bài kế; hết danh sách thì dừng, trừ khi bật "Lặp lại".
 */
object SavedQueue {
    var active = false
        private set
    var shuffle = false
        private set

    /** Do MainActivity đặt: mở một video để phát. */
    var play: ((String) -> Unit)? = null

    /** Do MainActivity đặt: gọi khi hàng đợi dừng (để bỏ trang tải sẵn). */
    var onStop: (() -> Unit)? = null

    private var order = ArrayList<String>()
    private var idx = -1
    private var pending: ArrayList<String>? = null   // vòng kế tiếp (khi bật Lặp lại), tính trước để tải sẵn bài đầu

    val currentId: String get() = order.getOrNull(idx) ?: ""

    private fun build(shuffleMode: Boolean, firstId: String?): Boolean {
        val ids = ArrayList(SavedStore.ids())
        if (ids.isEmpty()) return false
        if (shuffleMode) {
            ids.shuffle()
            if (firstId != null && ids.remove(firstId)) ids.add(0, firstId)
            idx = 0
        } else {
            idx = if (firstId != null) ids.indexOf(firstId).coerceAtLeast(0) else 0
        }
        order = ids
        shuffle = shuffleMode
        pending = null
        return true
    }

    /** Bắt đầu phát. @return false nếu chưa có bài nào được lưu. */
    fun start(shuffleMode: Boolean, firstId: String? = null): Boolean {
        if (!build(shuffleMode, firstId)) return false
        Prefs.setQueueShuffle(shuffleMode)
        active = true
        play?.invoke(order[idx])
        return true
    }

    fun stop() {
        active = false
        order = ArrayList()
        idx = -1
        pending = null
        onStop?.invoke()
    }

    /** Người dùng bấm một bài trong danh sách khi hàng đợi đang chạy: phát từ bài đó rồi đi tiếp. */
    fun jumpTo(id: String) {
        val i = order.indexOf(id)
        if (i >= 0) {
            idx = i
            pending = null
            play?.invoke(id)
        } else {
            start(shuffle, id)
        }
    }

    /** Bỏ những bài đã bị xóa khỏi danh sách lưu ra khỏi hàng đợi. */
    private fun sync() {
        val keep = SavedStore.ids().toSet()
        val cur = currentId
        val before = idx
        order = ArrayList(order.filter { it in keep })
        idx = if (cur.isNotEmpty() && order.contains(cur)) order.indexOf(cur)
        else minOf(before, order.size) - 1
    }

    fun next() {
        if (!active) return
        sync()
        if (idx + 1 < order.size) {
            idx++
        } else if (Prefs.queueRepeat) {
            val p = pending
            if (p != null && p.isNotEmpty()) {
                order = p; idx = 0; pending = null
            } else if (!build(shuffle, null)) {
                stop()
                return
            }
        } else {
            stop()
            return
        }
        play?.invoke(order[idx])
    }

    /** Bài sẽ phát tiếp theo (không chuyển bài), dùng để tải sẵn. */
    fun peekNext(): String? {
        if (!active) return null
        sync()
        if (idx + 1 < order.size) return order[idx + 1]
        if (!Prefs.queueRepeat) return null
        if (pending == null) {
            val ids = ArrayList(SavedStore.ids())
            if (ids.isEmpty()) return null
            if (shuffle) ids.shuffle()
            pending = ids
        }
        return pending?.firstOrNull()
    }

    fun prev() {
        if (!active) return
        sync()
        if (Media.posMs > 5000) {
            Media.send("seek:0")
        } else if (idx > 0) {
            idx--
            play?.invoke(order[idx])
        } else if (Prefs.queueRepeat && order.isNotEmpty()) {
            idx = order.size - 1
            play?.invoke(order[idx])
        } else {
            Media.send("seek:0")
        }
    }

    /** Video [id] vừa phát xong thật sự (không phải quảng cáo). */
    fun onEnded(id: String) {
        if (active && id == currentId) next()
    }

    /** Nút Bài sau / Bài trước ở thông báo: nếu hàng đợi chưa chạy thì bắt đầu từ bài đang nghe (nếu đã lưu). */
    fun skip(forward: Boolean) {
        if (!active) {
            val cur = Media.videoId
            val first = if (SavedStore.isSaved(cur)) cur else null
            if (!build(Prefs.queueShuffle(), first)) return
            active = true
            if (first == null) {
                play?.invoke(order[idx])
                return
            }
        }
        if (forward) next() else prev()
    }
}
