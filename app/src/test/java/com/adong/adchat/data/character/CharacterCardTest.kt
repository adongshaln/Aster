package com.adong.adchat.data.character

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterCardTest {
    @Test
    fun characterCardIgnoresSurroundingProse() {
        val card = CharacterCard.parse("好的。\n```json\n{\"name\":\"林夏\",\"description\":\"住在旧书店\",\"personality\":\"寡言\",\"scenario\":\"雨夜\"}\n```")
        assertEquals("林夏", card.name)
        assertTrue(card.description.contains("旧书店"))
    }

    @Test
    fun cardTextWithBracesDoesNotBreakExtraction() {
        val withBrace = """{"name":"林夏","description":"规则 { 不挂牌 } 写在纸上"}"""
        val card = CharacterCard.parse(withBrace)
        assertEquals("林夏", card.name)
        assertTrue(card.description.contains("不挂牌"))

        val prose = "说明文字带 { 括号 }\n{\"name\":\"乔\",\"description\":\"掌事\"}"
        val fromProse = CharacterCard.parse(prose)
        assertEquals("乔", fromProse.name)
    }
}
