// Service worker Arène Royale : pré-cache complet pour jeu 100% hors ligne dès l'installation.
const BUILD = '20261210-1918';
const CORE_CACHE='ar-core-'+BUILD, ASSET_CACHE='ar-assets-v8';
const CORE=['./','./index.html','./game.js','./manifest.webmanifest','./icon-192.png','./icon-512.png','./icon-maskable-512.png'];
const isCore=u=>{const p=new URL(u).pathname;return /\/(index\.html|game\.js|manifest\.webmanifest|icon-[^/]*\.png)?$/.test(p)};

async function precacheAll(){
  const cc=await caches.open(CORE_CACHE);
  await Promise.all(CORE.map(u=>fetch(new Request(u,{cache:'reload'})).then(r=>r.ok&&cc.put(u,r)).catch(()=>{})));
  try{
    const res=await fetch('./files.json?t='+Date.now(),{cache:'no-store'});
    if(!res.ok)return;
    const data=await res.json();
    const list=(data.files||[]).map(f=>'./'+f.p).filter(p=>!CORE.includes(p)&&!p.endsWith('/sw.js')&&!p.endsWith('/version.json')&&!p.endsWith('/files.json'));
    const ac=await caches.open(ASSET_CACHE);
    for(let i=0;i<list.length;i+=8){
      const batch=list.slice(i,i+8);
      await Promise.all(batch.map(async u=>{
        const hit=await ac.match(u,{ignoreSearch:true});
        if(!hit){
          const r=await fetch(u).catch(()=>null);
          if(r&&r.ok)await ac.put(u,r);
        }
      }));
    }
  }catch{}
}

self.addEventListener('install',e=>{
  self.skipWaiting();
  e.waitUntil(precacheAll());
});
self.addEventListener('message',e=>{if(e.data==='skip')self.skipWaiting()});
self.addEventListener('activate',e=>{
  e.waitUntil(caches.keys().then(ks=>Promise.all(ks.filter(k=>k!==CORE_CACHE&&k!==ASSET_CACHE).map(k=>caches.delete(k)))).then(()=>self.clients.claim()));
});
self.addEventListener('fetch',e=>{
  const req=e.request;if(req.method!=='GET')return;const url=new URL(req.url);if(url.origin!==location.origin)return;
  if(url.pathname.endsWith('/version.json')||url.pathname.endsWith('/sw.js')||url.pathname.endsWith('/files.json')){e.respondWith(fetch(req,{cache:'no-store'}).catch(()=>new Response('{}')));return}
  if(isCore(req.url)||req.mode==='navigate'){
    e.respondWith(
      fetch(req,{cache:'no-cache'}).then(res=>{
        if(res&&res.ok){const cl=res.clone();caches.open(CORE_CACHE).then(c=>c.put(req,cl)).catch(()=>{})}
        return res;
      }).catch(()=>caches.open(CORE_CACHE).then(c=>c.match(req,{ignoreSearch:true}).then(r=>r||c.match('./index.html'))))
    );
    return;
  }
  e.respondWith(caches.open(ASSET_CACHE).then(c=>c.match(req,{ignoreSearch:true}).then(r=>r||fetch(req).then(res=>{if(res&&res.ok)c.put(req,res.clone()).catch(()=>{});return res}))));
});
