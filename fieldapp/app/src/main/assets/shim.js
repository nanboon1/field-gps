/* 설치용 앱 전용: 웹 화면(index.html)을 고치지 않고 앱 기능(SurPad 직접 수신, 파일 저장, 공유)을 연결한다 */
(function(){
  var A=window.FieldApp; if(!A)return;
  window.FIELD_APP=true;
  /* 1) 위치: SurPad 신호를 우선, 3초 이상 끊기면 태블릿 자체 GPS */
  var orig=navigator.geolocation, W={}, nid=1, lastSp=0, last=null, obs0=null, obsLive=false;
  /* obs = SurPad 관측 시각(key_UTCTime). 값이 실제로 바뀌는 게 확인된 뒤에만 '같은 관측 다시 받음' 판별에 쓴다 */
  window.__spFix=function(lat,lon,alt,acc,fix,obs){
    obs=obs==null?'':String(obs);if(obs){if(obs0===null)obs0=obs;else if(obs!==obs0)obsLive=true}
    lastSp=Date.now();
    last={coords:{latitude:lat,longitude:lon,altitude:(alt===null?null:alt),accuracy:acc,altitudeAccuracy:null,heading:null,speed:null},timestamp:lastSp,surpad:fix,obs:obsLive?obs:''};
    for(var k in W){try{W[k].ok(last)}catch(e){}}
  };
  var geo={
    watchPosition:function(ok,err,o){var id=nid++,w={ok:ok};W[id]=w;
      if(orig)try{w.real=orig.watchPosition(function(p){if(Date.now()-lastSp<3000)return;ok(p)},function(e){if(Date.now()-lastSp<10000)return;if(err)err(e)},o)}catch(e){}
      return id},
    clearWatch:function(id){var w=W[id];if(w&&w.real!=null&&orig)orig.clearWatch(w.real);delete W[id]},
    getCurrentPosition:function(ok,err,o){if(last&&Date.now()-lastSp<3000)return ok(last);if(orig)orig.getCurrentPosition(ok,err,o);else if(err)err({code:2,message:'위치 없음'})}
  };
  try{Object.defineProperty(navigator,'geolocation',{value:geo,configurable:true})}catch(e){}
  /* IMU(기울기 보정) 상태: -1 정보 없음, 0 꺼짐, 1 켜짐 */
  window.__spImu=function(open,avail){window.SP_IMU={open:open,avail:avail,at:Date.now()};if(window.onSpImu)try{window.onSpImu(open,avail)}catch(e){}};
  /* 2) 공유 → 안드로이드 공유창 (카톡 등) */
  try{Object.defineProperty(navigator,'share',{value:function(d){A.share((d&&(d.text||d.url))||'');return Promise.resolve()},configurable:true})}catch(e){}
  /* 3) 복사 */
  try{var cb={writeText:function(t){A.copy(String(t));return Promise.resolve()},readText:function(){return Promise.resolve('')}};
    Object.defineProperty(navigator,'clipboard',{value:cb,configurable:true})}catch(e){}
  /* 4) 파일 저장: blob 다운로드를 가로채서 다운로드 폴더에 저장 */
  var blobs={}, oc=URL.createObjectURL;
  URL.createObjectURL=function(b){var u=oc.call(URL,b);if(b instanceof Blob)blobs[u]=b;return u};
  var ac=HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click=function(){
    var h=this.href,n=this.getAttribute('download');
    if(n!==null&&blobs[h]){var b=blobs[h],r=new FileReader();delete blobs[h];
      var dir=this.getAttribute('data-dir');r.onload=function(){var s=String(r.result),d=s.slice(s.indexOf(',')+1),m=b.type||'application/octet-stream';if(dir&&A.saveFileIn)A.saveFileIn(dir,n||'file',m,d);else A.saveFile(n||'file',m,d)};
      r.readAsDataURL(b);return}
    return ac.call(this)};
  /* 5) 진동·소리 → 앱 기능 (WebView는 진동을 무시함) */
  try{Object.defineProperty(navigator,'vibrate',{value:function(p){try{A.vibrate(String([].concat(p)))}catch(e){}return true},configurable:true})}catch(e){}
  window.fieldBeep=function(){try{A.beep();return true}catch(e){return false}};
  /* 6) 브릿지 앱 받기 버튼은 앱에서는 필요 없음 */
  var st=document.createElement('style');st.textContent='a[href$="surpad-bridge.apk"]{display:none!important}';
  (document.head||document.documentElement).appendChild(st);
})();
