// iOS: put the plugin in place of WKWebView's own speechSynthesis, which lists Apple's system voices
// only (no Speech Synthesis Provider voices). window.speechSynthesis is a getter-only property there,
// so a plain assignment (a Cordova <clobbers>) would be ignored: define it instead.
var synth = require("./SpeechSynthesis");
var Utterance = require("./SpeechSynthesisUtterance");

function install(name, value) {
    try {
        Object.defineProperty(window, name, {
            configurable: true,
            enumerable: true,
            writable: true,
            value: value
        });
    } catch (e) {
        window[name] = value;
    }
}

install("speechSynthesis", synth);
install("SpeechSynthesisUtterance", Utterance);
