package com.adong.adchat.supermode

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class SuperModeTest {
    private val tea = Preference("奶茶喜欢古茗、三分糖、去冰")
    private val shoes = Preference("跑鞋偏好安踏，42码，黑色")
    private val personal = Preference("请用简洁的中文")
    private val notes = listOf(tea, shoes, personal)

    @Test fun draftSuggestionsAreLocalAndLimited() {
        assertEquals(Panel.Tasks, draftPanel("帮我点个外卖，随便选个奶茶"))
        assertEquals(Panel.Tasks, draftPanel("我想买双鞋，帮我用京东挑一下"))
        assertEquals(Panel.Shifts, draftPanel("上班前提醒我开空调"))
        assertEquals(Panel.Memory, draftPanel("请记住我喜欢喝无糖奶茶"))
        assertNull(draftPanel("解释一下系统设计"))
        assertNull(draftPanel("帮我点奶茶".repeat(100)))
    }

    @Test fun recallIsExplicitScopedAndBounded() {
        fun recall(enabled: Boolean = true, temporary: Boolean = false, project: Boolean = false) =
            memoryPrompt(notes, "奶茶", enabled, temporary, project)
        assertTrue(recall().contains(tea.text))
        assertTrue(recall().contains(personal.text))
        assertFalse(recall().contains(shoes.text))
        assertEquals("", recall(enabled = false))
        assertEquals("", recall(temporary = true))
        assertEquals("", recall(project = true))
        assertEquals("", memoryPrompt(notes, "", true, false, false))
        assertFalse(memoryPrompt(List(8) { Preference("条目$it") }, "今天", true, false, false).contains("条目5"))
    }

    @Test fun explicitSpecsTakePriorityAndNegationsAreNotPositivePreferences() {
        val plan = ShoppingPlan.suggest(Topic.Drink, "今天想喝喜茶，半糖", notes)
        assertEquals("喜茶 奶茶", plan.query)
        assertEquals(listOf("半糖", "去冰"), plan.options)
        assertEquals("", ShoppingPlan.suggest(Topic.Drink, "不要古茗", emptyList()).brand)
        assertEquals("安踏 跑鞋 黑色 42码", ShoppingPlan.suggest(Topic.Shoes, "帮忙买双鞋", notes).query)
    }

    @Test fun modelOnlyProvidesEditableCommerceTerms() {
        val ok = """{"brand":"古茗","product":"芋泥奶茶","options":["少糖","去冰"]}"""
        assertEquals(MEITUAN, ShoppingPlan.fromSuggestion(Topic.Drink, ok).pkg)
        assertEquals(listOf("少糖", "去冰"), ShoppingPlan.fromSuggestion(Topic.Drink, ok).options)
        for (invalid in listOf(ok.replace("去冰", "去支付"), ok.replace("古茗", "https://x.test"),
            ok.replace("去冰", "加入购物车"), ok.replace("去冰", "其他按钮"), ok.replace("去冰", "半糖"),
            ok.replace("芋泥奶茶", ""), ok.replaceFirst("{", """{"action":"click","""))) {
            assertTrue(runCatching { ShoppingPlan.fromSuggestion(Topic.Drink, invalid) }.isFailure)
        }
    }

    @Test fun editedDrinkSpecsAndAmbiguousControlsCannotTriggerUnplannedActions() {
        val plan = ShoppingPlan.suggest(Topic.Drink, "选杯奶茶", notes)
        val page = listOf(Control("奶茶"), Control("加入购物车"))
        for (option in listOf("加入购物车", "去结算", "收藏店铺", "其他按钮")) {
            val edited = plan.copy(options = listOf(option))
            val decision = ShoppingFlow.decide(edited, Step(Stage.Options), page + Control(option))
            assertNull(decision?.next)
        }
        val last = Step(Stage.Options, plan.options.size)
        assertNull(ShoppingFlow.decide(plan, last, page + Control("去结算"))?.next)
        assertNull(ShoppingFlow.decide(plan, last, page + Control("加入购物车"))?.next)
        assertNull(ShoppingFlow.decide(plan, Step(Stage.Menu), listOf(Control("奶茶 加入购物车")))?.next)
        assertEquals(Step(Stage.Basket), ShoppingFlow.decide(plan, last, page)?.next)
    }

    @Test fun drinkStopsAtOrderReviewAndNeverRepeatsCartMutation() {
        val plan = ShoppingPlan.suggest(Topic.Drink, "选杯奶茶", notes)
        var step = Step()
        fun run(vararg options: String): String {
            val views = options.map { Control(it, editable = it == "搜索商品" || it == plan.query) }
            val change = requireNotNull(ShoppingFlow.decide(plan, step, views))
            step = requireNotNull(change.next)
            return if (change.fill) plan.query else views[change.index].label
        }
        assertEquals("搜索", run("首页", "搜索"))
        assertEquals("古茗 奶茶", run("搜索商品", "搜索"))
        assertEquals("搜索", run(plan.query, "搜索"))
        assertEquals("古茗（三店）", run("古茗 已打烊", "喜茶店", "古茗（三店）"))
        assertEquals("珍珠奶茶", run("奶茶 售罄", "珍珠奶茶"))
        assertEquals("选规格", run("珍珠奶茶", "选规格"))
        assertEquals("三分糖", run("珍珠奶茶", "全糖", "三分糖"))
        assertEquals("去冰", run("珍珠奶茶", "去冰"))
        assertEquals("加入购物车", run("珍珠奶茶", "加入购物车"))
        assertNull(ShoppingFlow.decide(plan, step, listOf(Control("加入购物车"))))
        assertEquals("去结算", run("去结算"))
        val stop = ShoppingFlow.decide(plan, step, listOf(Control("提交订单"), Control("支付")))!!
        assertNull(stop.next)
        assertEquals(-1, stop.index)
    }

    @Test fun sensitivePagesAndAmbiguousSearchNeverCauseActions() {
        val plan = ShoppingPlan.suggest(Topic.Drink, "", notes)
        for (label in listOf("提交订单", "收银台", "立即购买", "支付", "验证码", "输入密码", "滑块验证", "授权登录")) {
            for (stage in Stage.entries) {
                val decision = ShoppingFlow.decide(plan, Step(stage),
                    listOf(Control("搜索"), Control("搜索商品", editable = true), Control("去结算"), Control(label)))
                assertNull(decision?.next)
            }
        }
        assertNull(ShoppingFlow.decide(plan, Step(), listOf(Control("搜索"), Control("A", true), Control("B", true))))
        assertNull(ShoppingFlow.decide(plan, Step(Stage.Options), listOf(Control("奶茶"), Control("全糖"), Control("加入购物车"))))
        assertNull(ShoppingFlow.decide(plan, Step(Stage.Product), listOf(Control("奶茶"), Control("去结算"), Control("选规格")))?.next)
    }

    @Test fun jdOpensOneRelevantItemThenStops() {
        val plan = ShoppingPlan.suggest(Topic.Shoes, "鞋", notes)
        val pick = ShoppingFlow.decide(plan, Step(Stage.Results), listOf("安踏跑鞋一号", "安踏黑色跑鞋 42码", "其他跑鞋").map { Control(it) })!!
        assertEquals(1, pick.index)
        assertNull(ShoppingFlow.decide(plan, pick.next!!, listOf(Control("加入购物车")))?.next)
    }

    @Test fun shiftParserRejectsInvalidRowsAndUsesOnlyStart() {
        val shifts = parseShifts("2027-01-02 09:00-17:00\n2027/1/2,09:00\n2027年1月3日 早班 08：30\n" +
            "2027-02-29 10:00\n2027-2-2 25:00\n2027-03-01 休息 09:00\n2027-03-02 00:15\n3/5 9:00")
        assertEquals(listOf("2027-01-02 09:00", "2027-01-03 08:30", "2027-03-02 00:15"), shifts.map { it.format(shiftFormat) })
        val zone = ZoneId.of("Asia/Shanghai")
        assertEquals(LocalDateTime.parse("2027-03-01T23:45").atZone(zone).toInstant().toEpochMilli(), Shift(shifts.last(), 30).alarmMillis(zone))
    }

    @Test fun visitsIgnoreWindowChurnEnforceExclusionsAndGlobalCooldown() {
        val gate = Visits()
        val apps = setOf("tea", "shoes")
        fun enter(pkg: String, sec: Long, enabled: Set<String> = apps) = gate.enter(pkg, enabled, 2, sec * 1000)
        assertFalse(enter("tea", 0))
        assertFalse(enter("tea", 21))
        assertFalse(enter("excluded", 22))
        assertTrue(enter("tea", 40))
        assertFalse(enter("shoes", 43))
        assertFalse(enter("excluded", 44))
        assertFalse(enter("shoes", 65))
        assertFalse(enter("tea", 4001))
        assertFalse(enter("excluded", 4002))
        assertFalse(enter("tea", 4021, emptySet()))
        assertFalse(enter("tea", 4050))
        assertFalse(enter("excluded", 4051))
        assertTrue(enter("tea", 4071))
    }
}
