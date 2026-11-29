package com.pool0825.shortstimer

import android.accessibilityservice.AccessibilityService
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast

/**
 * 유튜브 쇼츠 / 인스타그램 릴스를 감지해 제한 시간이 지나면 화면을 닫아 주는 접근성 서비스.
 *
 * 동작 방식
 *  - 유튜브·인스타그램에서 올라오는 화면 이벤트를 받아, 현재 창의 뷰 계층에
 *    "쇼츠/릴스 전용 뷰 id"가 있는지 확인한다. (뷰 id는 앱 버전마다 조금씩 달라서 여러 후보를 함께 본다)
 *  - 쇼츠/릴스 전용 뷰가 처음 보이면 타이머를 시작하고, 보이는 동안 계속 시각을 갱신한다.
 *  - 화면 갱신 이벤트가 2~3초 정도 끊기는 것은 실제로 벗어난 것이 아니므로 유예 시간(grace period)을 둔다.
 *  - 유예 시간보다 오래 쇼츠/릴스 뷰가 보이지 않으면(피드·홈·일반 영상으로 이동) 타이머를 초기화한다.
 *  - 제한 시간에 도달하면 설정에 따라 뒤로가기(쇼츠/릴스만 닫기) 또는 홈 이동을 실행하고 안내 토스트를 띄운다.
 */
class ShortsTimerAccessibilityService : AccessibilityService() {

    companion object {
        const val PKG_YOUTUBE = "com.google.android.youtube"
        const val PKG_INSTAGRAM = "com.instagram.android"

        /** 화면 이벤트가 잠깐 끊겨도 타이머를 유지하는 시간 */
        private const val GRACE_PERIOD_MS = 3_000L

        /** 종료 동작을 실행한 직후 다시 감지되지 않도록 잠시 쉬는 시간 */
        private const val COOLDOWN_MS = 4_000L

        private const val TICK_INTERVAL_MS = 500L

        /** 화면 이벤트가 뜸한 앱을 위해 스스로 화면을 다시 확인하는 주기 */
        private const val ACTIVE_RECHECK_MS = 1_000L

        /**
         * 뷰 계층 탐색 시 너무 오래 걸리지 않도록 하는 상한.
         * 인스타그램 릴스 화면은 뷰 계층이 깊고 노드 수가 많아(수백~1천 개 이상),
         * 상한이 낮으면 clips_* 뷰에 닿기 전에 탐색이 끝나 버린다.
         */
        private const val MAX_NODES = 2_000
        private const val MAX_DEPTH = 40

        /** 유튜브 쇼츠 화면에서 관찰되는 뷰 id 조각들 */
        private val YOUTUBE_TOKENS = arrayOf(
            "reel_watch_fragment_root",
            "reel_player_page_container",
            "reel_recycler",
            "shorts_player",
            "reel_watch_player",
            "reel_item",
            "reel_player"
        )

        /**
         * 인스타그램 릴스 화면에서 관찰되는 뷰 id 조각들.
         * (reels_tray 는 홈 피드 상단 스토리 영역이라 일부러 넣지 않는다)
         */
        private val INSTAGRAM_TOKENS = arrayOf(
            "clips_viewer_view_pager",
            "clips_viewer_pager",
            "clips_media_component",
            "clips_swipe_refresh_layout",
            "clips_video_container",
            "clips_viewer",
            "clips_video",
            "clips_ufi",
            "clips_author",
            "clips_caption",
            "clips_audio",
            "reel_viewer"
        )

        /** 탭이 선택된 상태로 보이는지 확인할 때 쓰는 이름들 */
        private val SHORTS_LABELS = arrayOf("shorts", "쇼츠")
        private val REELS_LABELS = arrayOf("reels", "릴스")
    }

    private val prefs: SharedPreferences by lazy { Prefs.get(this) }
    private val handler = Handler(Looper.getMainLooper())

