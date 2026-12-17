(() => {
  'use strict';

  const TOKEN_KEY = 'panigiria_token';
  const API = 'api.php';
  const $ = (id) => document.getElementById(id);

  let token = localStorage.getItem(TOKEN_KEY) || '';

  // Login link support: index.php#token=XXX (preferred, the hash never reaches the server)
  // or index.php?token=XXX. The token stays in the address bar so the link can be shared as-is.
  const urlToken = (new URLSearchParams(location.hash.slice(1)).get('token')
    || new URLSearchParams(location.search).get('token') || '').trim();
  if (urlToken) {
    token = urlToken;
    localStorage.setItem(TOKEN_KEY, token);
  }
  let view = 'upcoming';
  let posterUrl = null;

  // ---------- API ----------
  async function api(params) {
    const res = await fetch(API + '?' + new URLSearchParams(params), {
      headers: { 'X-Token': token },
      cache: 'no-store',
    });
    const data = await res.json().catch(() => null);
    if (!res.ok || !data || !data.ok) {
      const err = new Error((data && data.error && data.error.message) || ('HTTP ' + res.status));
      err.status = res.status;
      throw err;
    }
    return data;
  }

  // ---------- Dates ----------
  const pad = (n) => String(n).padStart(2, '0');
  const todayStr = () => { const d = new Date(); return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`; };
  const toDate = (s) => { const [y, m, d] = s.split('-').map(Number); return new Date(y, m - 1, d); };
  const fmt = (opts) => new Intl.DateTimeFormat('el-GR', opts);
  const monthTitle = (d) => { const s = fmt({ month: 'long', year: 'numeric' }).format(d); return s.charAt(0).toUpperCase() + s.slice(1); };

  // ---------- DOM helpers ----------
  function el(tag, cls, text) {
    const n = document.createElement(tag);
    if (cls) n.className = cls;
    if (text != null) n.textContent = text;
    return n;
  }

  function detailRow(label, value, href) {
    if (!value) return null;
    const row = el('div', 'row');
    row.append(el('span', 'label', label));
    if (href) {
      const a = el('a', 'value', value);
      a.href = href;
      a.target = '_blank';
      a.rel = 'noopener noreferrer';
      row.append(a);
    } else {
      row.append(el('span', 'value', value));
    }
    return row;
  }

  // Public link of one event (no token): index.php?e=ID
  function shareUrl(ev) {
    return location.origin + location.pathname.replace(/index\.php$/, '') + '?e=' + encodeURIComponent(ev.id);
  }

  async function shareEvent(ev, caption) {
    const url = shareUrl(ev);
    const text = [ev.title, fmt({ weekday: 'long', day: 'numeric', month: 'long' }).format(toDate(ev.date)) + (ev.time ? ', ' + ev.time : ''), ev.location]
      .filter(Boolean).join('\n');
    if (navigator.share) {
      // The URL goes inside the text on its own last line: passing it separately lets some
      // apps glue text and URL together into one broken link.
      try { await navigator.share({ title: ev.title, text: text + '\n\n' + url }); } catch (_) { /* user cancelled */ }
      return;
    }
    try {
      await navigator.clipboard.writeText(url);
      const old = caption.textContent;
      caption.textContent = '✓ Το link αντιγράφηκε';
      setTimeout(() => { caption.textContent = old; }, 2000);
    } catch (_) {
      window.prompt('Αντέγραψε το link:', url);
    }
  }

  async function fetchImage(params, isPublic) {
    const res = await fetch(API + '?' + new URLSearchParams(params), {
      headers: isPublic ? {} : { 'X-Token': token },
    });
    if (!res.ok) throw new Error('HTTP ' + res.status);
    return res.blob();
  }

  const fetchPoster = (ev, isPublic) =>
    fetchImage({ action: isPublic ? 'public_image' : 'image', id: ev.id, v: ev.updated_at || '' }, isPublic);
  const fetchExtra = (ev, extra, isPublic) =>
    fetchImage({ action: isPublic ? 'public_extra_image' : 'extra_image', id: ev.id, img: extra.id }, isPublic);

  // Posters are stored as WebP, which some chat apps don't treat as a normal photo: share a JPEG.
  async function posterFile(ev, isPublic) {
    const src = URL.createObjectURL(await fetchPoster(ev, isPublic));
    try {
      const img = new Image();
      img.src = src;
      await img.decode();
      const canvas = document.createElement('canvas');
      canvas.width = img.naturalWidth;
      canvas.height = img.naturalHeight;
      canvas.getContext('2d').drawImage(img, 0, 0);
      const jpeg = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', 0.92));
      if (!jpeg) throw new Error('JPEG conversion failed');
      return new File([jpeg], `afisa-${ev.date}.jpg`, { type: 'image/jpeg' });
    } finally {
      URL.revokeObjectURL(src);
    }
  }

  function downloadFile(file) {
    const url = URL.createObjectURL(file);
    const a = el('a');
    a.href = url;
    a.download = file.name;
    document.body.append(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 10000);
  }

  function icon(label, d) {
    const ns = 'http://www.w3.org/2000/svg';
    const svg = document.createElementNS(ns, 'svg');
    svg.setAttribute('viewBox', '0 0 24 24');
    svg.setAttribute('class', 'icon');
    svg.setAttribute('role', 'img');
    svg.setAttribute('aria-label', label);
    const path = document.createElementNS(ns, 'path');
    path.setAttribute('d', d);
    svg.append(path);
    return svg;
  }
  const shareIcon = () => icon('Κοινοποίηση', 'M21 5a3 3 0 1 1-6 0a3 3 0 1 1 6 0M9 12a3 3 0 1 1-6 0a3 3 0 1 1 6 0M21 19a3 3 0 1 1-6 0a3 3 0 1 1 6 0M8.6 13.5l6.8 4M15.4 6.5l-6.8 4');
  const viewIcon = () => icon('Προβολή', 'M2 12s3.5-7 10-7s10 7 10 7s-3.5 7-10 7s-10-7-10-7zM15 12a3 3 0 1 1-6 0a3 3 0 1 1 6 0');

  // The same eye, crossed out.
  const privateIcon = () => icon('Ιδιωτική εκδήλωση', 'M2 12s3.5-7 10-7s10 7 10 7s-3.5 7-10 7s-10-7-10-7zM15 12a3 3 0 1 1-6 0a3 3 0 1 1 6 0M4 3l16 18');

  // Shares only the poster image, without text or link.
  function posterShareButton(ev, isPublic) {
    const label = 'Αφίσα';
    const btn = el('button', 'btn small secondary with-icon');
    const caption = el('span', '', label);
    btn.append(shareIcon(), caption);
    let pending = null;
    // Browsers allow sharing only right after a tap, so the file is prepared in advance.
    const prepare = () => {
      if (!pending) {
        pending = posterFile(ev, isPublic);
        pending.catch(() => { pending = null; });
      }
      return pending;
    };
    const flash = (text) => {
      caption.textContent = text;
      setTimeout(() => { caption.textContent = label; }, 2500);
    };

    btn.addEventListener('click', async (e) => {
      e.stopPropagation();
      btn.disabled = true;
      caption.textContent = 'Ετοιμασία…';
      try {
        const file = await prepare();
        caption.textContent = label;
        if (navigator.canShare && navigator.canShare({ files: [file] })) {
          await navigator.share({ files: [file] });
        } else {
          downloadFile(file);
          flash('✓ Η αφίσα κατέβηκε');
        }
      } catch (err) {
        if (err.name === 'AbortError') caption.textContent = label; // user cancelled
        else if (err.name === 'NotAllowedError') flash('Έτοιμη, πάτα ξανά'); // the tap expired while loading
        else flash('Αποτυχία, δοκίμασε ξανά');
      } finally {
        btn.disabled = false;
      }
    });
    return { btn, prepare };
  }

  // ---------- Thumbnails ----------
  // Posters need the token header, so they are fetched as blobs, only when a card gets near the screen.
  const thumbLoaders = new WeakMap();
  const thumbObserver = new IntersectionObserver((entries) => {
    entries.forEach((entry) => {
      if (!entry.isIntersecting) return;
      thumbObserver.unobserve(entry.target);
      thumbLoaders.get(entry.target)();
    });
  }, { rootMargin: '300px' });

  function posterThumb(ev, card, isPublic) {
    const btn = el('button', 'thumb loading');
    btn.type = 'button';
    btn.setAttribute('aria-label', 'Προβολή αφίσας');
    const img = el('img');
    img.alt = '';
    btn.append(img);
    btn.addEventListener('click', (e) => { e.stopPropagation(); openImage(() => fetchPoster(ev, isPublic)); });

    const fail = () => { btn.remove(); card.classList.remove('has-thumb'); };
    thumbLoaders.set(btn, async () => {
      try {
        const url = URL.createObjectURL(await fetchPoster(ev, isPublic));
        img.onload = () => { btn.classList.remove('loading'); URL.revokeObjectURL(url); };
        img.onerror = () => { URL.revokeObjectURL(url); fail(); };
        img.src = url;
      } catch (_) {
        fail();
      }
    });
    thumbObserver.observe(btn);
    return btn;
  }

  // Grid with the extra images; they are downloaded only when the details open.
  function extraImages(ev, isPublic) {
    const grid = el('div', 'extras');
    const loaders = (ev.extra_images || []).map((extra) => {
      const item = el('figure', 'extra' + (extra.private ? ' private' : ''));
      const btn = el('button', 'extra-btn loading');
      btn.type = 'button';
      btn.setAttribute('aria-label', 'Προβολή εικόνας');
      const img = el('img');
      img.alt = '';
      btn.append(img);
      btn.addEventListener('click', (e) => { e.stopPropagation(); openImage(() => fetchExtra(ev, extra, isPublic)); });
      item.append(btn);
      // The server sends the "private" flag only to admins: friends see no label at all.
      if ('private' in extra) item.append(el('figcaption', '', extra.private ? '🔒 Ιδιωτική' : 'Δημόσια'));
      grid.append(item);
      return async () => {
        try {
          const url = URL.createObjectURL(await fetchExtra(ev, extra, isPublic));
          img.onload = () => { btn.classList.remove('loading'); URL.revokeObjectURL(url); };
          img.onerror = () => { URL.revokeObjectURL(url); item.remove(); };
          img.src = url;
        } catch (_) {
          item.remove();
        }
      };
    });
    let loaded = false;
    return {
      grid: loaders.length ? grid : null,
      load: () => {
        if (loaded) return;
        loaded = true;
        loaders.forEach((run) => run());
      },
    };
  }

  function eventCard(ev, today, opts = {}) {
    const d = toDate(ev.date);
    const card = el('article', 'event' + (ev.date === today ? ' today' : ''));

    const badge = el('div', 'badge');
    badge.append(el('span', 'wd', fmt({ weekday: 'short' }).format(d)));
    badge.append(el('span', 'day', String(d.getDate())));
    badge.append(el('span', 'mon', fmt({ month: 'short' }).format(d)));

    const body = el('div', 'body');
    if (ev.date === today) body.append(el('span', 'pill', 'ΣΗΜΕΡΑ'));
    // Only admins ever receive private events.
    if (ev.private) {
      const pill = el('span', 'pill private');
      pill.title = 'Τη βλέπεις μόνο εσύ (admin)';
      pill.append(privateIcon(), el('span', '', 'ΙΔΙΩΤΙΚΗ'));
      body.append(pill);
    }
    body.append(el('h3', 'title', ev.title || 'Εκδήλωση'));
    const meta = [ev.time, ev.location].filter(Boolean).join(' · ');
    if (meta) body.append(el('p', 'meta', meta));
    if (ev.price) body.append(el('p', 'price', ev.price));

    const details = el('div', 'details');
    details.hidden = true;
    const full = fmt({ weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' }).format(d);
    const phone = ev.phone ? (ev.phone.match(/[+\d][\d\s-]{6,}/) || [''])[0].replace(/[\s-]/g, '') : '';
    [
      detailRow('Ημερομηνία', full + (ev.time ? ', ' + ev.time : '')),
      detailRow('Τοποθεσία', ev.location, ev.location ? 'https://www.google.com/maps/search/?api=1&query=' + encodeURIComponent(ev.location) : null),
      detailRow('Τιμή', ev.price),
      detailRow('Καλλιτέχνες', ev.artists),
      detailRow('Τηλέφωνο', ev.phone, phone ? 'tel:' + phone : null),
      detailRow('Σημειώσεις', ev.notes),
      detailRow('🔒 Ιδιωτικές σημειώσεις', ev.private_notes),
    ].forEach((r) => r && details.append(r));

    const extras = extraImages(ev, opts.isPublic);
    if (extras.grid) details.append(extras.grid);

    const actions = el('div', 'actions');
    let preparePoster = () => {};
    if (ev.image) {
      const btn = el('button', 'btn small with-icon');
      btn.append(viewIcon(), el('span', '', 'Αφίσα'));
      btn.addEventListener('click', (e) => { e.stopPropagation(); openImage(() => fetchPoster(ev, opts.isPublic)); });
      const posterShare = posterShareButton(ev, opts.isPublic);
      preparePoster = () => { posterShare.prepare().catch(() => {}); };
      actions.append(btn, posterShare.btn);
    }
    // The public link of a private event does not work, so it is not offered.
    if (!ev.private) {
      const shareBtn = el('button', 'btn small secondary with-icon');
      const shareCaption = el('span', '', 'URL');
      shareBtn.append(shareIcon(), shareCaption);
      shareBtn.addEventListener('click', (e) => { e.stopPropagation(); shareEvent(ev, shareCaption); });
      actions.append(shareBtn);
    }
    details.append(actions);

    card.append(badge, body);
    if (ev.image) {
      card.classList.add('has-thumb');
      card.append(posterThumb(ev, card, opts.isPublic));
    }
    card.append(details);
    if (opts.expanded) {
      details.hidden = false;
      card.classList.add('open', 'static');
      preparePoster();
      extras.load();
    } else {
      card.addEventListener('click', () => {
        details.hidden = !details.hidden;
        card.classList.toggle('open', !details.hidden);
        if (!details.hidden) {
          preparePoster();
          extras.load();
        }
      });
    }
    return card;
  }

  // ---------- Rendering ----------
  async function load() {
    const list = $('list');
    const status = $('status');
    list.replaceChildren();
    status.textContent = 'Φόρτωση…';

    try {
      const today = todayStr();
      const thisYear = new Date().getFullYear();
      let years;
      if (view === 'upcoming') {
        years = [thisYear, thisYear + 1];
      } else {
        years = (await api({ action: 'years' })).years.filter((y) => y <= thisYear).reverse();
      }

      const results = await Promise.all(years.map((y) => api({ action: 'events', year: y })));
      let events = results.flatMap((r) => r.events);
      const key = (e) => e.date + ' ' + (e.time || '');

      if (view === 'upcoming') {
        events = events.filter((e) => e.date >= today).sort((a, b) => key(a).localeCompare(key(b)));
      } else {
        events = events.filter((e) => e.date < today).sort((a, b) => key(b).localeCompare(key(a)));
      }

      status.textContent = events.length ? '' : (view === 'upcoming' ? 'Δεν υπάρχουν προσεχείς εκδηλώσεις.' : 'Δεν υπάρχουν περασμένες εκδηλώσεις.');

      let currentMonth = '';
      for (const ev of events) {
        const month = ev.date.slice(0, 7);
        if (month !== currentMonth) {
          currentMonth = month;
          list.append(el('h2', 'month', monthTitle(toDate(ev.date))));
        }
        list.append(eventCard(ev, today));
      }
    } catch (err) {
      if (err.status === 401) return logout('Το token δεν είναι πλέον έγκυρο.');
      status.textContent = 'Σφάλμα: ' + err.message;
    }
  }

  // ---------- Image popup (poster and extra images) ----------
  async function openImage(fetchBlob) {
    const box = $('poster');
    const img = $('poster-img');
    const loading = $('poster-loading');
    img.removeAttribute('src');
    loading.textContent = 'Φόρτωση…';
    loading.hidden = false;
    box.hidden = false;
    document.body.classList.add('no-scroll');

    try {
      const blob = await fetchBlob();
      if (posterUrl) URL.revokeObjectURL(posterUrl);
      posterUrl = URL.createObjectURL(blob);
      img.src = posterUrl;
      loading.hidden = true;
    } catch (err) {
      loading.textContent = 'Αποτυχία φόρτωσης εικόνας';
    }
  }

  function closePoster() {
    $('poster').hidden = true;
    document.body.classList.remove('no-scroll');
  }

  // ---------- Auth ----------
  function showApp() {
    $('login').hidden = true;
    $('app').hidden = false;
    $('logout').hidden = false;
    load();
  }

  function logout(message) {
    token = '';
    localStorage.removeItem(TOKEN_KEY);
    // Drop a token link from the address bar, otherwise a reload would log in again.
    if (urlToken) history.replaceState(null, '', location.pathname);
    $('app').hidden = true;
    $('logout').hidden = true;
    $('login').hidden = false;
    const errBox = $('login-error');
    errBox.textContent = message || '';
    errBox.hidden = !message;
  }

  $('login-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    token = $('token').value.trim();
    try {
      await api({ action: 'ping' });
      localStorage.setItem(TOKEN_KEY, token);
      $('token').value = '';
      showApp();
    } catch (err) {
      logout(err.status === 401 ? 'Λάθος token.' : 'Σφάλμα: ' + err.message);
    }
  });

  $('logout').addEventListener('click', () => logout());

  document.querySelectorAll('.tab').forEach((btn) => btn.addEventListener('click', () => {
    document.querySelectorAll('.tab').forEach((b) => b.classList.toggle('active', b === btn));
    view = btn.dataset.view;
    load();
  }));

  $('poster-close').addEventListener('click', closePoster);
  $('poster').addEventListener('click', (e) => { if (e.target === $('poster')) closePoster(); });
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape') closePoster(); });

  // Public page of one shared event (index.php?e=ID): no login needed.
  function showShared(ev) {
    $('login').hidden = true;
    $('app').hidden = true;
    $('logout').hidden = true;
    const box = $('shared');
    box.hidden = false;
    box.replaceChildren();
    if (!ev) {
      box.append(el('p', 'status', 'Η εκδήλωση δεν βρέθηκε ή έχει διαγραφεί.'));
    } else {
      box.append(eventCard(ev, todayStr(), { isPublic: true, expanded: true }));
    }
    if (token) {
      const all = el('a', 'link', '← Όλες οι εκδηλώσεις');
      all.href = location.pathname;
      box.append(all);
    }
  }

  const sharedNode = document.getElementById('shared-event');
  if (sharedNode) {
    showShared(JSON.parse(sharedNode.textContent || 'null'));
  } else if (token) {
    showApp();
  } else {
    logout();
  }
})();
