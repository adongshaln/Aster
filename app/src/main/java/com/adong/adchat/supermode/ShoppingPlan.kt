package com.adong.adchat.supermode

internal const val MEITUAN = "com.sankuai.meituan.takeoutnew"
internal const val JD = "com.jingdong.app.mall"

private val stores = listOf("古茗", "茶百道", "蜜雪冰城", "霸王茶姬", "喜茶", "奈雪的茶", "沪上阿姨", "一点点", "益禾堂", "书亦烧仙草", "CoCo")
private val drinks = listOf("伯牙绝弦", "多肉葡萄", "杨枝甘露", "茉莉奶绿", "珍珠奶茶", "芋泥奶茶", "椰果奶茶", "柠檬茶", "奶绿", "乌龙奶茶", "奶茶", "果茶")
private val shoes = listOf("跑步鞋", "跑鞋", "篮球鞋", "板鞋", "休闲鞋", "运动鞋", "凉鞋", "皮鞋", "帆布鞋", "鞋")
private val brands = listOf("耐克", "阿迪达斯", "李宁", "安踏", "特步", "亚瑟士", "匹克", "新百伦", "斯凯奇", "Nike", "Adidas")
private val specGroups = listOf(
    listOf("无糖", "不另外加糖", "零糖", "三分糖", "五分糖", "半糖", "七分糖", "少糖", "全糖", "微糖", "标准糖", "正常糖"),
    listOf("去冰", "少冰", "正常冰", "常温", "温热", "热饮", "多冰", "微冰"),
    listOf("超大杯", "中杯", "大杯", "小杯")
)

internal data class ShoppingPlan(
    val pkg: String, val product: String, val brand: String, val options: List<String>
) {
    val isDrink get() = pkg == MEITUAN
    val query get() = listOf(brand, product).plus(if (isDrink) emptyList() else options)
        .filter(String::isNotBlank).joinToString(" ")

    // A drink option becomes a button label. Limit those labels even on manually edited plans.
    val issue: String? get() {
        if (pkg != MEITUAN && pkg != JD || product.isBlank() || query.length > 64)
            return "请核对商品和搜索词"
        if (listOf(brand, product).plus(options).any(ShoppingFlow::actionLabel))
            return "搜索条件中含有操作名称，请修改后再代办"
        if (isDrink) {
            val groups = options.map { option -> specGroups.indexOfFirst { option in it } }
            if (-1 in groups) return "仅支持常用甜度、冰量和杯型。其他规格请手动选择。"
            if (groups.distinct().size != groups.size) return "同一类规格只能选一项"
        }
        return null
    }

    companion object {
        // The model may only propose editable search fields. It cannot choose a package or an action.
        fun fromSuggestion(topic: Topic, raw: String): ShoppingPlan {
            val obj = org.json.JSONObject(raw.trim())
            require(topic != Topic.Personal && obj.keys().asSequence().toSet() == setOf("brand", "product", "options"))
            fun field(value: Any, limit: Int): String {
                require(value is String && value.length <= limit &&
                    value.all { it.isLetterOrDigit() || it in " ·.-" } && !ShoppingFlow.protectedAction(value))
                return value.trim()
            }
            val options = obj.getJSONArray("options")
            require(options.length() <= 3)
            val terms = (0 until options.length()).map { field(options.get(it), 10) }.filter(String::isNotBlank)
            val plan = ShoppingPlan(if (topic == Topic.Drink) MEITUAN else JD,
                field(obj.get("product"), 24), field(obj.get("brand"), 18), terms)
            require(plan.issue == null && terms.joinToString(" ").length <= 22)
            return plan
        }

        fun suggest(topic: Topic, request: String, notes: List<Preference>): ShoppingPlan {
            val inputs = listOf(request) + notes.filter { it.topic == topic }.map { it.text }
            val parts = inputs.flatMap { it.split(Regex("[，,。；;\\n]")) }
            val (excluded, clauses) = parts.partition { Regex("不喜欢|不喝|不要|不买|过敏|忌|避免|排除|讨厌").containsMatchIn(it) }
            fun match(choices: List<String>) = clauses.firstNotNullOfOrNull { clause ->
                choices.firstOrNull { option -> clause.contains(option, true) && excluded.none { option in it } }
            }.orEmpty()
            return if (topic == Topic.Drink) {
                val product = match(drinks - "奶茶").ifEmpty { "奶茶" }
                ShoppingPlan(MEITUAN, product, match(stores), specGroups.map(::match).filter(String::isNotBlank))
            } else {
                val size = clauses.firstNotNullOfOrNull { Regex("""\d{2}(\.5)?码""").find(it)?.value }
                ShoppingPlan(JD, match(shoes - "鞋").ifBlank { "运动鞋" }, match(brands),
                    listOfNotNull(match(listOf("黑色", "白色", "灰色", "蓝色", "红色")).ifBlank { null }, size))
            }
        }
    }
}

internal enum class Stage { Open, Search, Submit, Results, Menu, Product, Options, Basket, Review }
internal data class Step(val stage: Stage = Stage.Open, val option: Int = 0)
internal data class Control(
    val label: String, val editable: Boolean = false, val clickable: Boolean = true,
    val selected: Boolean = false
)
internal data class Decision(val next: Step? = null, val index: Int = -1, val fill: Boolean = false, val status: String)

