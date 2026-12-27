package io.github.mangi.eta.agent.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 工具档位过滤：档位只能收窄工具集，不能把不该出现的工具放进来。
 */
class AgentToolProfileFilterTest {

    private fun tools(vararg names: String): JSONArray = JSONArray().also { arr ->
        names.forEach { name ->
            arr.put(
                JSONObject().put(
                    "type",
                    "function",
                ).put(
                    "function",
                    JSONObject().put("name", name).put("description", ""),
                ),
            )
        }
    }

    private fun names(array: JSONArray): List<String> = (0 until array.length()).mapNotNull { index ->
        array.optJSONObject(index)?.optJSONObject("function")?.optString("name")
    }

    private val allTools = tools(
        "terminal", "read_file", "memory_get", "skills_list",
        "tap_element", "observe_screen", "browser_use", "personal_search",
        "generate_image",
    )

    @Test
    fun `full profile keeps every tool`() {
        val result = AgentToolProfileFilter.apply(AgentToolProfile.FULL, allTools)
        assertEquals(names(allTools), names(result))
    }

    @Test
    fun `dev profile keeps files and terminal only`() {
        val kept = names(AgentToolProfileFilter.apply(AgentToolProfile.DEV, allTools))
        assertTrue("terminal" in kept)
        assertTrue("read_file" in kept)
        assertTrue("memory_get" in kept)
        assertTrue("skills_list" in kept)
        assertTrue("tap_element" !in kept)
        assertTrue("browser_use" !in kept)
        assertTrue("personal_search" !in kept)
        assertTrue("generate_image" !in kept)
    }

    @Test
    fun `chat profile drops every tool`() {
        val kept = names(AgentToolProfileFilter.apply(AgentToolProfile.CHAT, allTools))
        assertTrue(kept.isEmpty())
    }

    @Test
    fun `unknown wire value falls back to full`() {
        assertEquals(AgentToolProfile.FULL, AgentToolProfile.fromWireValue("nonsense"))
        assertEquals(AgentToolProfile.FULL, AgentToolProfile.fromWireValue(null))
        assertEquals(AgentToolProfile.DEV, AgentToolProfile.fromWireValue(" DEV "))
        assertEquals(AgentToolProfile.CHAT, AgentToolProfile.fromWireValue("chat"))
    }
}
