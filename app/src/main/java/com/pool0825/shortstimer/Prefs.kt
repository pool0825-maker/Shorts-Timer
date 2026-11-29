package com.pool0825.shortstimer

import android.content.Context
import android.content.SharedPreferences

/**
 * 앱 설정값 저장소.
 * MainActivity(설정 화면)와 ShortsTimerAccessibilityService(감지 서비스)가 같은 값을 공유한다.
 */
object Prefs {

    private const val NAME = "shorts_timer_prefs"

    const val KEY_ENABLED = "app_enabled"            // 앱 전체 ON/OFF
    const val KEY_YOUTUBE = "target_youtube"          // 유튜브 쇼츠 감지
    const val KEY_INSTAGRAM = "target_instagram"      // 인스타그램 릴스 감지
    const val KEY_LIMIT_SECONDS = "limit_seconds"     // 제한 시간(초)
    const val KEY_EXIT_ACTION = "exit_action"         // 종료 방식

    const val ACTION_BACK = "back"                    // 쇼츠/릴스만 닫기(뒤로가기)
    const val ACTION_HOME = "home"                    // 홈 화면으로 나가기

    const val DEFAULT_LIMIT_SECONDS = 180
    val LIMIT_OPTIONS_SECONDS = intArrayOf(60, 180, 300, 600)

    fun get(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun limitSeconds(sp: SharedPreferences): Int =
        sp.getInt(KEY_LIMIT_SECONDS, DEFAULT_LIMIT_SECONDS)

    fun exitAction(sp: SharedPreferences): String =
        sp.getString(KEY_EXIT_ACTION, ACTION_BACK) ?: ACTION_BACK
}
