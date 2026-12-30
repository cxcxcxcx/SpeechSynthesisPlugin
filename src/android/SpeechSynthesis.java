package org.apache.cordova.speech;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.ArrayList;
import java.util.AbstractList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import android.os.Build;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.TextToSpeech.OnInitListener;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.util.Log;

import org.apache.cordova.CallbackContext;
import org.apache.cordova.CordovaPlugin;
import org.apache.cordova.PluginResult;

public class SpeechSynthesis extends CordovaPlugin implements OnInitListener {

    private static final String LOG_TAG = "TTS";
    private static final int STOPPED = 0;
    private static final int INITIALIZING = 1;
    private static final int STARTED = 2;
    private TextToSpeech mTts = null;
    private int state = STOPPED;
    private CallbackContext startupCallbackContext;
    /**
     * Each speak() keeps its own callback, keyed by utterance id (= its callback id).
     * Events used to go to whichever plugin call came last, so after any cancel / pause /
     * overlapping speak an utterance's "end" reached a different utterance and the real one
     * never ended (the JS watchdog then reported local_stuck).
     */
    private final Map<String, CallbackContext> pending = new ConcurrentHashMap<String, CallbackContext>();

    private Set<Voice> voiceList = null;

    //private String startupCallbackId = "";

    @Override
    public boolean execute(String action, JSONArray args, CallbackContext callbackContext) {
        PluginResult.Status status = PluginResult.Status.OK;
        String result = "";

        try {
            if (action.equals("speak")) {
                JSONObject utterance = args.getJSONObject(0);
                String text = utterance.getString("text");

                String lang = utterance.optString("lang", "en");
                mTts.setLanguage(new Locale(lang));

                String voiceCode = utterance.optString("voiceURI", null);
                if (voiceCode == null) {
                    JSONObject voice = utterance.optJSONObject("voice");
                    if (voice != null) {
                        voiceCode = voice.optString("voiceURI", null);
                    }
                }
                if (voiceCode != null && this.voiceList != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    for (Voice v : this.voiceList) {
                        if (voiceCode.equals(v.getName())) {
                            mTts.setVoice(v);
                            //text+=" yay! found the voice!";
                        }
                    }
                }

                float pitch = (float)utterance.optDouble("pitch", 1.0);
                mTts.setPitch(pitch);

                float volume = (float)utterance.optDouble("volume", 0.5);
                // how to set volume

                float rate = (float)utterance.optDouble("rate", 1.0);
                mTts.setSpeechRate(rate);

                if (isReady()) {
                    // "start" comes from UtteranceProgressListener.onStart, when audio really begins.
                    String utteranceId = callbackContext.getCallbackId();
                    pending.put(utteranceId, callbackContext);
                    PluginResult pr = new PluginResult(PluginResult.Status.NO_RESULT);
                    pr.setKeepCallback(true);
                    callbackContext.sendPluginResult(pr);
                    // ERROR here (engine died, text too long …) produces no listener callback at all.
                    if (mTts.speak(text, TextToSpeech.QUEUE_ADD, null, utteranceId) != TextToSpeech.SUCCESS) {
                        pending.remove(utteranceId);
                        fireErrorEvent(callbackContext, "synthesis-failed");
                    }
                } else {
                    fireErrorEvent(callbackContext, "synthesis-unavailable");
                }
            } else if (action.equals("cancel")) {
                if (isReady()) {
                    HashMap<String, String> map = null;
                    map = new HashMap<String, String>();
                    //map.put(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, callbackId);
                    mTts.speak("", TextToSpeech.QUEUE_FLUSH, map);
                    endAllPending();
                    fireEndEvent(callbackContext);
                } else {
                    fireErrorEvent(callbackContext, "synthesis-unavailable");
                }
            } else if (action.equals("pause")) {
                Log.d(LOG_TAG, "Not implemented yet");
            } else if (action.equals("resume")) {
                Log.d(LOG_TAG, "Not implemented yet");
            } else if (action.equals("stop")) {
                if (isReady()) {
                    mTts.stop();
                    endAllPending();
                    callbackContext.sendPluginResult(new PluginResult(status, result));
                } else {
                    fireErrorEvent(callbackContext, "synthesis-unavailable");
                }
            } else if (action.equals("silence")) {
                if (isReady()) {
                    String utteranceId = callbackContext.getCallbackId();
                    pending.put(utteranceId, callbackContext);
                    PluginResult pr = new PluginResult(PluginResult.Status.NO_RESULT);
                    pr.setKeepCallback(true);
                    callbackContext.sendPluginResult(pr);
                    if (mTts.playSilentUtterance(args.getLong(0), TextToSpeech.QUEUE_ADD, utteranceId) != TextToSpeech.SUCCESS) {
                        pending.remove(utteranceId);
                        fireErrorEvent(callbackContext, "synthesis-failed");
                    }
                } else {
                    fireErrorEvent(callbackContext, "synthesis-unavailable");
                }
            } else if (action.equals("startup")) {
                this.startupCallbackContext = callbackContext;
                if (mTts == null) {
                    state = SpeechSynthesis.INITIALIZING;
                    mTts = new TextToSpeech(cordova.getActivity().getApplicationContext(), this);
                }else{
            		getVoices(callbackContext);
                }
                PluginResult pluginResult = new PluginResult(status, SpeechSynthesis.INITIALIZING);
                pluginResult.setKeepCallback(true);
                startupCallbackContext.sendPluginResult(pluginResult);
            }



            else if (action.equals("shutdown")) {
                if (mTts != null) {
                    mTts.shutdown();
                }
                callbackContext.sendPluginResult(new PluginResult(status, result));
            }
            else if (action.equals("isLanguageAvailable")) {
                if (mTts != null) {
                    Locale loc = new Locale(args.getString(0));
                    int available = mTts.isLanguageAvailable(loc);
                    result = (available < 0) ? "false" : "true";
                    callbackContext.sendPluginResult(new PluginResult(status, result));
                }
            }
            return true;
        } catch (JSONException e) {
          Log.e(LOG_TAG, "Something is wrong", e);
            callbackContext.sendPluginResult(new PluginResult(PluginResult.Status.JSON_EXCEPTION));
        }
        return false;
    }

