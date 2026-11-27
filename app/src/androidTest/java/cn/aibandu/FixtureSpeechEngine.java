package cn.aibandu;

import android.media.AudioFormat;
import android.speech.tts.*;

/** Test APK runs in its own engine process, so this fixture uses only framework Java classes. */
public class FixtureSpeechEngine extends TextToSpeechService {
    private volatile boolean stopped;
    @Override public android.os.IBinder onBind(android.content.Intent intent){android.os.SystemClock.sleep(500);return super.onBind(intent);}
    @Override protected int onIsLanguageAvailable(String lang,String country,String variant){return TextToSpeech.LANG_COUNTRY_AVAILABLE;}
    @Override protected String[] onGetLanguage(){return new String[]{"zho","CHN",""};}
    @Override protected int onLoadLanguage(String lang,String country,String variant){return TextToSpeech.LANG_COUNTRY_AVAILABLE;}
    @Override protected void onStop(){stopped=true;}
    @Override protected void onSynthesizeText(SynthesisRequest request,SynthesisCallback callback){
        stopped=false;callback.start(16000,AudioFormat.ENCODING_PCM_16BIT,1);
        byte[] data=new byte[Math.min(callback.getMaxBufferSize(),4096)];
        int remaining=16000*2*3;
        while(remaining>0 && !stopped){int n=Math.min(remaining,data.length);if(callback.audioAvailable(data,0,n)!=TextToSpeech.SUCCESS)return;remaining-=n;}
        if(!stopped)callback.done();
    }
}
