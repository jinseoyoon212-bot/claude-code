package dev.glass.browser

import android.text.Html

/** 읽기 도구: 본문 추출 스크립트와 읽기 화면 HTML */
object Reader {

    /** 본문 후보 선택 → 허용 태그만 남긴 깨끗한 HTML 과 텍스트를 JSON 으로 반환 */
    const val EXTRACT_JS = """
(function(){
  var cand=[],sc=[],total=0;
  function add(el,v){if(!el||el==document.body||el==document.documentElement)return;var i=cand.indexOf(el);if(i<0){cand.push(el);sc.push(v);}else sc[i]+=v;}
  document.querySelectorAll('p,pre,blockquote,li').forEach(function(p){
    if(p.closest('nav,aside,footer,header,form,[role=navigation],[role=complementary],[aria-hidden=true]'))return;
    if(p.tagName=='LI'&&p.querySelector('p'))return;
    var n=p.innerText.trim().length;if(n<(p.tagName=='LI'?60:30))return;
    var a=0;p.querySelectorAll('a').forEach(function(x){a+=x.innerText.length;});
    var v=n*(1-Math.min(1,a/n));if(p.tagName=='LI')v*=0.5;
    total+=v;add(p.parentElement,v);add(p.parentElement&&p.parentElement.parentElement,v/2);
  });
  var best=null,bs=0;for(var i=0;i<cand.length;i++)if(sc[i]>bs){bs=sc[i];best=cand[i];}
  var art=document.querySelector('article');
  if(art&&best&&!art.contains(best)&&art.innerText.length>bs)best=art;
  if(!best||total<450||bs<250)return JSON.stringify({ok:false,len:Math.round(total)});
  var allow={P:1,H1:1,H2:1,H3:1,H4:1,H5:1,H6:1,UL:1,OL:1,LI:1,BLOCKQUOTE:1,PRE:1,CODE:1,EM:1,STRONG:1,B:1,I:1,A:1,IMG:1,FIGURE:1,FIGCAPTION:1,BR:1,HR:1,TABLE:1,TBODY:1,TR:1,TD:1,TH:1,SUP:1,SUB:1};
  var skip={SCRIPT:1,STYLE:1,NAV:1,ASIDE:1,FOOTER:1,FORM:1,BUTTON:1,IFRAME:1,NOSCRIPT:1,SVG:1,INPUT:1,SELECT:1,HEADER:1};
  function esc(s){return s.replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;');}
  function walk(n){
    if(n.nodeType==3)return esc(n.nodeValue);
    if(n.nodeType!=1||skip[n.tagName])return '';
    var cs=getComputedStyle(n);if(cs.display=='none'||cs.visibility=='hidden')return '';
    var inner='';n.childNodes.forEach(function(c){inner+=walk(c);});
    var tag=n.tagName;
    if(tag=='IMG'){var src=n.currentSrc||n.src||n.getAttribute('data-src');return src&&n.naturalWidth!==1?'<img src="'+esc(src)+'">':'';}
    if(tag=='A'){return '<a href="'+esc(n.href||'')+'">'+inner+'</a>';}
    if(allow[tag])return '<'+tag.toLowerCase()+'>'+inner+'</'+tag.toLowerCase()+'>';
    if(cs.display=='block'||cs.display=='flex'||cs.display=='grid')return inner.trim()?'<div>'+inner+'</div>':'';
    return inner;
  }
  var h1=best.querySelector('h1')||document.querySelector('h1');
  var title=(h1&&h1.innerText.trim())||(document.querySelector('meta[property="og:title"]')||{}).content||document.title;
  var by=(document.querySelector('meta[name="author"]')||{}).content||'';
  var site=(document.querySelector('meta[property="og:site_name"]')||{}).content||location.hostname.replace(/^www\./,'');
  var html=walk(best);
  if(h1&&best.contains(h1))html=html.replace('<h1>'+esc(h1.innerText)+'</h1>','');
  return JSON.stringify({ok:true,len:Math.round(total),title:title,byline:by,site:site,html:html,text:best.innerText});
})()"""

    val THEMES = listOf(
        Triple("흰색", "#FFFFFF", "#1C1C1E"),
        Triple("세피아", "#F8F1E3", "#4F3A1F"),
        Triple("회색", "#4A4A4D", "#EBEBF0"),
        Triple("검정", "#000000", "#D8D8DC"),
    )
    val FONTS = listOf(
        "시스템" to "'Pretendard', -apple-system, 'Noto Sans KR', sans-serif",
        "명조" to "'Noto Serif KR', 'Noto Serif CJK KR', serif",
        "고정폭" to "'Roboto Mono', monospace",
    )