/** Finite, forward-only actions. No coordinates, arbitrary model actions, order submission or retries. */
internal object ShoppingFlow {
    private val protected = Regex("支付|付款|免密|立即购买|立即下单|提交订单|确认订单|确认下单|下单并|去下单|验证码|登录验证|安全验证|滑块|人脸识别|输入密码|身份验证|同意并|登录|登陆|注册|刷脸")
    private val checkout = Regex("提交订单|确认订单|收银台|立即支付|确认支付|去付款|支付订单|确认下单")
    private val unavailable = Regex("售罄|已抢光|已打烊|休息中|暂不配送|不在配送|预售|广告")
    private val restricted = Regex("下单|结算并|购买|充值|开通|同意|确认|授权|删除|领券|转账|清空")
    private val action = Regex("购物车|加购|结算|选好了|选规格|选择规格|提交|发送|取消|退款|收藏|关注")
    fun protectedAction(label: String) = protected.containsMatchIn(label) || restricted.containsMatchIn(label)
    fun actionLabel(label: String) = protectedAction(label) || action.containsMatchIn(label)

    fun decide(plan: ShoppingPlan, step: Step, views: List<Control>): Decision? {
        fun done(message: String) = Decision(status = message)
        plan.issue?.let { return done(it) }
        if (views.any { checkout.containsMatchIn(it.label) }) return done("看到订单或付款提示，已停止。请自行核对，Aster 未提交或付款。")
        if (views.any { protected.containsMatchIn(it.label) }) return done("遇到购买或验证页面，已交还操作。")
        val candidates = views.indices.filter { i ->
            val v = views[i]
            v.clickable && !v.editable && !protectedAction(v.label) && !unavailable.containsMatchIn(v.label)
        }
        fun find(vararg words: String) = candidates.singleOrNull { views[it].label in words }
        fun click(index: Int?, next: Stage, label: String) = index?.let { Decision(Step(next), it, status = label) }
        fun result(required: String, other: String = "") = candidates.filter {
            val label = views[it].label
            required.isNotBlank() && label.contains(required, true) && (label != plan.query || step.stage == Stage.Menu) &&
                !label.contains("搜索") && !actionLabel(label) && (other.isBlank() || label.contains(other, true))
        }.maxByOrNull { i ->
            val label = views[i].label
            plan.options.count { label.contains(it) } * 2 + if (label.contains("¥") || label.contains("月售")) 1 else 0
        }
        val action = when (step.stage) {
            Stage.Open, Stage.Search -> {
                if (views.count { it.editable } > 1) return null
                val field = views.indexOfFirst { it.editable }.takeIf { it >= 0 }
                if (field != null && ("搜索" in views[field].label || views[field].label.isBlank() && views.any { it.label == "搜索" })) {
                    Decision(Step(Stage.Submit), field, true, "填入搜索词")
                } else if (step.stage == Stage.Open && field == null) {
                    click(candidates.firstOrNull {
                        val s = views[it].label
                        s == "搜索" || s.startsWith("搜索商家") || s.startsWith("搜索商品") || s.startsWith("搜索店铺")
                    }, Stage.Search, "打开搜索框")
                } else null
            }
            Stage.Submit -> if (views.any { it.editable && it.label == plan.query })
                click(find("搜索", "搜一搜"), Stage.Results, "搜索 ${plan.query}") else null
            Stage.Results -> if (plan.isDrink) {
                val store = if (plan.brand.isNotBlank()) result(plan.brand)
                    else candidates.firstOrNull {
                        val s = views[it].label
                        !actionLabel(s) && (stores.any { brand -> s.contains(brand, true) } || "茶" in s) &&
                            ("店" in s || "月售" in s)
                    }
                click(store, Stage.Menu, "查看门店菜单")
            } else {
                click(result(plan.product, plan.brand), Stage.Product, "查看匹配的鞋款")
            }
            Stage.Menu -> click(result(plan.product), Stage.Product, "核对饮品")
            Stage.Product -> {
                if (!plan.isDrink) return done("已打开候选鞋款，请核对尺码和价格。")
                if (views.none { it.label.contains(plan.product) }) return null
                if (views.any { it.label == "去结算" }) return done("购物车已有商品，请先自行核对。")
                click(find("选规格", "选择规格"), Stage.Options, "查看可选规格")
                    ?: if (plan.options.isEmpty()) click(find("加入购物车"), Stage.Basket, "加入一份") else null
            }
            Stage.Options -> {
                if (views.none { it.label.contains(plan.product) }) return null
                if (views.any { it.label == "去结算" }) return done("购物车已有商品，请先自行核对。")
                if (step.option >= plan.options.size) {
                    click(find("加入购物车", "选好了"), Stage.Basket, "加入一份")
                } else {
                    val name = plan.options[step.option]
                    val index = find(name) ?: return null
                    if (views[index].selected) return decide(plan, step.copy(option = step.option + 1), views)
                    Decision(step.copy(option = step.option + 1), index, status = "选择$name")
                }
            }
            Stage.Basket -> click(find("去结算"), Stage.Review, "前往订单核对页")
            Stage.Review -> null
        }
        return action
    }
}
