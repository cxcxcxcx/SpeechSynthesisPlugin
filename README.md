# SpeechSynthesisPlugin

W3C Web Speech API - Speech synthesis plugin for PhoneGap

- **Android**: `TextToSpeech`, every voice of the default engine. Each voice also has `default` (the engine's
  default voice, 0.2.2) and `notInstalled` (0.2.2: Google TTS lists voices whose data is not downloaded yet).
- **iOS** (0.2.0): `AVSpeechSynthesizer` instead of WKWebView's own `speechSynthesis`, which lists Apple's
  system voices only (WebKit keeps a voice only when `isSystemVoice`). This one lists every voice the app
  may use: downloaded Enhanced / Premium voices and voices of Speech Synthesis Provider extensions
  (iOS 17+, e.g. Piper). Not listed: novelty voices, Personal Voice. `voiceURI` is
  `AVSpeechSynthesisVoice.identifier`, as in WebKit; each voice also has `quality`
  (`default` / `enhanced` / `premium`) and `default` (the voice iOS picks for that language). The list is
  sent again, with a `voiceschanged` event, whenever voices are added or removed (iOS 17+).
  Events per utterance: `start`, `end` (also when cancelled), `boundary` (words), `pause`, `resume`.

# Installation

## Phone Gap

Using the command line tools run:

    phonegap plugin add https://github.com/macdonst/SpeechSynthesisPlugin
    cordova plugin add https://github.com/macdonst/SpeechSynthesisPlugin

## Cordova

This plugin also works with the Apache Cordova toolset. See this Github project for an example for Android:

    https://github.com/andysylvester/talk-to-me-cordova

More info on using this plugin with Cordova is available at this <a href="http://andysylvester.com/2014/02/08/first-steps-with-cordova-talk-to-me/">blog post</a>.


# Example Code


This code from the above Github project shows how to read the value of a text field, set up the plugin to speak that text, and vibrate the phone for 2 seconds:

     function playVibrate() {
        var u = new SpeechSynthesisUtterance();
        var x = document.getElementById("frm1");
        var txt = "";
        txt = x.elements[0].value
        u.text = txt;
        u.lang = 'en-US';
        speechSynthesis.speak(u);      
        navigator.notification.vibrate(2000);
        document.getElementById("frm1").reset();
      }
