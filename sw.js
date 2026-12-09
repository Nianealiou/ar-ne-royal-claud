// Service worker Arène Royale : Network-First pour le cœur du jeu (mises à jour immédiates), cache pour les gros assets.
const BUILD='20261209-1515';
const CORE_CACHE='ar-core-'+BUILD, ASSET_CACHE='ar-assets-v7';
const CORE=['./','./index.html','./game.js','./manifest.webmanifest','./icon-192.png','./icon-512.png','./icon-maskable-512.png'];
const isCore=u=>{const p=new URL(u).pathname;return /\/(index\.html|game\.js|manifest\.webmanifest|icon-[^/]*\.png)?$/.test(p)};
self.addEventListener('install',e=>{
  self.skipWaiting();
  e.waitUntil(caches.open(CORE_CACHE).then(c=>Promise.all(CORE.map(u=>fetch(new Request(u,{cache:'reload'})).then(r=>r.ok&&c.put(u,r)).catch(()=>{})))));
});
self.addEventListener('message',e=>{if(e.data==='skip')self.skipWaiting()});
self.addEventListener('activate',e=>{
  e.waitUntil(caches.keys().then(ks=>Promise.all(ks.filter(k=>k!==CORE_CACHE&&k!==ASSET_CACHE).map(k=>caches.delete(k)))).then(()=>self.clients.claim()));
});
self.addEventListener('fetch',e=>{
  const req=e.request;if(req.method!=='GET')return;const url=new URL(req.url);if(url.origin!==location.origin)return;
  if(url.pathname.endsWith('/version.json')||url.pathname.endsWith('/sw.js')){e.respondWith(fetch(req,{cache:'no-store'}).catch(()=>new Response('{}')));return}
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
