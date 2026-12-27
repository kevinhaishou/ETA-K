package io.github.mangi.eta.ui.markdown

import io.github.mangi.eta.ui.markdown.rich.ChartBlockSpec
import io.github.mangi.eta.ui.markdown.rich.DocumentBlockSpec
import io.github.mangi.eta.ui.markdown.rich.ImageGridSpec
import io.github.mangi.eta.ui.markdown.rich.InteractiveUiSpec
import io.github.mangi.eta.ui.markdown.rich.ListBlockSpec
import io.github.mangi.eta.ui.markdown.rich.KeyValueBlockSpec
import io.github.mangi.eta.ui.markdown.rich.TableBlockSpec
import io.github.mangi.eta.ui.markdown.rich.TaskStatusSpec
import io.github.mangi.eta.ui.markdown.rich.VideoCardSpec
import io.github.mangi.eta.ui.markdown.rich.MermaidBlockSpec

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.AnnotatedString
import io.ratex.DisplayList

/**
 * 解析后的 Markdown 文档：后台线程从 GFM AST 构建，Compose 只负责绘制。
 *
 * 所有块都以源码起始偏移 [MarkdownBlock.offset] 作为身份：流式输出只在尾部追加，
 * 已完成块的偏移与内容都不再变化，构建器会复用同一实例，组合期据此直接跳过。
 */
@Immutable
internal class MarkdownDocument(
    val blocks: List<MarkdownBlock>,
    /** 文档内所有参与逐字显现的块，用于让显现协调器丢弃已消失的旧块。 */
    val revealKeys: Set<RevealBlockKey>,
    /** 链接与行内代码颜色在构建时写入；主题变化后旧文档不能直接复用。 */
    val inlineStyle: MarkdownInlineStyle,
)

@Immutable
internal sealed interface MarkdownBlock {
    val offset: Int
}

/** 承载一段富文本的叶子块；[revealKey] 即其源码偏移。 */
internal sealed interface MarkdownTextBlock : MarkdownBlock {
    val text: AnnotatedString
    val inlineMath: List<InlineMathSpec> get() = emptyList()
    val revealKey: RevealBlockKey get() = RevealBlockKey(offset)
}

@Immutable
internal data class InlineMathSpec(
    val id: String,
    val latex: String,
    val rawSource: String,
    val displayList: DisplayList,
    /** 在 [MarkdownTextBlock.text] 中的字符区间，逐字显现将其视为单个不可分割原子步。 */
    val rangeStart: Int,
    val rangeEnd: Int,
    /** 紧邻左侧汉字且无空格时的补偿微距（单位 em）。 */
    val leadingSpaceEm: Float = 0f,
    /** 紧邻右侧汉字且无空格时的补偿微距（单位 em）。 */
    val trailingSpaceEm: Float = 0f,
)

internal data class MarkdownParagraph(
    override val offset: Int,
    override val text: AnnotatedString,
    override val inlineMath: List<InlineMathSpec> = emptyList(),
) : MarkdownTextBlock

internal data class MarkdownHeading(
    override val offset: Int,
    val level: Int,
    override val text: AnnotatedString,
    override val inlineMath: List<InlineMathSpec> = emptyList(),
) : MarkdownTextBlock

internal data class MarkdownCode(
    override val offset: Int,
    val language: String?,
    override val text: AnnotatedString,
) : MarkdownTextBlock

/** Mermaid 图表块：由 ```mermaid 围栏解析而来。 */
internal data class MarkdownMermaid(
    override val offset: Int,
    val spec: MermaidBlockSpec,
    val isStreamingOpen: Boolean = false,
) : MarkdownBlock

/** 图片画廊块：由 ```eta-gallery 围栏解析而来。 */
internal data class MarkdownImageGallery(
    override val offset: Int,
    val spec: ImageGridSpec,
) : MarkdownBlock

/** 图表块：由 ```eta-chart 围栏解析而来。 */
internal data class MarkdownChart(
    override val offset: Int,
    val spec: ChartBlockSpec,
) : MarkdownBlock

