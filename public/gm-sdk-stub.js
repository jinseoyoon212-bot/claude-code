/* Astra Games 광고 차단용 대체 SDK (GameMonetize sdk.js 자리에 들어감)
 * 원래 SDK는 광고가 막혀도 '광고 끝날 때까지 5초' 화면을 띄우고 게임을 멈춰 둠.
 * 이 파일은 광고를 부르지 않고 게임에게 바로 "준비 완료 → 게임 시작" 신호를 보냄.
 * 보상형 광고는 "다 봤음"으로 처리해서 게임 안 보상이 그대로 지급됨. */
(function () {
  'use strict';
  var opts = window.SDK_OPTIONS || window.GD_OPTIONS || {};
  function fire(name, extra) {
    var o = window.SDK_OPTIONS || opts;
    if (!o || typeof o.onEvent !== 'function') return;
    var ev = { name: name, message: name, status: 'success' };
    if (extra) for (var k in extra) ev[k] = extra[k];
    try { o.onEvent(ev); } catch (e) { if (window.console) console.warn('[astra] sdk event', name, e); }
  }
  var later = function (fn) { setTimeout(fn, 0); };
  function adBreak(type) {
    // 게임은 "광고 시작(일시정지) → 광고 끝(재개)" 순서를 기대함. 광고 없이 바로 이어 줌
    fire('SDK_GAME_PAUSE');
    later(function () {
      if (type === 'rewarded') fire('SDK_REWARDED_WATCH_COMPLETE');
      fire('SDK_GAME_START');
    });
  }
  var api = {
    showBanner: function (type) { adBreak(type); },
    showAd: function (type) { adBreak(type); return Promise.resolve(); },
    preloadAd: function () { return Promise.resolve(); },
    pauseGame: function () { fire('SDK_GAME_PAUSE'); },
    resumeGame: function () { fire('SDK_GAME_START'); },
    cancel: function () { fire('SDK_GAME_START'); },
    openConsole: function () {},
    AdType: { Rewarded: 'rewarded', Interstitial: 'interstitial', Display: 'display' },
  };
  window.sdk = api;
  later(function () { fire('SDK_READY'); fire('SDK_GAME_START'); });
})();