    private var sessionStartedAt = 0L     // 쇼츠/릴스 시청을 시작한 시각(elapsedRealtime)
    private var lastSeenAt = 0L           // 마지막으로 쇼츠/릴스 화면을 확인한 시각
    private var cooldownUntil = 0L        // 종료 동작 직후 재감지 방지 시각

    private val ticker = object : Runnable {
        override fun run() {
            tick()
            handler.postDelayed(this, TICK_INTERVAL_MS)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        val pkg = e.packageName?.toString() ?: return
        if (!isWatchedPackage(pkg)) return

        val now = SystemClock.elapsedRealtime()
        if (now < cooldownUntil) return

        if (isShortsOrReelsScreen(pkg)) {
            if (sessionStartedAt == 0L) sessionStartedAt = now
            lastSeenAt = now
        } else if (sessionStartedAt != 0L && now - lastSeenAt > GRACE_PERIOD_MS) {
            // 다른 화면으로 확실히 벗어남 → 타이머 초기화
            clearSession()
        }
    }

    override fun onInterrupt() {
        clearSession()
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        clearSession()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- 타이머

    private fun tick() {
        if (sessionStartedAt == 0L) return

        val now = SystemClock.elapsedRealtime()
        if (now < cooldownUntil || !isScreenOn()) {
            clearSession()
            return
        }

        // 접근성 이벤트가 자주 오지 않는 앱도 있어서, 1초에 한 번은 직접 현재 화면을 확인한다.
        if (now - lastSeenAt >= ACTIVE_RECHECK_MS) {
            val pkg = currentWatchedPackage()
            if (pkg != null && isShortsOrReelsScreen(pkg)) {
                lastSeenAt = now
            }
        }

        if (now - lastSeenAt > GRACE_PERIOD_MS) {
            // 쇼츠/릴스 화면이 유예 시간보다 오래 보이지 않음 → 다른 화면으로 벗어난 것으로 본다.
            clearSession()
            return
        }

        val limitMs = Prefs.limitSeconds(prefs) * 1000L
        if (limitMs > 0 && now - sessionStartedAt >= limitMs) {
            fireLimit(limitMs)
        }
    }

    private fun isScreenOn(): Boolean = try {
        val pm = getSystemService(PowerManager::class.java)
        pm == null || pm.isInteractive
    } catch (t: Throwable) {
        true
    }

    private fun fireLimit(limitMs: Long) {
        // 종료 직전에 정말 쇼츠/릴스 화면이 맞는지 한 번 더 확인한다.
        val pkg = currentWatchedPackage()
        if (pkg == null || !isShortsOrReelsScreen(pkg)) {
            clearSession()
            return
        }

        val seconds = (limitMs / 1000L).toInt()
        val message = if (seconds % 60 == 0) {
            getString(R.string.toast_limit_minutes, seconds / 60)
        } else {
            getString(R.string.toast_limit_seconds, seconds)
        }
        Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()

        val action = Prefs.exitAction(prefs)
        if (action == Prefs.ACTION_HOME) {
            performGlobalAction(GLOBAL_ACTION_HOME)
        } else {
            performGlobalAction(GLOBAL_ACTION_BACK)
        }

        clearSession()
        cooldownUntil = SystemClock.elapsedRealtime() + COOLDOWN_MS
    }

    private fun clearSession() {
        sessionStartedAt = 0L
        lastSeenAt = 0L
    }

    // ---------------------------------------------------------------- 감지

    private fun isWatchedPackage(pkg: String): Boolean {
        if (!prefs.getBoolean(Prefs.KEY_ENABLED, true)) return false
        return when (pkg) {
            PKG_YOUTUBE -> prefs.getBoolean(Prefs.KEY_YOUTUBE, true)
            PKG_INSTAGRAM -> prefs.getBoolean(Prefs.KEY_INSTAGRAM, true)
            else -> false
        }
    }

    /**
     * 지금 화면에 떠 있는 앱이 감시 대상이면 그 패키지 이름을 돌려준다.
     * rootInActiveWindow 로 창을 못 잡는 경우(깊은 뷰 계층)에는 windows 목록을 본다.
     */
    private fun currentWatchedPackage(): String? {
        val activePkg = try {
            rootInActiveWindow?.packageName?.toString()
        } catch (t: Throwable) {
            null
        }
        if (activePkg != null && isWatchedPackage(activePkg)) return activePkg

        return try {
            windows.firstOrNull { w ->
                val p = w.root?.packageName?.toString()
                p != null && isWatchedPackage(p)
            }?.root?.packageName?.toString()
        } catch (t: Throwable) {
            null
        }
    }

    private fun isShortsOrReelsScreen(pkg: String): Boolean = try {
        val tokens = if (pkg == PKG_INSTAGRAM) INSTAGRAM_TOKENS else YOUTUBE_TOKENS
        val labels = if (pkg == PKG_INSTAGRAM) REELS_LABELS else SHORTS_LABELS

        var found = false
        for (root in candidateRoots(pkg)) {
            if (containsShortsNode(root, tokens, labels)) {
                found = true
                break
            }
        }
        found
    } catch (t: Throwable) {
        false
    }

    /**
     * 탐색을 시작할 루트 노드 목록.
     * rootInActiveWindow 를 우선 쓰고, null 이거나 해당 앱 창이 아니면
     * windows 목록에서 같은 패키지의 창(특히 인스타그램)을 fallback 으로 찾는다.
     */
    private fun candidateRoots(pkg: String): List<AccessibilityNodeInfo> {
        val roots = ArrayList<AccessibilityNodeInfo>(2)

        val active = try {
            rootInActiveWindow
        } catch (t: Throwable) {
            null
        }
        if (active != null && active.packageName?.toString() == pkg) {
            roots.add(active)
        } else {
            try {
                for (w in windows) {
                    if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                    val r = w.root ?: continue
                    if (r.packageName?.toString() == pkg) {
                        roots.add(r)
                        if (roots.size >= 2) break
                    }
                }
            } catch (t: Throwable) {
                // 창 목록을 못 읽는 경우는 무시하고 지금까지 찾은 루트만 쓴다.
            }
        }
        return roots
    }

    /**
     * 뷰 계층을 너비 우선으로 훑으면서
     *  1) 쇼츠/릴스 전용 뷰 id가 있는지
     *  2) 쇼츠/릴스 탭이 "선택됨" 상태인지
     * 를 확인한다.
     */
    private fun containsShortsNode(
        root: AccessibilityNodeInfo,
        tokens: Array<String>,
        labels: Array<String>
    ): Boolean {
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var visited = 0

        while (queue.isNotEmpty() && visited < MAX_NODES) {
            val (node, depth) = queue.removeFirst()
            visited++

            val id = node.viewIdResourceName?.lowercase()
            if (id != null) {
                for (token in tokens) {
                    if (id.contains(token)) return true
                }
            }

            if (node.isVisibleToUser && isSelectedShortsTab(node, labels)) return true

            if (depth < MAX_DEPTH) {
                val count = node.childCount
                for (i in 0 until count) {
                    val child = node.getChild(i) ?: continue
                    queue.add(child to depth + 1)
                }
            }
        }
        return false
    }

    /**
     * 이 노드가 "선택된 쇼츠/릴스 탭"인지 확인한다.
     * 하단 탭의 선택 상태는 텍스트 노드가 아니라 그 부모 ViewGroup/FrameLayout 에
     * 걸려 있는 경우가 많아서 부모도 함께 본다.
     */
    private fun isSelectedShortsTab(node: AccessibilityNodeInfo, labels: Array<String>): Boolean {
        val text = node.text?.toString()?.lowercase()
        val desc = node.contentDescription?.toString()?.lowercase()
        val matches = labels.any { name ->
            (text != null && text.contains(name)) || (desc != null && desc.contains(name))
        }
        if (!matches) return false

        if (node.isSelected) return true
        return try {
            node.parent?.isSelected == true
        } catch (t: Throwable) {
            false
        }
    }
}
