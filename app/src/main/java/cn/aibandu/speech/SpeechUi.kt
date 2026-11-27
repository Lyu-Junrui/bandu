package cn.aibandu.speech

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import cn.aibandu.R
import cn.aibandu.SpeechService
import cn.aibandu.data.KeyVault
import cn.aibandu.data.Store
import cn.aibandu.reader.ReadingColors
import cn.aibandu.ui.Action
import cn.aibandu.ui.AppSheet
import cn.aibandu.ui.SettingsPageDialog
import cn.aibandu.ui.UiKit
import org.json.JSONObject
import android.text.InputType
import android.widget.*

/** Speech sheets share the app's surfaces, accessibility sizing and reader colors. */
class SpeechUi(private val activity:Activity,private val store:Store,private val colors:()->ReadingColors?,private val locate:(String,String,Int)->Unit) {
    private val ui=UiKit(activity)
    private var dialog:AlertDialog?=null
    private fun sheet(title:String,subtitle:String?=null)=AppSheet(activity,title,subtitle,colors())
    private fun button(sheet:AppSheet,label:String,kind:Action=Action.TEXT,action:()->Unit):Button = ui.button(label,kind,action=action).apply {
        if(kind!=Action.PRIMARY){
            setTextColor(android.content.res.ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf(sheet.muted,sheet.ink)))
            background=ui.controlBackground(if(kind==Action.TONAL)sheet.tint else Color.TRANSPARENT,16)
        }
    }
    private fun toast(text:String){Toast.makeText(activity,text,Toast.LENGTH_LONG).show()}
    fun close() {
        dialog?.dismiss();dialog=null
    }
    private fun start(action:()->Unit) {
        val cfg=SpeechSettings.from(store.config())
        if(runCatching{cfg.validate()}.isFailure || (cfg.engine=="aliyun" && cfg.encryptedKey.isBlank())){settings{start(action)};return}
        try{action()}catch(_:Exception){toast("无法开始朗读，请检查 TTS 配置")}
    }
    fun book(id:String,title:String,position:org.json.JSONObject) {
        start{
            SpeechService.startBook(activity,id,title,position)
        }
    }
    fun answer(key:String,title:String,text:String) {
        if(SpeechService.state.active && SpeechService.state.source==key){if(SpeechService.state.status in setOf("paused","complete","error"))SpeechService.command(activity,SpeechService.PLAY);return}
        start{SpeechService.startAnswer(activity,key,title,text)}
    }
    fun locateCurrent(){val state=SpeechService.state;if(state.bookId.isNotBlank() && state.segment.isNotBlank())locate(state.bookId,state.segment,state.offset)}
    fun resumeBook(id:String,position:JSONObject?=null,onResumed:((String,Int)->Unit)?=null) {
        val book=store.read(id)
        if(!book.has("id")){toast("请先选择一本书");return}
        val state=SpeechService.state
        if(state.active && state.bookId==id && position==null) {
            if(!state.playing)SpeechService.command(activity,SpeechService.PLAY)
            if(state.segment.isNotBlank())onResumed?.invoke(state.segment,state.offset)
            return
        }
        val from=position ?: book.optJSONObject("speechPosition") ?: book.optJSONObject("position") ?: JSONObject()
        start {
            SpeechService.startBook(activity,id,book.optString("title"),from)
            onResumed?.invoke(from.optString("segment","s0"),from.optInt("offset"))
        }
    }
    fun resume() {
        val state=SpeechService.state
        if(state.active) {
            if(!state.playing)SpeechService.command(activity,SpeechService.PLAY)
            return
        }
        val id=store.config().optString("lastSpeechBook")
        if(id.isBlank()){toast("请先在阅读页点击听");return}
        resumeBook(id)
    }
    fun fromSentence(id:String,selected:JSONObject) {
        val piece=selected.optJSONArray("pieces")?.optJSONObject(0)?:return
        val position=JSONObject().put("segment",piece.getString("id")).put("offset",piece.getInt("start"))
        resumeBook(id,SpeechContent.sentencePosition(store.read(id),position))
    }

    fun settings(onSaved:(()->Unit)?=null):AlertDialog=settings(false,onSaved)

    fun settings(asPage:Boolean,onSaved:(()->Unit)?=null):AlertDialog {
        close()
        val old=SpeechSettings.from(store.config())
        val s=if(asPage)null else sheet("语音设置")
        val page=if(asPage)SettingsPageDialog(activity,"语音朗读 · TTS") else null
        val content=page?.content?:s!!.content
        val ink=if(asPage)UiKit.SETTINGS_INK else s!!.ink
        val engineGroup=if(asPage)ui.settingsFormGroup(content) else content
        val engines=RadioGroup(activity).apply{orientation=RadioGroup.VERTICAL}
        val aliyun=RadioButton(activity).apply{text="阿里云 CosyVoice（默认）";id=View.generateViewId();setTextColor(ink);minHeight=ui.dp(48);if(asPage)textSize=17f*ui.settingsScale}
        val system=RadioButton(activity).apply{text="系统 TTS";id=View.generateViewId();setTextColor(ink);minHeight=ui.dp(48);if(asPage)textSize=17f*ui.settingsScale}
        engines.addView(aliyun);engines.addView(system);engines.check(if(old.engine=="system")system.id else aliyun.id);engineGroup.addView(engines)
        val cloud=if(asPage)ui.settingsFormGroup(content) else LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL;content.addView(this)}
        fun field(parent:LinearLayout,label:String,value:String,hint:String="",password:Boolean=false):EditText {
            if(asPage)return ui.settingsField(parent,label,value,hint,password)
            parent.addView(ui.text(label,13f,ink,true).apply{setPadding(0,ui.dp(10),0,ui.dp(5))})
            return ui.input(EditText(activity)).apply{setText(value);this.hint=hint;contentDescription=label;background=ui.surface(s!!.tint,14);setTextColor(ink);setHintTextColor(s.muted);inputType=InputType.TYPE_CLASS_TEXT or if(password)InputType.TYPE_TEXT_VARIATION_PASSWORD else 0;isSingleLine=true;parent.addView(this)}
        }
        val workspace=field(cloud,"百炼业务空间 ID",old.workspace,"北京地域业务空间 ID")
        val key=field(cloud,"TTS API Key","",if(old.encryptedKey.isBlank())"对应地域的 API Key" else "已保存，留空保持",true)
        val model=field(cloud,"语音模型",old.model)
        val voice=field(cloud,"音色 ID",old.voice,"默认 longanyang；需与模型匹配")
        val url=field(cloud,"自定义 HTTPS 接口（可选）",old.customUrl,"留空使用北京业务空间地址")
        var clearKey=false
        fun clear(){clearKey=true;key.setText("");key.hint="保存后清除";toast("保存后清除 TTS 密钥")}
        if(asPage)ui.settingsAction(cloud,"清除已保存的 TTS 密钥",Action.DANGER){clear()}
        else cloud.addView(button(s!!,"清除已保存的 TTS 密钥"){clear()})
        fun visibility(){cloud.visibility=if(aliyun.isChecked)android.view.View.VISIBLE else android.view.View.GONE}
        engines.setOnCheckedChangeListener{_,_->visibility()};visibility()
        val speedGroup=if(asPage)ui.settingsFormGroup(content) else content
        val speed=if(asPage)ui.settingsLabel(speedGroup,"") else ui.text("",14f,ink,true).also{speedGroup.addView(it)}
        val rate=SeekBar(activity).apply{max=SpeechRates.MAX_PROGRESS;progress=SpeechRates.progressOf(old.rate);contentDescription="朗读语速";minimumHeight=ui.dp(48)}
        fun showRate(){speed.text="语速 · ${SpeechRates.label(SpeechRates.fromProgress(rate.progress))}"};showRate()
        rate.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{override fun onProgressChanged(s:SeekBar?,p:Int,u:Boolean){showRate()};override fun onStartTrackingTouch(s:SeekBar?){};override fun onStopTrackingTouch(s:SeekBar?){} });speedGroup.addView(rate)
        val error=ui.text("",13f,UiKit.RED).apply{accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE;visibility=View.GONE};content.addView(error)
        fun save():Boolean=try {
            val cfg=SpeechSettings(if(system.isChecked)"system" else "aliyun",workspace.text.toString().trim(),url.text.toString().trim(),model.text.toString().trim(),voice.text.toString().trim(),SpeechRates.fromProgress(rate.progress),
                if(key.text.isNotBlank())KeyVault.encrypt(key.text.toString().trim()) else if(clearKey)"" else old.encryptedKey)
            cfg.validate()
            store.update("config"){it.put("tts",cfg.toJson())}
            SpeechService.command(activity,SpeechService.STOP)
            true
        }catch(e:Exception){
            error.visibility=View.VISIBLE
            error.text=if(e is IllegalArgumentException)e.message else "语音设置无法保存，请重试"
            error.post{error.requestRectangleOnScreen(android.graphics.Rect(0,0,error.width,error.height))}
            false
        }
        fun preview(){if(save()){close();start{SpeechService.startAnswer(activity,"preview","语音试听","伴读，让每一次阅读，都有回声。")}}}
        fun saveAndClose(){if(save()){close();toast("语音设置已保存");onSaved?.invoke()}}
        if(page!=null) {
            val previewGroup=ui.settingsGroup(content)
            ui.settingsAction(previewGroup,"保存并试听"){preview()}
            page.action("保存",true){saveAndClose()}
            return page.show().also{dialog=it}
        }
        s!!.content.addView(button(s,"保存并试听",Action.TONAL){preview()})
        s.action("取消").action("保存",true,dismissOnClick=false){saveAndClose()}
        return s.show().also{dialog=it}
    }
}
