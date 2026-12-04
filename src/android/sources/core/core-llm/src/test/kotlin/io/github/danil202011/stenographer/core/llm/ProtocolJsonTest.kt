package io.github.danil202011.stenographer.core.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ProtocolJsonTest {
    @Test
    fun rejectsMissingSummary() {
        assertNull(ProtocolJson.parse("{}"))
        assertNull(ProtocolJson.parse("""{"summary":" "}"""))
        assertNotNull(ProtocolJson.parse("""{"summary":"Обсудили отчёт."}"""))
    }

    @Test
    fun keepsMatchingTasksWithDifferentOwnersOrDeadlines() {
        fun protocol(owner: String, due: String) = requireNotNull(ProtocolJson.parse(
            """{"summary":"Обсудили отчёт.","tasks":[{"task":"Обновить отчёт","assignee":"$owner","due":"$due"}]}""",
        ))
        val first = protocol("Анна", "четверг")
        val merged = ProtocolJson.merge(listOf(first, first, protocol("Иван", "четверг"), protocol("Анна", "пятница")))
        assertEquals(3, merged.tasks.size)
    }
}
