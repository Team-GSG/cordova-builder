(function () {
  'use strict';
  if (window.__cdvMedia) return;

  var mediaEls = new Set();
  var audioCtxs = new Set();
  var pausedByUs = [];
  var suspendedByUs = [];
  var isPaused = false;

  // 1. Track media elements that start playing (covers `new Audio()` not in DOM)
  try {
    var proto = window.HTMLMediaElement && HTMLMediaElement.prototype;
    if (proto && !proto.__cdvPatched) {
      var origPlay = proto.play;
      proto.play = function () {
        mediaEls.add(this);
        // If the app is currently in background, do not let the page start audio.
        if (isPaused) {
          pausedByUs.push(this);
          return Promise.resolve();
        }
        return origPlay.apply(this, arguments);
      };
      proto.__cdvPatched = true;
    }
  } catch (e) { /* ignore */ }

  // 2. Track Web Audio contexts (subclass keeps instanceof / prototype intact)
  ['AudioContext', 'webkitAudioContext'].forEach(function (name) {
    try {
      var Orig = window[name];
      if (typeof Orig !== 'function' || Orig.__cdvWrapped) return;
      var Wrapped = class extends Orig {
        constructor() {
          super(...arguments);
          audioCtxs.add(this);
        }
      };
      Wrapped.__cdvWrapped = true;
      window[name] = Wrapped;
    } catch (e) { /* ignore */ }
  });

  function allMediaEls() {
    var list = Array.from(mediaEls);
    try {
      document.querySelectorAll('audio,video').forEach(function (el) {
        if (list.indexOf(el) < 0) list.push(el);
      });
    } catch (e) { /* ignore */ }
    return list;
  }

  function pause() {
    if (isPaused) return;
    isPaused = true;
    allMediaEls().forEach(function (el) {
      try {
        if (!el.paused && !el.ended) {
          el.pause();
          pausedByUs.push(el);
        }
      } catch (e) { /* ignore */ }
    });
    audioCtxs.forEach(function (ctx) {
      try {
        if (ctx.state === 'running') {
          ctx.suspend();
          suspendedByUs.push(ctx);
        }
      } catch (e) { /* ignore */ }
    });
  }

  function resume() {
    if (!isPaused) return;
    isPaused = false;
    var els = pausedByUs; pausedByUs = [];
    var ctxs = suspendedByUs; suspendedByUs = [];
    ctxs.forEach(function (ctx) {
      try { if (ctx.state === 'suspended') ctx.resume(); } catch (e) { /* ignore */ }
    });
    els.forEach(function (el) {
      try {
        var p = el.play();
        if (p && p.catch) p.catch(function () { /* autoplay blocked: ignore */ });
      } catch (e) { /* ignore */ }
    });
  }

  // 3. In-page safety net: WebView also flips document.visibilityState when the
  //    Activity is hidden. Covers the case where the native call is delayed.
  document.addEventListener('visibilitychange', function () {
    if (document.visibilityState === 'hidden') pause();
    else resume();
  }, true);

  window.__cdvMedia = { pause: pause, resume: resume, version: 1 };
})();