/** 任务进度块：由 ```eta-task 围栏解析而来。 */
internal data class MarkdownTaskStatus(
    override val offset: Int,
    val spec: TaskStatusSpec,
) : MarkdownBlock

/** 视频卡片块：由 ```eta-video 围栏解析而来。 */
internal data class MarkdownVideo(
    override val offset: Int,
    val spec: VideoCardSpec,
) : MarkdownBlock

/** 文档块：由 ```eta-doc 围栏解析而来。 */
internal data class MarkdownDocCard(
    override val offset: Int,
    val spec: DocumentBlockSpec,
) : MarkdownBlock

/** 交互控件块：由 ```eta-ui 围栏解析而来。 */
internal data class MarkdownInteractiveUi(
    override val offset: Int,
    val spec: InteractiveUiSpec,
) : MarkdownBlock

/** 列表块：由 ```eta-list 围栏解析而来，行可带标题/副标题/尾部与语义色。 */
internal data class MarkdownListCard(
    override val offset: Int,
    val spec: ListBlockSpec,
) : MarkdownBlock

/** 键值块：由 ```eta-kv 围栏解析而来，用于参数、配置一类的对照展示。 */
internal data class MarkdownKeyValueCard(
    override val offset: Int,
    val spec: KeyValueBlockSpec,
) : MarkdownBlock

/** 表格块：由 ```eta-table 围栏解析而来，与 Markdown 原生表格视觉一致但可带标题。 */
internal data class MarkdownTableCard(
    override val offset: Int,
    val spec: TableBlockSpec,
) : MarkdownBlock

/**
 * 独立块级数学公式（`$$...$$` 或 `\[...\]`）。
 *
 * [displayList] 由后台线程经 RaTeX 预排版；解析失败或原生引擎不可用时为 `null`，
 * 界面退回按原文显示 [rawSource]，确保公式内容不丢失且始终可复制。
 */
@Immutable
internal data class MarkdownMath(
    override val offset: Int,
    val latex: String,
    val rawSource: String,
    val displayList: DisplayList?,
) : MarkdownBlock {
    val revealKey: RevealBlockKey get() = RevealBlockKey(offset)
}

internal data class MarkdownQuote(
    override val offset: Int,
    val blocks: List<MarkdownBlock>,
) : MarkdownBlock

internal data class MarkdownAlert(
    override val offset: Int,
    val kind: MarkdownAlertKind,
    val blocks: List<MarkdownBlock>,
) : MarkdownBlock

internal enum class MarkdownAlertKind { Note, Tip, Important, Warning, Caution }

internal data class MarkdownList(
    override val offset: Int,
    val ordered: Boolean,
    /** 松散列表的项之间保留段落级留白，紧凑列表只保留行距。 */
    val loose: Boolean,
    val items: List<MarkdownListItem>,
) : MarkdownBlock

internal data class MarkdownListItem(
    val offset: Int,
    /** 有序列表的序号；无序列表为 null。 */
    val number: Int?,
    /** 任务列表的勾选状态；普通列表项为 null。 */
    val checked: Boolean?,
    val blocks: List<MarkdownBlock>,
    /** marker 与首个文本块同时出现，避免流式时先冒出孤立的圆点。 */
    val markerRevealKey: RevealBlockKey?,
)

internal data class MarkdownTable(
    override val offset: Int,
    val alignments: List<MarkdownColumnAlign>,
    val header: List<MarkdownTableCell>,
    val rows: List<List<MarkdownTableCell>>,
) : MarkdownBlock

internal data class MarkdownTableCell(
    override val offset: Int,
    override val text: AnnotatedString,
    override val inlineMath: List<InlineMathSpec> = emptyList(),
) : MarkdownTextBlock

internal enum class MarkdownColumnAlign { Start, Center, End }

internal data class MarkdownRule(override val offset: Int) : MarkdownBlock
