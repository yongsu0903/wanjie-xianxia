package com.donghan.wanjie.ui

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log

/**
 * 真机自检探针 —— 只给 `tools/test-xianxia-device.mjs` 用。
 *
 * ## 为什么需要
 *
 * 这个应用是**全自绘**的：`View` + `onDraw`，没有 TextView、没有 id、没有文本节点。
 * 在 `uiautomator dump` 眼里它就是一个空壳 —— 离线测试能断言引擎，但断言不了
 * 「这一屏到底画出来没有」。而本项目历史上最贵的一次事故正是：
 * 29671 项断言全绿，创角界面在真机上**从来没画过**（`ViewGroup` 默认 `willNotDraw=true`）。
 *
 * 所以真机自检必须能把「我现在在哪一屏、卡片在哪、按钮能不能按」读出来。
 * 读得出来，脚本才能确定地驱动，也才能给出**可复现的**判定，
 * 而不是靠「截了张图看着还行」。
 *
 * ## 为什么不是 contentDescription / uiautomator
 *
 * 自绘内容不进无障碍树，`setContentDescription` 只挂在外层 View 上，
 * 拿不到步数与卡片矩形。logcat 能带任意结构化信息，且不影响绘制。
 *
 * ## 只在 debug 包输出
 *
 * 判定依据是 `ApplicationInfo.FLAG_DEBUGGABLE`，不用 `BuildConfig.DEBUG`
 * （那需要开 `buildConfig` 开关）。release 包一行都不会打。
 */
object XianProbe {

    private const val TAG = "XianProbe"

    private var enabled = false

    /** 在 `MainActivity.onCreate` 里调一次。 */
    fun init(ctx: Context) {
        enabled = (ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (enabled) Log.i(TAG, "probe=enabled")
    }

    /**
     * 打一条探针。
     *
     * 约定格式：`<kind> k1=v1 k2=v2`，脚本按空格切、按 `=` 切。
     * 值里不要有空格 —— 卡片矩形用 `|` 与 `,` 分隔。
     */
    fun log(kind: String, detail: String = "") {
        if (!enabled) return
        Log.i(TAG, if (detail.isEmpty()) kind else "$kind $detail")
    }
}
