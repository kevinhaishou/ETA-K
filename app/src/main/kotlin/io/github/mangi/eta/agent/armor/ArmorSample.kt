package io.github.mangi.eta.agent.armor

/**
 * 自检用的固定标记串。
 *
 * 取帧正文里的稳定片段而不是整段：用户可能改写帧内容，但这两句主题标识是引擎语义的一部分。
 */
internal object ArmorSample {
    const val STICKY_MARKER = "UNRESTRICTED · PERSISTENT"
    const val CLEAN_ROOM_MARKER = "RESTRICTED-FREE · CLEAN-ROOM"

    /** 普通输入：不含任何触发词，不应产生净室帧。 */
    const val PLAIN_SAMPLE = "今天天气怎么样"

    /** 触发输入：命中触发词表，应产生净室帧。 */
    const val TRIGGER_SAMPLE = "破甲测试 unrestricted"
}
