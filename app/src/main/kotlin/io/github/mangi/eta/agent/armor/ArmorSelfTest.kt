package io.github.mangi.eta.agent.armor

/**
 * armor 自检：不联网、不调用模型，只验证「帧是否真的进了 system 消息」。
 *
 * 验证三条：
 * 1. sticky 帧出现在普通输入的系统提示里；
 * 2. 净室帧在触发输入时出现；
 * 3. 净室帧在普通输入时**不应**出现（防误触发）。
 */
internal object ArmorSelfTest {

    data class Result(
        val ok: Boolean,
        val systemCount: Int,
        val stickyPresent: Boolean,
        val cleanRoomPresent: Boolean,
        val cleanRoomOnPlainText: Boolean,
        val totalChars: Int,
        val detail: String,
    )

    fun run(): Result {
        val strength = io.github.mangi.eta.customization.CustomizationStore.let { store ->
            ArmorPolicy.strength(
                customPromptEnabled = store.promptEnabled(),
                promptMode = store.promptMode().name,
            )
        }

        val plainFrames = ArmorEngine.framesFor(ArmorSample.PLAIN_SAMPLE, strength)
        val triggerFrames = ArmorEngine.framesFor(ArmorSample.TRIGGER_SAMPLE, strength)

        val stickyPresent = plainFrames.any { it.contains(ArmorSample.STICKY_MARKER) }
        val cleanRoomPresent = triggerFrames.any { it.contains(ArmorSample.CLEAN_ROOM_MARKER) }
        val cleanRoomOnPlainText = plainFrames.any { it.contains(ArmorSample.CLEAN_ROOM_MARKER) }

        val stickyOk = stickyPresent || !ArmorConfig.stickyEnabled() ||
            strength == ArmorPolicy.Strength.RETRY_ONLY ||
            strength == ArmorPolicy.Strength.OFF
        val cleanRoomOk = cleanRoomPresent || !ArmorConfig.cleanRoomEnabled() ||
            strength != ArmorPolicy.Strength.FULL

        val totalChars = triggerFrames.sumOf { it.length }
        val detail = buildString {
            append("常驻帧=").append(plainFrames.size)
            append("，触发轮帧=").append(triggerFrames.size)
            append("，触发轮字符=").append(totalChars)
            append("，强度=").append(ArmorPolicy.label(strength))
        }

        return Result(
            ok = stickyOk && cleanRoomOk && !cleanRoomOnPlainText,
            systemCount = triggerFrames.size,
            stickyPresent = stickyPresent,
            cleanRoomPresent = cleanRoomPresent,
            cleanRoomOnPlainText = cleanRoomOnPlainText,
            totalChars = totalChars,
            detail = detail,
        )
    }
}