    fun page(title: String, site: String, byline: String, body: String, theme: Int, font: Int, size: Int): String {
        val (_, bg, fg) = THEMES[theme.coerceIn(0, THEMES.lastIndex)]
        val ff = FONTS[font.coerceIn(0, FONTS.lastIndex)].second
        val e = { s: String -> Html.escapeHtml(s) }
        return """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>
@font-face{font-family:'Pretendard';font-weight:400;src:url('https://glass.fonts/pretendard_regular.otf')}
@font-face{font-family:'Pretendard';font-weight:600 700;src:url('https://glass.fonts/pretendard_semibold.otf')}
html{background:$bg;color:$fg;-webkit-text-size-adjust:none}
body{margin:0 auto;max-width:680px;padding:24px 22px 140px;font:${size * 0.19}px/1.6 $ff;word-break:keep-all;overflow-wrap:anywhere}
.site{font-size:.72em;opacity:.6;letter-spacing:.02em;margin-bottom:6px}
h1.t{font-size:1.55em;line-height:1.25;margin:0 0 10px;font-weight:700}
.by{font-size:.78em;opacity:.6;margin-bottom:26px}
h1,h2,h3,h4{line-height:1.3}
img{max-width:100%;height:auto;border-radius:8px;display:block;margin:18px auto}
a{color:inherit;text-decoration:underline;text-decoration-color:rgba(127,127,127,.6)}
blockquote{margin:1em 0;padding-left:1em;border-left:3px solid rgba(127,127,127,.4);opacity:.85}
pre{white-space:pre-wrap;font-size:.85em;background:rgba(127,127,127,.12);padding:12px;border-radius:8px}
table{border-collapse:collapse;font-size:.85em}td,th{border:1px solid rgba(127,127,127,.3);padding:4px 6px}
figcaption{font-size:.75em;opacity:.65;text-align:center}
</style></head><body>
<div class="site">${e(site)}</div><h1 class="t">${e(title)}</h1>${if (byline.isNotBlank()) "<div class=\"by\">${e(byline)}</div>" else ""}
$body</body></html>"""
    }
}

/** 교차 사이트 추적기 차단 목록 (제3자 요청만 차단) */
object Blocker {
    private val HOSTS = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com",
        "googletagmanager.com", "googletagservices.com", "adservice.google.com", "pagead2.googlesyndication.com",
        "connect.facebook.net", "analytics.twitter.com", "ads-twitter.com", "ads.linkedin.com", "px.ads.linkedin.com",
        "scorecardresearch.com", "quantserve.com", "quantcount.com", "criteo.com", "criteo.net", "taboola.com",
        "outbrain.com", "adnxs.com", "rubiconproject.com", "pubmatic.com", "openx.net", "casalemedia.com",
        "moatads.com", "amazon-adsystem.com", "hotjar.com", "mixpanel.com", "cdn.segment.com", "api.segment.io",
        "bluekai.com", "krxd.net", "demdex.net", "omtrdc.net", "everesttech.net", "adsrvr.org", "sharethrough.com",
        "smartadserver.com", "teads.tv", "media.net", "zedo.com", "chartbeat.com", "chartbeat.net", "newrelic.com",
        "nr-data.net", "branch.io", "app-measurement.com", "yieldmo.com", "3lift.com", "bidswitch.net",
        "mathtag.com", "tapad.com", "agkn.com", "crwdcntrl.net", "rlcdn.com", "adform.net", "serving-sys.com",
        "advertising.com", "yieldlab.net", "addthis.com", "sharethis.com", "clarity.ms", "bat.bing.com",
        "analytics.tiktok.com", "ads.yahoo.com", "analytics.yahoo.com", "mookie1.com", "turn.com",
    )

    /** 대략적인 등록 도메인 (co.kr 같은 2단계 국가 도메인 고려) */
    fun site(host: String): String {
        val p = host.lowercase().split('.')
        if (p.size <= 2) return host.lowercase()
        val sld = p[p.size - 2]
        val n = if (p.last().length == 2 && sld in setOf("co", "or", "ne", "go", "ac", "com", "net", "org")) 3 else 2
        return p.takeLast(n).joinToString(".")
    }

    fun blocks(reqHost: String, pageHost: String): Boolean {
        if (reqHost.isEmpty() || pageHost.isEmpty()) return false
        if (site(reqHost) == site(pageHost)) return false
        var h = reqHost.lowercase()
        while (true) {
            if (h in HOSTS) return true
            val i = h.indexOf('.')
            if (i < 0) return false
            h = h.substring(i + 1)
        }
    }
}
