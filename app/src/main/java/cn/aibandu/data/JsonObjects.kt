package cn.aibandu.data

import org.json.JSONArray
import org.json.JSONObject

fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
fun Iterable<JSONObject>.json(): JSONArray = JSONArray().also { a -> forEach { a.put(it) } }
fun obj(vararg fields: Pair<String, Any?>): JSONObject = JSONObject().also { o -> fields.forEach { (k,v) -> o.put(k,v) } }
