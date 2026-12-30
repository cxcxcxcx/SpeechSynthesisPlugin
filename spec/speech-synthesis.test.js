// node --test spec/ — the JS side of the plugin against a fake native bridge (no device needed).
const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

/** Loads www/<name>.js as Cordova would, with `exec` recorded in `calls`. */
function load(calls, windowObj = {}) {
  const cache = {};
  const req = (id) => {
    if (id === 'cordova/exec') {
      return (ok, fail, service, action, args) => calls.push({ ok, fail, service, action, args });
    }
    const name = id.replace(/^\.\//, '');
    if (!cache[name]) {
      const module = { exports: {} };
      cache[name] = module;
      const src = fs.readFileSync(path.join(__dirname, '..', 'www', `${name}.js`), 'utf8');
      vm.runInNewContext(src, { require: req, module, exports: module.exports, window: windowObj, setTimeout, Array });
    }
    return cache[name].exports;
  };
  return req;
}

test('voices: only lists are taken; every list fires voiceschanged to all listeners', () => {
  const calls = [];
  const synth = load(calls)('./SpeechSynthesis');
  const startup = calls.find((c) => c.action === 'startup');
  const seen = [];
  synth.addEventListener('voiceschanged', () => seen.push('a'));
  synth.addEventListener('voiceschanged', () => seen.push('b'));
  synth.onvoiceschanged = () => seen.push('on');
  startup.ok(1); // Android's INITIALIZING status
  assert.strictEqual(synth.getVoices(), null);
  assert.deepStrictEqual(seen, []);
  const list = [{ voiceURI: 'com.apple.voice.enhanced.pt-PT.Joana', name: 'Joana', lang: 'pt-PT', quality: 'enhanced' }];
  startup.ok(list);
  assert.strictEqual(synth.getVoices(), list);
  assert.deepStrictEqual(seen, ['a', 'b', 'on']);
  startup.ok([...list, { voiceURI: 'x.piper.tugao', name: 'Tugão', lang: 'pt-PT' }]);
  assert.strictEqual(synth.getVoices().length, 2);
  assert.strictEqual(seen.length, 6);
});

test('speak: events go to their own utterance; speaking / pending follow them', () => {
  const calls = [];
  const synth = load(calls)('./SpeechSynthesis');
  const events = [];
  const u1 = { text: 'one', onstart: () => events.push('start1'), onend: () => events.push('end1'), onboundary: (e) => events.push(`b1:${e.charIndex}`) };
  const u2 = { text: 'two', onstart: () => events.push('start2'), onend: () => events.push('end2') };
  synth.speak(u1);
  synth.speak(u2);
  const [s1, s2] = calls.filter((c) => c.action === 'speak');
  assert.strictEqual(s1.args[0], u1);
  assert.ok(synth.pending && !synth.speaking);
  s1.ok({ type: 'start' });
  assert.ok(synth.speaking);
  s1.ok({ type: 'boundary', charIndex: 4 });
  s1.ok({ type: 'end' });
  assert.ok(synth.speaking, 'u2 still queued');
  s2.ok({ type: 'start' });
  s2.ok({ type: 'end' });
  assert.ok(!synth.speaking && !synth.pending);
  assert.deepStrictEqual(events, ['start1', 'b1:4', 'end1', 'start2', 'end2']);
});

test('errors: native codes pass through; Cordova\'s own string error means no engine', () => {
  const calls = [];
  const synth = load(calls)('./SpeechSynthesis');
  const errors = [];
  synth.speak({ text: 'a', onerror: (e) => errors.push(e.error) });
  synth.speak({ text: 'b', onerror: (e) => errors.push(e.error) });
  const [a, b] = calls.filter((c) => c.action === 'speak');
  a.fail({ type: 'error', error: 'invalid-argument' });
  b.fail('Class not found');
  assert.deepStrictEqual(errors, ['invalid-argument', 'synthesis-unavailable']);
  assert.ok(!synth.speaking && !synth.pending);
});

test('pause / resume / cancel keep the flags the app reads', () => {
  const calls = [];
  const synth = load(calls)('./SpeechSynthesis');
  synth.speak({ text: 'a' });
  synth.pause();
  assert.ok(synth.paused);
  synth.resume();
  assert.ok(!synth.paused);
  synth.pause();
  synth.cancel();
  assert.ok(!synth.paused && !synth.speaking && !synth.pending);
  assert.deepStrictEqual(calls.map((c) => c.action), ['startup', 'speak', 'pause', 'resume', 'pause', 'cancel']);
});

test('iOS install replaces a getter-only window.speechSynthesis and SpeechSynthesisUtterance', () => {
  const calls = [];
  const webkitSynth = { webkit: true };
  const windowObj = {};
  Object.defineProperty(windowObj, 'speechSynthesis', { configurable: true, enumerable: true, get: () => webkitSynth });
  windowObj.SpeechSynthesisUtterance = function WebKitUtterance() {};
  windowObj.speechSynthesis = 'ignored';
  assert.strictEqual(windowObj.speechSynthesis, webkitSynth, 'a plain assignment (Cordova <clobbers>) does nothing');
  const req = load(calls, windowObj);
  req('./install-ios');
  assert.strictEqual(windowObj.speechSynthesis, req('./SpeechSynthesis'));
  assert.strictEqual(windowObj.SpeechSynthesisUtterance, req('./SpeechSynthesisUtterance'));
  const u = new windowObj.SpeechSynthesisUtterance('hi');
  assert.strictEqual(u.text, 'hi');
});
