// Troque a versão a cada atualização do app
const V = 'painel-v34';
const ARQ = ['./', 'index.html', 'manifest.json', 'icon-192.png', 'icon-512.png'];

// cache:'reload' evita guardar uma cópia velha vinda do cache do navegador
self.addEventListener('install', e => {
  e.waitUntil(caches.open(V).then(c => c.addAll(ARQ.map(u => new Request(u, { cache: 'reload' })))));
  self.skipWaiting();
});

self.addEventListener('activate', e => {
  e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k !== V).map(k => caches.delete(k)))).then(() => self.clients.claim()));
});

// Página e manifest: tenta a internet primeiro (pega sempre a versão nova); sem internet, usa a cópia.
// Ícones: cópia primeiro.
self.addEventListener('fetch', e => {
  const u = new URL(e.request.url);
  if (u.origin !== location.origin || e.request.method !== 'GET') return;
  const rede = e.request.mode === 'navigate' || /\/$|index\.html$|manifest\.json$/.test(u.pathname);
  // dados de mercado e histórico: internet primeiro; sem internet, a última cópia
  if (/\/data\/(mercado|hist)\.json$/.test(u.pathname)) {
    e.respondWith(
      fetch(e.request, { cache: 'no-store' })
        .then(r => { if (r.ok) { const c = r.clone(); caches.open(V).then(x => x.put(u.pathname, c)); } return r; })
        .catch(() => caches.match(u.pathname).then(r => r || Response.error()))
    );
    return;
  }
  if (rede) {
    e.respondWith(
      fetch(e.request, { cache: 'no-store' })
        // guarda pelo endereço sem ?parâmetros: texto compartilhado com o app não fica no cache
        .then(r => { if (r.ok) { const c = r.clone(); caches.open(V).then(x => x.put(u.pathname, c)); } return r; })
        .catch(() => caches.match(u.pathname).then(r => r || caches.match('index.html')))
    );
  } else {
    e.respondWith(caches.match(e.request).then(r => r || fetch(e.request)));
  }
});