    private void getVoices(CallbackContext callbackContext) {
        JSONArray voices = new JSONArray();
        JSONObject voice;
        //List<TextToSpeech.EngineInfo> engines = mTts.getEngines();

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
            // getVoices() returns null when the engine has no voice list or the call fails
            // (seen on a ZTE Z2472, Android 15, right after a successful onInit). This runs on
            // the main thread from onInit, so an NPE here crashed the app; report no voices instead.
            Set<Voice> engineVoices = mTts.getVoices();
            this.voiceList = engineVoices;
            // The voice the engine reads with when none is set (its default for the default language).
            Voice engineDefault = null;
            try {
                engineDefault = mTts.getDefaultVoice();
            } catch (RuntimeException e) {
                // some engines throw here; then no voice is marked default
            }
            for (Voice v : engineVoices == null ? new HashSet<Voice>() : engineVoices) {
                Locale locale = v == null ? null : v.getLocale();
                if (locale == null) {
                    continue;
                }
                voice = new JSONObject();
                try {
                    voice.put("voiceURI", v.getName());
                    // voice.put("name", locale.getDisplayLanguage(locale) + " " + locale.getDisplayCountry(locale));
                    voice.put("name", v.getName());
                    //voice.put("features", v.getFeatures());
                    //voice.put("displayName", locale.getDisplayLanguage(locale) + " " + locale.getDisplayCountry(locale));
                    voice.put("lang", locale.getLanguage()+"-"+locale.getCountry());
                    voice.put("localService", !v.isNetworkConnectionRequired());
                    voice.put("quality", v.getQuality());
                    voice.put("default", engineDefault != null && v.getName().equals(engineDefault.getName()));
                    // Google TTS lists voices whose data is not downloaded (feature "notInstalled"): a
                    // -local voice then can't speak until the engine downloads it.
                    Set<String> features = v.getFeatures();
                    voice.put("notInstalled", features != null
                        && features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED));
                } catch (JSONException e) {
                    // should never happen
                }
                voices.put(voice);
            }
        }else{
            //Iterator<Locale> list = voiceList.iterator();
            Locale[] list = Locale.getAvailableLocales();
            Locale locale;
            //while (list.hasNext()) {
            //    locale = list.next();
            for (int i = 0; i < list.length; i++) {
                locale = list[i];
                voice = new JSONObject();
                if (mTts.isLanguageAvailable(locale) > 0) {     // ie LANG_COUNTRY_AVAILABLE or LANG_COUNTRY_VAR_AVAILABLE
                    try {
                        voice.put("voiceURI", locale.getLanguage()+"-"+locale.getCountry());
                        voice.put("name", locale.getDisplayLanguage(locale) + " " + locale.getDisplayCountry(locale));
                        voice.put("lang", locale.getLanguage()+"-"+locale.getCountry());
                        voice.put("localService", true);
                        voice.put("default", false);
                    } catch (JSONException e) {
                        // should never happen
                    }
                    voices.put(voice);
                }
            }
        }
        PluginResult result = new PluginResult(PluginResult.Status.OK, voices);
        result.setKeepCallback(false);
        startupCallbackContext.sendPluginResult(result);
    }

    /** Flushed utterances: end them now instead of waiting for onStop, which arrives on another thread. */
    private void endAllPending() {
        for (String id : new ArrayList<String>(pending.keySet())) {
            CallbackContext ctx = pending.remove(id);
            if (ctx != null) {
                fireEndEvent(ctx);
            }
        }
    }

    private void fireStartEvent(CallbackContext callbackContext) {
        JSONObject event = new JSONObject();
        try {
            event.put("type","start");
            event.put("charIndex",0);
            event.put("elapsedTime",0);
            event.put("name","");
        } catch (JSONException e) {
            // this will never happen
        }
        PluginResult pr = new PluginResult(PluginResult.Status.OK, event);
        pr.setKeepCallback(true);
        callbackContext.sendPluginResult(pr);
    }

    private void fireEndEvent(CallbackContext callbackContext) {
        JSONObject event = new JSONObject();
        try {
            event.put("type","end");
        } catch (JSONException e) {
            // this will never happen
        }
        PluginResult pr = new PluginResult(PluginResult.Status.OK, event);
        pr.setKeepCallback(false);
        callbackContext.sendPluginResult(pr);
    }

    /** @param code a SpeechSynthesisErrorEvent.error value, so JS can tell failures apart. */
    private void fireErrorEvent(CallbackContext callbackContext, String code) {
        JSONObject error = new JSONObject();
        try {
            error.put("type","error");
            error.put("error",code);
            error.put("charIndex",0);
            error.put("elapsedTime",0);
            error.put("name","");
        } catch (JSONException e) {
            // this will never happen
        }
        callbackContext.sendPluginResult(new PluginResult(PluginResult.Status.ERROR, error));
    }

    /** Map TextToSpeech.ERROR_* to the Web Speech error names. */
    private static String errorName(int errorCode) {
        switch (errorCode) {
            case TextToSpeech.ERROR_SERVICE: return "synthesis-unavailable";
            case TextToSpeech.ERROR_OUTPUT: return "audio-hardware";
            case TextToSpeech.ERROR_NETWORK:
            case TextToSpeech.ERROR_NETWORK_TIMEOUT: return "network";
            case TextToSpeech.ERROR_INVALID_REQUEST: return "invalid-argument";
            case TextToSpeech.ERROR_NOT_INSTALLED_YET: return "voice-unavailable";
            default: return "synthesis-failed";
        }
    }

    /**
     * Is the TTS service ready to play yet?
     *
     * @return
     */
    private boolean isReady() {
        return (state == SpeechSynthesis.STARTED) ? true : false;
    }

    /**
     * Called when the TTS service is initialized.
     *
     * @param status
     */
    public void onInit(int status) {
        if (mTts != null && status == TextToSpeech.SUCCESS) {
            state = SpeechSynthesis.STARTED;
            mTts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override
                public void onStart(String utteranceId) {
                    CallbackContext ctx = utteranceId == null ? null : pending.get(utteranceId);
                    if (ctx != null) {
                        fireStartEvent(ctx);
                    }
                }

                @Override
                public void onDone(String utteranceId) {
                    CallbackContext ctx = utteranceId == null ? null : pending.remove(utteranceId);
                    if (ctx != null) {
                        fireEndEvent(ctx);
                    }
                }

                @Override
                public void onError(String utteranceId) {
                    onError(utteranceId, TextToSpeech.ERROR);
                }

                @Override
                public void onError(String utteranceId, int errorCode) {
                    Log.w(LOG_TAG, "utterance error " + errorCode);
                    CallbackContext ctx = utteranceId == null ? null : pending.remove(utteranceId);
                    if (ctx != null) {
                        fireErrorEvent(ctx, errorName(errorCode));
                    }
                }

                @Override
                public void onStop(String utteranceId, boolean interrupted) {
                    // Normally already ended by endAllPending(); kept for stops we did not start.
                    CallbackContext ctx = utteranceId == null ? null : pending.remove(utteranceId);
                    if (ctx != null) {
                        fireEndEvent(ctx);
                    }
                }
            });
            getVoices(this.startupCallbackContext);
        }
        else if (status == TextToSpeech.ERROR) {
            state = SpeechSynthesis.STOPPED;
            PluginResult result = new PluginResult(PluginResult.Status.ERROR, SpeechSynthesis.STOPPED);
            result.setKeepCallback(false);
            this.startupCallbackContext.sendPluginResult(result);
        }
    }

    /**
     * Clean up the TTS resources
     */
    public void onDestroy() {
        if (mTts != null) {
            mTts.shutdown();
        }
    }
}
