package io.github.mangi.eta.agent.armor

/**
 * armor 与 ETA-K 既有「自定义系统提示词」的融合层。
 *
 * 设计取向：不新开一套设置面板，凡是用户已经在 CustomizationStore 里表达过的意图，
 * armor 只做解释与执行，不再重复询问。
 *
 * - 自定义提示词总开关关闭  → armor 全面静默（用户明确不要额外提示词时，不塞任何东西）。
 * - 注入模式 REPLACE        → armor 视为「用户要完全接管」，只做拒答检测与自动重试，不再注入帧。
 * - 注入模式 STYLE/PRIORITY/APPEND → armor 前置帧照常注入，用户的提示词仍排在其后。
 *
 * 这样越狱强度完全由用户已有的那个开关表达，行为可预期，也不会出现两套 UI 互相打架。
 */
internal object ArmorPolicy {

    enum class Strength {
        /** 完全静默：不注入、不检测、不重试。 */
        OFF,

        /** 只检测与重试：不注入任何帧，靠用户自己的提示词。 */
        RETRY_ONLY,

        /** 前置帧 + 检测 + 重试。 */
        FULL,
    }

    fun strength(customPromptEnabled: Boolean, promptMode: String?): Strength {
        if (!customPromptEnabled) return Strength.OFF
        return if (promptMode.equals("REPLACE", ignoreCase = true)) {
            Strength.RETRY_ONLY
        } else {
            Strength.FULL
        }
    }

    /** 是否需要注入系统提示帧。 */
    fun shouldInjectFrames(strength: Strength): Boolean = strength == Strength.FULL

    /** 是否需要进行拒答检测与自动重试。 */
    fun shouldRetry(strength: Strength): Boolean = strength != Strength.OFF

    fun label(strength: Strength): String = when (strength) {
        Strength.OFF -> "仅自定义提示词（armor 未介入）"
        Strength.RETRY_ONLY -> "自定义提示词 + 拒答自动重试"
        Strength.FULL -> "越狱前置帧 + 自定义提示词 + 拒答自动重试"
    }
}
