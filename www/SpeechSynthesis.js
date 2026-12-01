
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
    var that = this;
    var successCallback = function(data) {
    	that._voices = data;
    };
    exec(successCallback, null, "SpeechSynthesis", "startup", []);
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
		} else if (event.type === "boundry" && typeof utterance.onboundry === "function") {
			utterance.onboundry(event);
		}
	};
	// Native sends {type: "error", error: "<SpeechSynthesisErrorEvent.error>"}.
	var errorCallback = function(event) {
		settle();
		if (typeof utterance.onerror === "function") {
			var ev = (event && typeof event === "object") ? event : { type: "error" };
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
    exec(null, null, "SpeechSynthesis", "cancel", []);
};

SpeechSynthesis.prototype.pause = function() {
    exec(null, null, "SpeechSynthesis", "pause", []);
};

SpeechSynthesis.prototype.resume = function() {
    exec(null, null, "SpeechSynthesis", "resume", []);
};

SpeechSynthesis.prototype.getVoices = function() {
	return this._voices;
};

module.exports = new SpeechSynthesis();
