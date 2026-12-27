package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.model.provider.AgentModelFailure
import io.github.mangi.eta.agent.model.provider.EndpointKind

/**
 * 签名工具回合的上下文安全判定。
 *
 * 只有「把签名绑定到原始请求前缀」的协议必须等工具结果全部回传、签名用完才能改写上下文：
 * - Anthropic messages 的 thinking signature 绑定整段前缀；
 * - Gemini Interactions 的 thought step 同样绑定原始步骤位置（剥离签名会 400）。
 *
 * Gemini GenerateContent / Vertex GenerateContent 的 thoughtSignature 按内容在请求中的位置配对，
 * 折叠边界只停在完整工具批次之后（见 AgentContextCompactor.canSplit），尾部活跃工具回合原样保留，
 * 因此改写其之前的前缀不影响后续 functionResponse 配对，不需要为它长期锁住上下文。
 */
internal object SignedToolContext {
    fun hasPendingResponse(messages: List<AgentMessage>): Boolean {
        val latestAssistant = messages.asReversed()
            .firstOrNull { it is AgentMessage.Assistant } as? AgentMessage.Assistant
            ?: return false
        val replay = latestAssistant.replayState ?: return false
        return replay.locksSignedToolChain && latestAssistant.toolCalls.isNotEmpty()
    }

    /** 签名按内容位置配对、允许折叠已完成前置历史的协议族。 */
    fun allowsPrefixRewrite(messages: List<AgentMessage>): Boolean =
        endpointOf(messages) in RELOCATABLE_SIGNATURE_ENDPOINTS

    /** 压缩前的强制判定：只有前缀绑定型签名回合才必须等待工具结果。 */
    fun blocksCompaction(messages: List<AgentMessage>): Boolean =
        hasPendingResponse(messages) && !allowsPrefixRewrite(messages)

    fun compactionFailure(messages: List<AgentMessage>): AgentModelFailure =
        when (endpointOf(messages)) {
            EndpointKind.GEMINI_INTERACTIONS -> AgentModelFailure(
                "GEMINI_THINKING_CONTEXT_LOCKED",
                false,
                "当前 Gemini 工具回合的步骤签名绑定原始请求位置，提交工具结果前无法压缩上下文。",
            )
            EndpointKind.GEMINI_GENERATE_CONTENT,
            EndpointKind.VERTEX_GENERATE_CONTENT,
            -> AgentModelFailure(
                "SIGNED_TOOL_CONTEXT_LOCKED",
                false,
                "当前工具回合的签名与工具结果尚未配对，本轮无法压缩上下文。",
            )
            else -> AgentModelFailure(
                "ANTHROPIC_THINKING_CONTEXT_LOCKED",
                false,
                "当前 Anthropic 工具回合的思考签名绑定原始上下文，提交工具结果前无法压缩上下文。",
            )
        }

    private fun endpointOf(messages: List<AgentMessage>): EndpointKind? =
        (messages.asReversed().firstOrNull { it is AgentMessage.Assistant } as? AgentMessage.Assistant)
            ?.replayState
            ?.endpoint

    private val RELOCATABLE_SIGNATURE_ENDPOINTS = setOf(
        EndpointKind.GEMINI_GENERATE_CONTENT,
        EndpointKind.VERTEX_GENERATE_CONTENT,
    )
}
