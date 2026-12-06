// 광고 차단 목록 (도메인 끝부분 일치). 게임 실행에 필요한 주소는 넣지 않음.
// Android 쪽 목록: android/app/src/main/java/com/playnest/launcher/AdBlock.java (같이 고칠 것)
const AD_HOSTS = [
  'imasdk.googleapis.com', 'doubleclick.net', 'googlesyndication.com', 'googleadservices.com', 'googletagservices.com',
  'google-analytics.com', 'googletagmanager.com', 'adtrafficquality.google', '2mdn.net', 'adservice.google.com',
  'amazon-adsystem.com', 'adnxs.com', 'criteo.com', 'criteo.net', 'pubmatic.com', 'rubiconproject.com', 'openx.net',
  'taboola.com', 'outbrain.com', 'moatads.com', 'adsafeprotected.com', 'applovin.com', 'unityads.unity3d.com',
  'adinplay.com', 'cpmstar.com', 'aniview.com', 'spotxchange.com', 'smartadserver.com', 'adsterra.com', 'propellerads.com',
  'yandex.ru/ads', 'an.yandex.ru', 'mc.yandex.ru', 'adcolony.com', 'vungle.com', 'inmobi.com', 'mopub.com', 'adform.net',
  'casalemedia.com', 'sharethrough.com', 'teads.tv', 'yieldmo.com', '33across.com', 'lijit.com', 'sonobi.com', 'gumgum.com',
];
const isAdHost = (host) => AD_HOSTS.some((d) => !d.includes('/') && (host === d || host.endsWith('.' + d)));
module.exports = { AD_HOSTS, isAdHost };
