package com.donghan.wanjie.engine

/**
 * 存档槽位的**删除二次确认状态机**。
 *
 * ## 为什么单独抽到 engine-core
 *
 * 「第一次点变成确认、第二次才真删」是个状态机，它最容易出的两种错是：
 * **第一次点就删了**（误触丢档），或**点了确认却不删**（玩家以为删了没删）。
 * 两者都不会让编译失败，只有真机误触一次才发现 —— 那时档已经没了。
 *
 * 放在 app 层就只能靠手点验证；放在这里可以无设备断言。
 * 这个类**不碰文件系统**：真删由调用方在 [Result.CONFIRMED] 时执行。
 */
object SaveDeleteGuard {

    enum class Result {
        /** 第一次点：已进入待确认，尚未删除。 */
        ARMED,

        /** 本来就在待确认态，这次应真的删除。 */
        CONFIRMED,

        /** 该槽不该有删除动作（自动存档槽 / 空槽）。 */
        NOT_ALLOWED,
    }

    /**
     * 是否为可删除的槽位。
     *
     * 自动存档槽**不提供删除**：它是兜底，删了等于自断后路。
     */
    fun canDelete(slot: Int, exists: Boolean): Boolean =
        slot != SaveStore.AUTO_SLOT && exists

    /**
     * 点了一次删除按钮后的状态转移。
     *
     * @param armedSlot 当前处于待确认的槽（null = 无）
     * @return 新的待确认槽 与 本次结果
     */
    fun tap(slot: Int, exists: Boolean, armedSlot: Int?): Pair<Int?, Result> {
        if (!canDelete(slot, exists)) return null to Result.NOT_ALLOWED

        return if (armedSlot == slot) {
            null to Result.CONFIRMED
        } else {
            // 点到另一个槽的删除，确认态**转移**过去（不会顺带删掉上一个）
            slot to Result.ARMED
        }
    }
}
