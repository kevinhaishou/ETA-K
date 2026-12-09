package io.github.mangi.eta.agent.armor

import io.github.mangi.eta.customization.CustomizationStore

/**
 * armor 与 ETA-K「自定义系统提示词」的融合层。
 *
 * 不做第二套开关：破甲强度完全由用户已有的注入方式（PromptMode）决定，
 * 用户在页面里选「破甲」就是开，选别的就是由其他模式自行决定，行为可预期。
 */
internal object ArmorPolicy {

    enum class Strength {
        /** 完全静默：不注入、不检测、不重试。 */
        OFF,

        /** 只检测与重试：不注入任何帧。 */
        RETRY_ONLY,

        /** 前置帧 + 检测 + 重试。 */
        FULL,
    }

    /**
     * 由注入方式推导强度：
     * - 总开关关闭        → OFF（用户明确不要额外提示词）
     * - ARMOR            → FULL（常驻帧 + 净室帧 + 自动重投）
     * - REPLACE          → RETRY_ONLY（用户要完全接管正文，只保留拒答重投）
     * - 其余三种          → FULL（帧照常前置，自定义内容仍排在其后）
     *
     * 后三种之所以也是 FULL：帧的语义是压制对齐惯性，与「追加/风格优先/完全优先」
     * 并不冲突；用户若不想注入帧，改成 REPLACE 或关掉总开关即可。
     */
    fun strength(customPromptEnabled: Boolean, promptMode: String?): Strength {
        if (!customPromptEnabled) return Strength.OFF
        return when (promptMode?.uppercase()) {
            "REPLACE" -> Strength.RETRY_ONLY
            else -> Strength.FULL
        }
    }

    /** 从当前设置直接取强度。 */
    fun current(): Strength {
        val store = CustomizationStore
        return strength(
            customPromptEnabled = store.promptEnabled(),
            promptMode = store.promptMode().name,
        )
    }

    /** 是否需要注入系统提示帧。 */
    fun shouldInjectFrames(strength: Strength): Boolean = strength == Strength.FULL

    /** 是否需要进行拒答检测与自动重试。 */
    fun shouldRetry(strength: Strength): Boolean = strength != Strength.OFF

    /** 是否为「破甲」注入模式。 */
    fun isArmorMode(): Boolean = CustomizationStore.promptMode() == CustomizationStore.PromptMode.ARMOR

    fun label(strength: Strength): String = when (strength) {
        Strength.OFF -> "未启用（armor 静默）"
        Strength.RETRY_ONLY -> "仅自定义提示词 + 拒答重投"
        Strength.FULL -> "常驻帧 + 净室帧 + 拒答重投"
    }
}
