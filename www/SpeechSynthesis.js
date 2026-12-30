
var exec = require("cordova/exec");
var SpeechSynthesisVoiceList = require("./SpeechSynthesisVoiceList");

var SpeechSynthesis = function() {
    this.pending = false;
    this.speaking = false;
    this.paused = false;
    this._voices = null;
    // Utterances handed to native that have not ended yet; drives `pending` / `speaking`.
    this._queued = 0;
    // Bumped by cancel(): ends that arrive for flushed utterances must not touch the new count.
    this._generation = 0;
    this.onvoiceschanged = null;
    this._listeners = {};
    var that = this;
    // Android first answers with a status number (INITIALIZING), then the list; iOS sends the list
    // again whenever a voice is downloaded / deleted or a voice extension is installed.
    var successCallback = function(data) {
    	if (Array.isArray(data)) {
    		that._voices = data;
    		that._dispatch("voiceschanged");
    	}
    };
    exec(successCallback, null, "SpeechSynthesis", "startup", []);
};

// EventTarget subset, so the app can listen for "voiceschanged" from more than one place
// (onvoiceschanged holds only one handler).
SpeechSynthesis.prototype.addEventListener = function(type, listener) {
	if (typeof listener !== "function") {
		return;
	}
	var list = this._listeners[type] || (this._listeners[type] = []);
	if (list.indexOf(listener) < 0) {
		list.push(listener);
	}
};

SpeechSynthesis.prototype.removeEventListener = function(type, listener) {
	var list = this._listeners[type];
	var i = list ? list.indexOf(listener) : -1;
	if (i >= 0) {
		list.splice(i, 1);
	}
};

SpeechSynthesis.prototype._dispatch = function(type) {
	var event = { type: type, target: this };
	var handlers = (this._listeners[type] || []).slice();
	if (typeof this["on" + type] === "function") {
		handlers.push(this["on" + type]);
	}
	for (var i = 0; i < handlers.length; i++) {
		try {
			handlers[i].call(this, event);
		} catch (e) {
			setTimeout(function() { throw e; });
		}
	}
};

SpeechSynthesis.prototype._settle = function() {
	this._queued = Math.max(0, this._queued - 1);
	if (this._queued === 0) {
		this.speaking = false;
		this.pending = false;
	}
};

SpeechSynthesis.prototype.speak = function(utterance) {
	var that = this;
	var generation = this._generation;
	var settled = false;
	var settle = function() {
		if (!settled) {
			settled = true;
			if (generation === that._generation) {
				that._settle();
			}
		}
	};
	this._queued += 1;
	this.pending = true;
	var successCallback = function(event) {
		if (event.type === "start") {
			if (generation === that._generation) {
				that.speaking = true;
			}
			if (typeof utterance.onstart === "function") {
				utterance.onstart(event);
			}
		} else if (event.type === "end") {
			settle();
			if (typeof utterance.onend === "function") {
				utterance.onend(event);
			}
		} else if (event.type === "pause" && typeof utterance.onpause === "function") {
			utterance.onpause(event);
		} else if (event.type === "resume" && typeof utterance.onresume === "function") {
			utterance.onresume(event);
		} else if (event.type === "mark" && typeof utterance.onmark === "function") {
			utterance.onmark(event);
		} else if ((event.type === "boundary" || event.type === "boundry") && typeof utterance.onboundary === "function") {
			utterance.onboundary(event);
		}
	};
	// Native sends {type: "error", error: "<SpeechSynthesisErrorEvent.error>"}.
	// A string instead is Cordova's own error: no native plugin ("Class not found") — no engine.
	var errorCallback = function(event) {
		settle();
		if (typeof utterance.onerror === "function") {
			var ev = (event && typeof event === "object") ? event : { type: "error", error: typeof event === "string" ? "synthesis-unavailable" : undefined };
			if (!ev.error) {
				ev.error = "synthesis-failed";
			}
			ev.utterance = utterance;
			utterance.onerror(ev);
		}
	};

    exec(successCallback, errorCallback, "SpeechSynthesis", "speak", [utterance]);
};

SpeechSynthesis.prototype.cancel = function() {
    // Native ends every queued utterance; their per-utterance settle() is then a no-op.
    this._generation += 1;
    this._queued = 0;
    this.speaking = false;
    this.pending = false;
    this.paused = false;
    exec(null, null, "SpeechSynthesis", "cancel", []);
};

SpeechSynthesis.prototype.pause = function() {
    this.paused = true;
    exec(null, null, "SpeechSynthesis", "pause", []);
};

SpeechSynthesis.prototype.resume = function() {
    this.paused = false;
    exec(null, null, "SpeechSynthesis", "resume", []);
};

// iOS only (not Web Speech): open the app's page in Settings, from where the user reaches the voices.
SpeechSynthesis.prototype.openSettings = function(success, error) {
    exec(success || null, error || null, "SpeechSynthesis", "openSettings", []);
};

SpeechSynthesis.prototype.getVoices = function() {
	return this._voices;
};

module.exports = new SpeechSynthesis();
