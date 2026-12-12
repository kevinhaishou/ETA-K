package io.github.mangi.eta.ui.screens.browser

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class AgentBrowserActivityTest {
    @Test
    fun browserWindowIsPrivateAndSharesTheSessionProcess() {
        val context = RuntimeEnvironment.getApplication()
        val component = ComponentName(context, AgentBrowserActivity::class.java)
        val info = context.packageManager.getActivityInfo(component, 0)
        assertFalse(info.exported)
        assertEquals(context.applicationInfo.processName, info.processName)
    }

    @Test
    fun explicitLaunchKeepsConversationIdentity() {
        val context = RuntimeEnvironment.getApplication()
        val intent = AgentBrowserActivity.createIntent(context, "conversation-a")
        assertEquals(ComponentName(context, AgentBrowserActivity::class.java), intent.component)
        // 包名在 feb618c0 从 mangi.eta 改到 kevinhaishou.etak，硬编码旧 key 会失效；
        // 直接引用常量，后续再改名也不会漂移。
        assertEquals("conversation-a", intent.getStringExtra(AgentBrowserActivity.EXTRA_SESSION_KEY))
    }

    @Test
    fun missingSessionDoesNotOpenAnUnrelatedPage() {
        val controller = Robolectric.buildActivity(AgentBrowserActivity::class.java, Intent()).create()
        try {
            assertTrue(controller.get().isFinishing)
        } finally {
            controller.destroy()
        }
    }
}
