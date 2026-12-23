(function () {
  if (window.__umitTvFast || !window.UmitFast) return;
  window.__umitTvFast = 1;
  var lastSig = '', sentSig = '', sentAt = 0, map = {};
  function s(v) { return String(v == null ? '' : v); }
  function arr(f) { try { return f() || []; } catch (e) { return []; } }
  function epgTitle(c) {
    try { var p = epgNow(c.tvg_id, c.name); return p ? s(p.title || p.name) : ''; } catch (e) { return ''; }
  }
  function collect() {
    var out = []; map = {};
    arr(function () { return channels; }).forEach(function (c) {
      if (!c || !chVisibleByModeFilters(c)) return;
      var key = getChKey(c), plain = /^(https?|rtmp|rtsp):/i.test(c.url || '') && !c.drm && !c.clearkey;
      map['0' + key] = c;
      out.push([s(c.name || 'Kanal'), s(c.group || 'DİĞER'), plain ? c.url : '', s(c.ua || c.userAgent),
        s(c.ref || c.referer), 0, s(key), epgTitle(c), favs.has(key) ? 1 : 0]);
    });
    [[1, 'FİLM · ', function () { return umitHideAdultVod(vodList); }],
     [2, 'DİZİ · ', function () { return umitHideAdultVod(seriesList); }]].forEach(function (t) {
      arr(t[2]).forEach(function (it) {
        if (!it) return;
        map[t[0] + s(it.id)] = it;
        out.push([s(it.name), t[1] + s(it.group || 'DİĞER'), '', '', '', t[0], s(it.id), '', 0]);
      });
    });
    return out;
  }
  window.__umitTvPlay = function (kind, key) {
    var it = map[kind + key];
    if (!it) return;
    if (kind === 0) {
      if (mediaMode !== 'live') setMediaMode('live');
      var i = channels.indexOf(it);
      if (i >= 0) playIdx(i);
    } else if (kind === 1) playVod(it);
    else openSeriesDetail(it);
  };
  setInterval(function () {
    try {
      var sig = [arr(function () { return channels; }).length, arr(function () { return vodList; }).length,
        arr(function () { return seriesList; }).length].join();
      var steady = sig === lastSig; lastSig = sig;
      // Liste değişince hemen, EPG tazelensin diye ayrıca 5 dakikada bir gönder
      if (!steady || sig === '0,0,0' || (sig === sentSig && Date.now() - sentAt < 300000)) return;
      var out = collect();
      sentSig = sig; sentAt = Date.now();
      if (out.length) window.UmitFast.channels(JSON.stringify(out));
    } catch (e) { console.error('tvfast ' + e); }
  }, 2000);
})();
