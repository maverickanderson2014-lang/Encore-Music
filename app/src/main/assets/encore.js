// Runs beside Amazon's own web player. It tells the phone what is playing, passes on taps from the
// lock screen, and sets how wide the page is drawn. It never touches songs, licences, plan limits or
// ads, and it is not added to Amazon's sign-in pages.
(function () {
  'use strict';
  if (window.top !== window || window.__encore) return;
  var WIDTH = /*WIDTH*/600;
  var native = window.encoreNative;
  function post(o) { try { native.postMessage(JSON.stringify(o)); } catch (e) { } }
  function $(s) { return document.querySelector(s); }
  function safe(f, d) { try { return f(); } catch (e) { return d; } }

  // Page width
  function viewport() {
    var head = document.head;
    if (!head) return;
    var all = head.querySelectorAll('meta[name="viewport"]'), want = 'width=' + (WIDTH || 'device-width');
    if (!all.length) {
      var m = document.createElement('meta');
      m.name = 'viewport'; m.content = want;
      head.appendChild(m);
      return;
    }
    for (var i = 0; i < all.length; i++) if (all[i].content !== want) all[i].content = want;
  }
  var headSeen = null;
  function watchHead() {
    viewport();
    if (document.head && headSeen !== document.head) {
      headSeen = document.head;
      new MutationObserver(viewport).observe(headSeen, { childList: true, subtree: true, attributes: true, attributeFilter: ['content'] });
    }
  }
  new MutationObserver(function (r, o) { watchHead(); if (headSeen) o.disconnect(); })
    .observe(document, { childList: true, subtree: true });

  // Android's web component has no Media Session of its own, so the page gets a plain one to talk to.
  var handlers = {}, own = null;
  if (!('mediaSession' in navigator)) {
    if (!window.MediaMetadata) {
      window.MediaMetadata = function MediaMetadata(i) {
        i = i || {};
        this.title = i.title || ''; this.artist = i.artist || ''; this.album = i.album || ''; this.artwork = i.artwork || [];
      };
    }
    own = {
      metadata: null, playbackState: 'none',
      setActionHandler: function (a, f) { if (f) handlers[a] = f; else delete handlers[a]; },
      setPositionState: function () { }
    };
    safe(function () { Object.defineProperty(navigator, 'mediaSession', { value: own, configurable: true, enumerable: true }); });
  } else {
    safe(function () {
      var proto = window.MediaSession.prototype, real = proto.setActionHandler;
      proto.setActionHandler = function (a, f) {
        if (f) handlers[a] = f; else delete handlers[a];
        return real.call(this, a, f);
      };
    });
  }

  // The page's audio element, even when it isn't part of the page
  var known = [], lastError = 0, best = 0;
  function hear(e) {
    if (known.indexOf(e) >= 0) return;
    known.push(e);
    if (known.length > 6) known.shift();
    ['play', 'playing', 'pause', 'ended', 'seeked', 'durationchange', 'emptied'].forEach(function (n) { e.addEventListener(n, soon); });
    e.addEventListener('error', function () { if (e.error && e.currentSrc) { lastError = e.error.code; soon(); } });
  }
  safe(function () {
    var play = HTMLMediaElement.prototype.play;
    HTMLMediaElement.prototype.play = function () { hear(this); return play.apply(this, arguments); };
  });
  function media() {
    var list = known.slice().reverse().concat([].slice.call(document.querySelectorAll('video,audio'))), pick = null;
    for (var i = 0; i < list.length; i++) {
      var e = list[i];
      if (!e.currentSrc && !e.srcObject) continue;
      if (!e.paused && !e.ended) return e;
      if (!pick) pick = e;
    }
    return pick;
  }

  // The player bar at the bottom of the page
  var BAR = {
    play: '[data-testid="IconButton,MiniPlayer_Play"]',
    pause: '[data-testid="IconButton,MiniPlayer_Pause"]',
    next: '[data-testid="IconButton,MiniPlayer_NextButton"]',
    prev: '[data-testid="IconButton,MiniPlayer_PreviousButton"]',
    title: '[data-testid="MiniPlayer_Title"]',
    art: '[data-testid="ListItemImage,MiniPlayer_Image"] img'
  };
  function words(e) { return e ? (e.getAttribute('aria-label') || e.textContent || '').trim() : ''; }
  function song() {
    var m = safe(function () { return navigator.mediaSession.metadata; }, null);
    if (m && m.title) {
      var a = m.artwork && m.artwork.length ? m.artwork[m.artwork.length - 1].src : '';
      return { title: '' + m.title, artist: '' + (m.artist || ''), album: '' + (m.album || ''), art: ('' + (a || '')).trim() };
    }
    var t = $(BAR.title);
    if (!t) return null;
    var box = t.parentElement, by = null;
    for (var i = 0; box && i < 5 && !by; i++, box = box.parentElement) by = box.querySelector('a[href^="/artists/"]');
    var img = $(BAR.art);
    return { title: words(t), artist: words(by), album: '', art: img ? img.src : '' };
  }

  var last = '', lastPos = 0, lastAt = 0;
  function report(force) {
    var e = media(), s = song() || { title: '', artist: '', album: '', art: '' };
    s.t = 'state';
    s.playing = e ? (!e.paused && !e.ended) : !!$(BAR.pause);
    s.dur = e && isFinite(e.duration) ? Math.round(e.duration * 1000) : 0;
    s.err = lastError;
    var pos = e ? Math.round(e.currentTime * 1000) : 0, now = Date.now(), key = JSON.stringify(s);
    if (s.playing && pos > best) best = pos;
    var expected = lastPos + (s.playing ? now - lastAt : 0);
    if (!force && key === last && Math.abs(pos - expected) < 2500) return;
    last = key; lastPos = pos; lastAt = now;
    s.pos = pos;
    post(s);
  }
  var timer = 0;
  function soon() { if (!timer) timer = setTimeout(function () { timer = 0; report(); }, 60); }
  setInterval(report, 1000);

  function press(sel) { var b = $(sel); if (!b) return false; b.click(); return true; }
  function call(name, arg) {
    if (!handlers[name]) return false;
    return safe(function () { var d = { action: name }; if (arg != null) d.seekTime = arg; handlers[name](d); return true; }, false);
  }

  // Each button is pressed once only, because some Amazon plans count skips.
  function cmd(what, arg) {
    var e = media();
    if (what === 'play' && !(e && !e.paused)) { press(BAR.play) || call('play') || (e && e.play().catch(function () { })); }
    if (what === 'pause') {
      press(BAR.pause) || call('pause');
      setTimeout(function () { var x = media(); if (x && !x.paused) x.pause(); }, 400);
    }
    if (what === 'next') press(BAR.next) || call('nexttrack');
    if (what === 'prev') press(BAR.prev) || call('previoustrack');
    if (what === 'seek') { call('seekto', arg / 1000) || (e && (e.currentTime = arg / 1000)); }
    setTimeout(function () { report(true); }, 700);
  }

  // Moves inside the page, so a song that is playing keeps playing
  function look() {
    var p = $('[data-testid="Page"]') || $('main') || document.body;
    var t = p ? p.textContent : '';
    return t.length + ':' + t.slice(0, 1500);
  }
  function go(path, tab) {
    if (tab && press('[data-testid="' + tab + '"]')) return;
    if (location.pathname === path) return;
    var links = document.querySelectorAll('a[href]');
    for (var i = 0; i < links.length; i++) if (links[i].getAttribute('href') === path) { links[i].click(); return; }
    var before = look();
    history.pushState({}, '', path);
    window.dispatchEvent(new PopStateEvent('popstate', { state: {} }));
    setTimeout(function () { if (look() === before) { history.back(); post({ t: 'stuck', path: path }); } }, 2500);
  }

  function check() {
    var out = {
      t: 'check', drm: false, best: Math.round(best / 1000), err: lastError, width: window.innerWidth,
      signed: safe(function () { return !!window.amznMusic.appConfig.customerId; }, false), bar: !!$(BAR.title)
    };
    var ask = navigator.requestMediaKeySystemAccess ? navigator.requestMediaKeySystemAccess('com.widevine.alpha', [{
      initDataTypes: ['cenc'], audioCapabilities: [{ contentType: 'audio/mp4; codecs="mp4a.40.2"' }]
    }]).then(function (a) { return a.createMediaKeys(); }).then(function () { out.drm = true; }) : Promise.reject();
    ask.catch(function (e) { out.why = '' + (e && e.name || 'none'); }).then(function () { post(out); });
  }

  Object.defineProperty(window, '__encore', {
    value: { cmd: cmd, go: go, check: check, report: function () { report(true); }, width: function (w) { WIDTH = w; viewport(); } }
  });
  watchHead();
})();
