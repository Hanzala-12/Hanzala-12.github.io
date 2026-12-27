const C='foodlog-v20',A=['./','index.html','ref.json','manifest.webmanifest','icon-192.png','icon-512.png'];
self.addEventListener('install',e=>e.waitUntil(caches.open(C).then(c=>c.addAll(A.map(u=>new Request(u,{cache:'reload'})))).then(()=>self.skipWaiting())));
self.addEventListener('activate',e=>e.waitUntil(caches.keys().then(k=>Promise.all(k.filter(n=>n.startsWith('foodlog-')&&n!=C).map(n=>caches.delete(n)))).then(()=>clients.claim())));
self.addEventListener('fetch',e=>{const q=e.request;if(q.method!='GET'||new URL(q.url).origin!=location.origin)return;
e.respondWith(caches.open(C).then(c=>{const old=async()=>await c.match(q,{ignoreSearch:true})||(q.mode=='navigate'&&await c.match('./'));
return fetch(q).then(async r=>{if(r.ok){c.put(q,r.clone());return r}return await old()||r}).catch(old)}))});
