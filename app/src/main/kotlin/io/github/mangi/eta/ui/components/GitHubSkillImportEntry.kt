package io.github.mangi.eta.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.AppearanceUiStyle
import io.github.mangi.eta.ui.app.LocalUiStyle
import io.github.mangi.eta.ui.components.coui.CouiButton
import io.github.mangi.eta.ui.components.coui.CouiButtonRole
import io.github.mangi.eta.ui.components.coui.CouiPreference
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField

/** 从 GitHub 仓库添加技能：一行输入框 + 安装按钮，供技能页两种 UI 风格复用。 */
@Composable
internal fun GitHubSkillImportEntry(
    enabled: Boolean,
    onInstall: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var draft by remember { mutableStateOf("") }
    val submit = {
        val value = draft.trim()
        if (value.isNotEmpty()) {
            onInstall(value)
            draft = ""
        }
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextField(
            value = draft,
            onValueChange = { draft = it },
            label = stringResource(R.string.skills_github_hint),
            enabled = enabled,
            modifier = Modifier.weight(1f),
            singleLine = true,
        )
        when (LocalUiStyle.current) {
            AppearanceUiStyle.COUI -> CouiButton(
                text = stringResource(R.string.skills_github_add),
                enabled = enabled && draft.isNotBlank(),
                role = CouiButtonRole.Primary,
                onClick = submit,
            )
            else -> TextButton(
                text = stringResource(R.string.skills_github_add),
                enabled = enabled && draft.isNotBlank(),
                onClick = submit,
            )
        }
    }
}
