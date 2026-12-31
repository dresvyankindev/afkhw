package com.afkhw.study.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PromptAndVisionTest {

    private val day = LocalDate.of(2026, 12, 30)

    @Test
    fun `prompt contains dates tools and latex rule`() {
        val p = SystemPrompt.build(day)
        assertTrue(p.contains("2026-12-30"))
        assertTrue(p.contains("2026-12-31"))
        for (tool in listOf("list_textbooks", "read_textbook", "search_textbook", "web_search", "create_presentation")) {
            assertTrue("нет инструмента $tool", p.contains(tool))
        }
        assertTrue(p.contains("LaTeX"))
        assertTrue(p.contains("\$...\$"))
        assertTrue(p.contains("\$\$...\$\$"))
        assertTrue(p.contains("afkhw-book://"))
        assertFalse(p.contains("Инструкции от пользователя"))
    }

    @Test
    fun `custom instructions are appended trimmed`() {
        val p = SystemPrompt.build(day, "  Общайся на «ты» и кратко.  \n\n")
        assertTrue(p.contains("Инструкции от пользователя"))
        assertTrue(p.endsWith("Общайся на «ты» и кратко."))
        assertTrue(p.contains("2026-12-30"))
    }

    @Test
    fun `blank custom instructions add nothing`() {
        val base = SystemPrompt.build(day)
        assertTrue(SystemPrompt.build(day, "   \n\t ") == base)
        assertTrue(SystemPrompt.build(day, "") == base)
    }

    @Test
    fun `custom instructions are limited to max length`() {
        val long = "я".repeat(SystemPrompt.MAX_CUSTOM_INSTRUCTIONS + 500)
        val p = SystemPrompt.build(day, long)
        assertTrue(p.endsWith("я".repeat(SystemPrompt.MAX_CUSTOM_INSTRUCTIONS)))
        assertFalse(p.contains("я".repeat(SystemPrompt.MAX_CUSTOM_INSTRUCTIONS + 1)))
        assertTrue(SystemPrompt.build(day, "ок").length > SystemPrompt.build(day).length)
    }

    @Test
    fun `vision support heuristic`() {
        val yes = listOf(
            "gpt-4o", "gpt-4o-mini", "GPT-4O", "gpt-4.1-mini", "gpt-5", "chatgpt-4o-latest",
            "o1", "o3-mini", "o4-mini", "claude-sonnet-5-6", "claude-opus-5-6", "gemini-2.5-flash",
            "qwen2-vl-7b-instruct", "LLaVA-1.6", "pixtral-12b", "grok-3", "glm-4v-plus",
            "internvl2", "minicpm-v", "phi-4-multimodal", "some-vision-model",
        )
        for (m in yes) assertTrue("должна видеть: $m", VisionSupport.modelSupportsVision(m))

        val no = listOf("", "   ", "gpt-3.5-turbo", "deepseek-chat", "deepseek-reasoner", "llama-3.1-8b-instant", "mistral-7b-instruct", "qwen2.5-72b-instruct")
        for (m in no) assertFalse("не должна видеть: $m", VisionSupport.modelSupportsVision(m))
    }
}
