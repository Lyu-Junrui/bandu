package cn.aibandu

import org.json.JSONObject
import java.math.BigInteger

/** Conservative estimate, not a provider-specific tokenizer. No fixed configuration ceiling. */
object TokenBudget {
    fun parse(text: String): BigInteger {
        require(text.matches(Regex("[0-9]+"))) { "上下文预算必须为正整数" }
        return BigInteger(text).also { require(it >= BigInteger.valueOf(8192)) { "上下文预算至少为8192，不设固定上限" } }
    }
    fun value(config: JSONObject): BigInteger = parse(config.optString("budget","16000"))
    fun estimate(text: String): Long {
        var ascii=0L;var other=0L;var i=0
        while(i<text.length) {
            val cp=text.codePointAt(i)
            if(cp<128)ascii++ else if(cp in 0x3400..0x9fff)other++ else other+=when {cp<0x800->2;cp<0x10000->3;else->4}
            i+=Character.charCount(cp)
        }
        return other+(ascii+2)/3
    }
    fun fits(config: JSONObject,system: String,user: String):Boolean {
        val used=BigInteger.valueOf(estimate(system)+estimate(user)+ProviderSettings.outputTokens(config)+64L)
        return used<=value(config)
    }
    fun requireFits(config: JSONObject,system: String,user: String) {
        require(fits(config,system,user)) { "请求超出估算上下文预算，请增大上下文预算；未截断正文" }
    }
    // Bounds working indices to JVM string capacity, never changes the saved context value.
    fun charCapacity(config: JSONObject): Int = value(config).min(BigInteger.valueOf((Int.MAX_VALUE/8).toLong())).toInt()
}
