package cn.aibandu

import android.app.*
import android.content.*
import android.media.*
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import cn.aibandu.ai.CancelToken
import cn.aibandu.data.Store
import cn.aibandu.speech.AliyunSpeech
import cn.aibandu.speech.SpeechContent
import cn.aibandu.speech.SpeechRates
import cn.aibandu.speech.SpeechSettings
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

data class SpeechState(val source:String="",val title:String="",val bookId:String="",val text:String="",val segment:String="",val offset:Int=0,val index:Int=0,val total:Int=0,val status:String="idle",val error:String="",val rate:Float=1f) {
    val active:Boolean get()=source.isNotBlank()
    val playing:Boolean get()=status=="playing" || status=="loading"
}

/** One process-wide speech session. All state and media operations belong to the main looper. */
class SpeechService:Service() {
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    private lateinit var session:MediaSession
    private lateinit var audio:AudioManager
    private lateinit var focus:AudioFocusRequest
    private val attributes=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private var document:SpeechContent?=null
    private var settings=SpeechSettings()
    private var generation=0
    private var token:CancelToken?=null
    private var player:MediaPlayer?=null
    private var prepared=false
    private var system:TextToSpeech?=null
    private var systemReady=false
    private var systemFailed=false
    private var systemGeneration=0
    private var utterance=""
    private var desiredPlay=false
    private var source=""
    private var title=""
    private var bookId=""
    private var index=0
    private var currentFile:File?=null
    private var nextFile:File?=null
    private var nextIndex=-1
    private var lastRequest:Request?=null
    private var savedPosition=""
    private val filePrefix=UUID.randomUUID().toString()
    private var synthesisWake:PowerManager.WakeLock?=null
    private val cache by lazy {File(cacheDir,"speech").apply{mkdirs()}}
    private val noisy=object:BroadcastReceiver(){override fun onReceive(context:Context,intent:Intent){pause()}}
    override fun onBind(intent:Intent?)=null
    override fun onCreate() {
        super.onCreate();instance=this
        cache.listFiles()?.forEach{it.delete()}
        audio=getSystemService(AudioManager::class.java)
        focus=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes).setWillPauseWhenDucked(true).setOnAudioFocusChangeListener({change->if(change<0)pause()},main).build()
        session=MediaSession(this,"伴读朗读").apply {
            setCallback(object:MediaSession.Callback(){
                override fun onPlay(){resume()};override fun onPause(){pause()};override fun onStop(){stopSpeech()}
                override fun onSkipToNext(){move(1)};override fun onSkipToPrevious(){move(-1)}
            },main)
        }
        if(Build.VERSION.SDK_INT>=33)registerReceiver(noisy,IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(noisy,IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL,"朗读播放",NotificationManager.IMPORTANCE_LOW))
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        // Foreground promptly, including a command delivered after the process was reclaimed.
        startForeground(NOTIFICATION,notification())
        val requested=pending
        if(intent?.action==START && requested!=null && requested.id==intent.getStringExtra("request")) {
            pending=null;begin(requested)
        } else if(intent?.action!=START)control(intent?.action.orEmpty())
        if(source.isBlank() && pending==null)stopSpeech()
        return START_NOT_STICKY
    }
    private fun begin(request:Request) {
        lastRequest=request
        invalidate();releasePlayer();nextFile?.delete();nextFile=null;nextIndex=-1
        systemGeneration++;system?.shutdown();system=null;systemReady=false;systemFailed=false
        utterance="";desiredPlay=true
        source=request.source;title=request.title;bookId=request.bookId;index=0;document=null
        settings=SpeechSettings.from(Store.get(this).config())
        val cfg=settings
        savedPosition=""
        if(bookId.isNotBlank())Store.get(this).update("config"){it.put("lastSpeechBook",bookId)}
        publish("loading")
        session.isActive=true
        val owner=generation
        worker.execute {
            try {
                cfg.validate()
                val doc=if(request.position!=null)SpeechContent.book(Store.get(this).read(request.bookId),request.position) else SpeechContent.answer(request.text)
                require(doc.size>0){"没有可朗读的文字"}
                main.post {if(owner==generation){document=doc;playChunk()}}
            } catch(e:Exception){main.post{if(owner==generation)failed(e)}}
        }
    }
    private fun invalidate(){generation++;token?.cancel();token=null}
    private fun playChunk() {
        val doc=document?:return
        if(index !in 0 until doc.size){complete();return}
        if(!desiredPlay){publish("paused");return}
        if(audio.requestAudioFocus(focus)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED){desiredPlay=false;publish("paused","暂时无法取得音频播放权限，请稍后继续");return}
        session.isActive=true
        if(settings.engine=="system"){playSystem();return}
        holdSynthesisWake()
        if(nextIndex==index && nextFile?.exists()==true) {
            val file=nextFile!!;nextFile=null;nextIndex=-1;prepare(file);return
        }
        publish("loading")
        val owner=generation;val at=index;val content=doc.chunk(index).text;val cfg=settings
        val cancel=CancelToken();token=cancel
        val file=File(cache,"$filePrefix-$owner-$at.mp3")
        worker.execute {
            try {
                AliyunSpeech.synthesize(cfg,content,file,cancel)
                main.post{if(owner==generation && at==index){token=null;prepare(file)}else file.delete()}
            } catch(e:Exception){file.delete();main.post{if(owner==generation && at==index){token=null;failed(e)}}}
        }
    }
    private fun prepare(file:File) {
        releasePlayer();holdSynthesisWake();currentFile=file
        val owner=generation;val at=index
        val p=MediaPlayer();player=p
        try {
            p.setAudioAttributes(attributes);p.setWakeMode(this,PowerManager.PARTIAL_WAKE_LOCK)
            p.setDataSource(file.absolutePath)
            p.setOnPreparedListener {
                if(owner!=generation || player!==p)return@setOnPreparedListener
                prepared=true
                releaseSynthesisWake()
                if(desiredPlay){p.start();publish("playing");prefetch()}else publish("paused")
            }
            p.setOnCompletionListener{if(owner==generation && at==index && player===p && desiredPlay)advance()}
            p.setOnErrorListener{_,_,_->if(owner==generation && player===p)failed(IllegalStateException("音频无法播放，可重试或更换音色"));true}
            p.prepareAsync()
        }catch(e:Exception){failed(e)}
    }
    private fun prefetch() {
        val doc=document?:return;val at=index+1
        if(settings.engine!="aliyun" || at>=doc.size || token!=null || nextIndex==at)return
        val owner=generation;val cfg=settings;val content=doc.chunk(at).text
        val cancel=CancelToken();token=cancel
        val file=File(cache,"$filePrefix-$owner-$at.mp3")
        worker.execute {
            try {
                AliyunSpeech.synthesize(cfg,content,file,cancel)
                main.post{if(owner==generation && index+1==at){token=null;nextFile?.delete();nextFile=file;nextIndex=at}else file.delete()}
            }catch(_:Exception){file.delete();main.post{if(owner==generation)token=null}}
        }
    }
    private fun playSystem() {
        if(systemFailed){failed(IllegalStateException("系统语音引擎不可用，请安装支持中文的 TTS 引擎或切换阿里云"));return}
        if(system==null) {
            publish("loading")
            val initOwner=++systemGeneration
            system=TextToSpeech(applicationContext){status->main.post {
                if(instance!==this || source.isBlank() || initOwner!=systemGeneration)return@post
                systemReady=status==TextToSpeech.SUCCESS
                if(systemReady) {
                    val language=system?.setLanguage(Locale.SIMPLIFIED_CHINESE)?:TextToSpeech.LANG_NOT_SUPPORTED
                    systemReady=language!=TextToSpeech.LANG_MISSING_DATA && language!=TextToSpeech.LANG_NOT_SUPPORTED
                }
                systemFailed=!systemReady
                if(desiredPlay)playChunk()
            }}.apply {
                setAudioAttributes(attributes)
                setOnUtteranceProgressListener(object:UtteranceProgressListener(){
                    override fun onStart(id:String){main.post{if(instance===this@SpeechService && id==utterance && desiredPlay)publish("playing")}}
                    override fun onDone(id:String){main.post{if(instance===this@SpeechService && id==utterance && desiredPlay)advance()}}
                    @Deprecated("Platform callback") override fun onError(id:String){main.post{if(instance===this@SpeechService && id==utterance)failed(IllegalStateException("系统朗读失败，请检查引擎和中文语音包"))}}
                })
            }
            return
        }
        if(!systemReady){publish("loading");return}
        utterance="$generation:$index:${UUID.randomUUID()}"
        system?.setSpeechRate(settings.rate)
        publish("loading")
        if(system?.speak(document!!.chunk(index).text,TextToSpeech.QUEUE_FLUSH,null,utterance)==TextToSpeech.ERROR)failed(IllegalStateException("系统语音引擎无法开始朗读"))
    }
    private fun advance() {
        // A prefetch still in flight is cancelled before the next foreground request.
        invalidate();releasePlayer();utterance="";index++
        if(index>=(document?.size?:0)){complete();return}
        playChunk()
    }
    private fun move(delta:Int) {
        val doc=document?:return
        invalidate();releasePlayer();utterance="";system?.stop()
        nextFile?.delete();nextFile=null;nextIndex=-1
        index=(index+delta).coerceIn(0,doc.size-1);desiredPlay=true;playChunk()
    }
    private fun pause() {
        if(source.isBlank())return
        desiredPlay=false
        releaseSynthesisWake()
        if(prepared && player?.isPlaying==true)player?.pause()
        utterance="";system?.stop();audio.abandonAudioFocusRequest(focus);publish("paused")
    }
    private fun resume() {
        if(source.isBlank())return
        startForeground(NOTIFICATION,notification())
        if(state.status=="complete")index=0
        if(state.status=="error") {
            settings=SpeechSettings.from(Store.get(this).config())
            systemGeneration++;system?.shutdown();system=null;systemReady=false;systemFailed=false
            if(document==null){lastRequest?.let{begin(it)};return}
            invalidate();releasePlayer();nextFile?.delete();nextFile=null;nextIndex=-1
        }
        desiredPlay=true
        if(audio.requestAudioFocus(focus)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED){desiredPlay=false;publish("paused","暂时无法取得音频播放权限，请稍后继续");return}
        if(settings.engine=="aliyun" && !prepared)holdSynthesisWake()
        if(player!=null && state.status=="paused") {
            // Calling start in Preparing is undefined on Android. Only onPrepared may start it.
            if(prepared){player!!.start();publish("playing");prefetch()}else publish("loading")
        } else if(token!=null && state.status=="paused")publish("loading") else playChunk()
    }
    private fun failed(e:Exception) {
        releaseSynthesisWake()
        desiredPlay=false;invalidate();releasePlayer();utterance="";system?.stop();audio.abandonAudioFocusRequest(focus)
        // Keep user-facing errors free of exception URLs, response bodies and credentials.
        val hint=when(e){is java.net.UnknownHostException->"无法连接语音服务，请检查网络和业务空间";is java.net.SocketTimeoutException->"语音请求超时，点击继续重试";is IllegalArgumentException,is IllegalStateException->e.message.orEmpty();else->"语音播放未完成，请检查网络或 TTS 配置后重试"}
        publish("error",hint)
    }
    private fun complete(){desiredPlay=false;releaseSynthesisWake();invalidate();releasePlayer();nextFile?.delete();nextFile=null;nextIndex=-1;audio.abandonAudioFocusRequest(focus);publish("complete");stopForeground(STOP_FOREGROUND_DETACH);session.isActive=false}
    private fun holdSynthesisWake(){
        if(!desiredPlay)return
        val lock=synthesisWake?:getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"cn.aibandu:synthesis").apply{setReferenceCounted(false)}.also{synthesisWake=it}
        lock.acquire(65000)
    }
    private fun releaseSynthesisWake(){synthesisWake?.let{if(it.isHeld)it.release()}}
    private fun releasePlayer(){releaseSynthesisWake();prepared=false;player?.setOnCompletionListener(null);player?.setOnErrorListener(null);player?.release();player=null;currentFile?.delete();currentFile=null}
    /** A live rate change must not mix old-rate audio with new-rate synthesis. */
    private fun applyRate(value:Float) {
        persistRate(this,value)
        if(settings.rate==value)return
        settings=settings.copy(rate=value)
        if(source.isBlank())return
        val wasPlaying=state.playing
        invalidate();releasePlayer();nextFile?.delete();nextFile=null;nextIndex=-1;utterance="";system?.stop()
        if(wasPlaying){desiredPlay=true;playChunk()}else publish(state.status,state.error)
    }
    private fun control(action:String){when(action){PLAY->resume();PAUSE->pause();NEXT->move(1);PREVIOUS->move(-1);STOP->{pending=null;stopSpeech()}}}
    // MediaSession notifications are exempt from POST_NOTIFICATIONS (Android 13+).
    @android.annotation.SuppressLint("NotificationPermission")
    private fun publish(status:String,error:String="") {
        val doc=document;val chunk=if(doc!=null && doc.size>0)doc.chunk(index.coerceIn(0,doc.size-1))else null
        if(bookId.isNotBlank() && chunk!=null) {
            val key=bookId+":"+chunk.segment+":"+chunk.offset
            if(key!=savedPosition) {
                val store=Store.get(this)
                if(store.read(bookId).has("id"))store.update(bookId){it.put("speechPosition",JSONObject().put("segment",chunk.segment).put("offset",chunk.offset))}
                savedPosition=key
            }
        }
        state=SpeechState(source,title,bookId,chunk?.text.orEmpty(),chunk?.segment.orEmpty(),chunk?.offset?:0,index,doc?.size?:0,status,error,settings.rate)
        session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,title).putString(MediaMetadata.METADATA_KEY_ARTIST,if(settings.engine=="system")"伴读 · 系统朗读" else "伴读 · 阿里云朗读").build())
        val code=when(status){"playing"->PlaybackState.STATE_PLAYING;"loading"->PlaybackState.STATE_BUFFERING;"complete"->PlaybackState.STATE_STOPPED;"error"->PlaybackState.STATE_ERROR;else->PlaybackState.STATE_PAUSED}
        session.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS).setState(code,PlaybackState.PLAYBACK_POSITION_UNKNOWN,1f).build())
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION,notification())
        observers.toList().forEach{it(state)}
    }
    private fun notification():Notification {
        fun action(label:String,command:String,icon:Int)=Notification.Action.Builder(icon,label,PendingIntent.getService(this,command.hashCode(),Intent(this,SpeechService::class.java).setAction(command),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()
        val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java).putExtra("speech",true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle(title.ifBlank{"伴读朗读"}).setContentText(when(state.status){"error"->state.error;"loading"->"正在准备语音…";"paused"->"已暂停";"complete"->"朗读完成";else->state.text.take(60)})
            .setContentIntent(open).setVisibility(Notification.VISIBILITY_PUBLIC).setOnlyAlertOnce(true).setOngoing(state.playing)
            .addAction(action("上一段",PREVIOUS,android.R.drawable.ic_media_previous))
            .addAction(action(if(state.playing)"暂停" else "继续",if(state.playing)PAUSE else PLAY,if(state.playing)android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play))
            .addAction(action("下一段",NEXT,android.R.drawable.ic_media_next)).addAction(action("停止",STOP,android.R.drawable.ic_menu_close_clear_cancel))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0,1,2)).build()
    }
    private fun stopSpeech() {
        releaseSynthesisWake()
        desiredPlay=false;invalidate();releasePlayer();utterance="";system?.stop();nextFile?.delete();nextFile=null;nextIndex=-1
        document=null;lastRequest=null;source="";title="";bookId="";state=SpeechState();observers.toList().forEach{it(state)}
        session.isActive=false;audio.abandonAudioFocusRequest(focus);stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()
    }
    override fun onDestroy() {
        desiredPlay=false;utterance="";systemGeneration++
        releaseSynthesisWake()
        invalidate();releasePlayer();system?.shutdown();system=null;session.release();audio.abandonAudioFocusRequest(focus)
        unregisterReceiver(noisy);worker.shutdownNow();cache.listFiles()?.forEach{it.delete()}
        if(instance===this){instance=null;state=SpeechState();observers.toList().forEach{it(state)}}
        super.onDestroy()
    }
    companion object {
        private const val CHANNEL="speech"
        private const val NOTIFICATION=310
        private const val START="cn.aibandu.speech.START"
        const val PLAY="cn.aibandu.speech.PLAY";const val PAUSE="cn.aibandu.speech.PAUSE";const val NEXT="cn.aibandu.speech.NEXT";const val PREVIOUS="cn.aibandu.speech.PREVIOUS";const val STOP="cn.aibandu.speech.STOP"
        private data class Request(val id:String,val source:String,val title:String,val bookId:String,val position:JSONObject?,val text:String="")
        @Volatile private var pending:Request?=null
        private var instance:SpeechService?=null
        var state=SpeechState();private set
        private val observers=mutableSetOf<(SpeechState)->Unit>()
        fun observe(listener:(SpeechState)->Unit){observers.add(listener);listener(state)}
        fun removeObserver(listener:(SpeechState)->Unit){observers.remove(listener)}
        fun command(context:Context,action:String){instance?.let{service->
            if(Looper.myLooper()==Looper.getMainLooper())service.control(action)
            else service.main.post{if(instance===service)service.control(action)}
        };if(action==STOP)pending=null}
        /** Persist the rate even with no running service, then apply it to the live session. */
        fun setRate(context:Context,rate:Float) {
            val value=SpeechRates.clamp(rate)
            val service=instance
            if(service==null){persistRate(context,value);return}
            if(Looper.myLooper()==Looper.getMainLooper())service.applyRate(value)
            else service.main.post{if(instance===service)service.applyRate(value)}
        }
        private fun persistRate(context:Context,value:Float) {
            Store.get(context).update("config"){cfg->cfg.put("tts",SpeechSettings.from(cfg).copy(rate=value).toJson())}
        }
        private fun start(context:Context,request:Request){
            pending=request
            try{context.startForegroundService(Intent(context,SpeechService::class.java).setAction(START).putExtra("request",request.id))}
            catch(e:Exception){if(pending?.id==request.id)pending=null;throw e}
        }
        fun startBook(context:Context,id:String,title:String,position:JSONObject)=start(context,Request(UUID.randomUUID().toString(),"book:$id",title,id,JSONObject(position.toString())))
        fun startAnswer(context:Context,key:String,title:String,text:String)=start(context,Request(UUID.randomUUID().toString(),key,title,"",null,text))
    }
}
