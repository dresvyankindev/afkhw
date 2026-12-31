package com.afkhw.study.agent

/**
 * Цикл агента: отправляет историю модели, выполняет запрошенные инструменты,
 * добавляет результаты и повторяет, пока модель не даст финальный ответ.
 */
class AgentLoop(
    private val llm: LlmClient,
    private val tools: ToolHost,
    private val maxSteps: Int = 8,
) {
    suspend fun run(
        history: MutableList<AgentMsg>,
        onToolCall: (ToolCall) -> Unit = {},
        onToolResult: (ToolCall, String) -> Unit = { _, _ -> },
    ): AssistantMsg {
        var steps = 0
        while (true) {
            val defs = tools.defs()
            val reply = llm.chat(history, defs)
            if (reply.toolCalls.isEmpty()) {
                history.add(reply)
                return reply
            }
            if (steps >= maxSteps) {
                // Не оставляем в истории незавершённый вызов инструментов.
                val fallback = reply.text.ifBlank { "Извини, не получилось завершить ответ. Попробуй переформулировать вопрос." }
                return AssistantMsg(text = fallback)
            }
            history.add(reply)
            for (call in reply.toolCalls) {
                onToolCall(call)
                val result = tools.callRich(call.name, call.arguments)
                onToolResult(call, result.content)
                history.add(ToolResultMsg(call.id, call.name, result.content, result.images))
            }
            steps++
        }
    }
}
