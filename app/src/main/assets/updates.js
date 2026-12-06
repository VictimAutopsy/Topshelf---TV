/* TopShelf updates and diagnostic reports through your private GitHub repository.
   With an access token (limited to that one repository) TopShelf:
   - checks for a newer version a little after starting and every few hours, and installs it when
     you choose (Android shows one confirmation);
   - uploads each diagnostic report there automatically.
   The token is typed on the phone (Settings → TopShelf updates) and sent to the TV over the link. */

const UPD = { info: {}, latest: null, manual: false, notified: readJSON('updNotified', 0), lastCheck: 0,
  asked: readJSON('updAsked', null), pending: null };

function updInfo() { try { UPD.info = JSON.parse(B.updInfo ? B.updInfo() : '{}') || {}; } catch (e) { UPD.info = {}; } return UPD.info; }
function updReady() { return !!(B.updInfo && updInfo().token); }

function updCheck(manual) {
  if (!updReady()) { if (manual) updSetupSheet(); return; }
  UPD.manual = !!manual;
  UPD.lastCheck = Date.now();
  if (manual) toast('Checking for updates…');
  B.updCheck();
}
function updInstall() {
  if (!UPD.latest || !UPD.latest.newer) return updCheck(true);
  toast(`Getting TopShelf ${UPD.latest.name || ''}…`);
  B.updInstall(UPD.latest.apk || 'TopShelf.apk');
}

window.tsUpdate = (state, pct, msg) => {
  if (state === 'check') {
    let r = {}; try { r = JSON.parse(msg); } catch (e) {}
    if (!r.ok) { if (UPD.manual) toast(`Couldn't check for updates: ${r.error || 'no answer'}`); UPD.manual = false; return; }
    UPD.latest = r;
    if (!r.newer) UPD.pending = null;
    if (r.newer) {
      if (UPD.manual && IS_TV) updAsk(r);
      else if (!IS_TV) {
        if (UPD.manual || UPD.notified !== r.code) { UPD.notified = r.code; writeJSON('updNotified', r.code); toast(`TopShelf ${r.name} is ready to install — Settings → TopShelf updates`); }
      } else { UPD.pending = r; updOffer(); }
    } else if (UPD.manual) toast(`TopShelf is up to date (${(B.getVersion && B.getVersion()) || ''})`);
    UPD.manual = false;
    if (mode === 'settings' && typeof drawSettings === 'function') drawSettings();
  } else if (state === 'download') {
    toast(`Downloading the update… ${pct}%`);
  } else if (state === 'install') {
    toast('Installing — confirm on the screen that appears');
  } else if (state === 'permission') {
    sheetOpen('One-time permission', `<p class="shsm">Android needs your OK for TopShelf to install its own updates. In the screen that just opened, turn on <b>TopShelf</b>, then come back and choose Install again.</p>`,
      [['Install again', updInstall], ['Open that screen', () => B.updPermission()], ['Later', null]]);
  } else if (state === 'error') {
    toast(`Update didn't finish: ${msg}`);
  } else if (state === 'uploaded') {
    if (UPD.uploadNote) toast('Report sent to Claude');
    UPD.uploadNote = false;
  } else if (state === 'uploadError') {
    toast(`Couldn't send the report: ${msg}`);
  }
};

/* On the TV a new version is asked about when it's a good moment (Home, Movies or TV Shows, nothing playing,
   the remote left alone a few seconds), not just once when the check happens: that was usually while watching,
   so it only showed a passing message and never asked. "Later" (or Back) asks again a day later. */
function updAsk(r) {
  UPD.pending = null;
  UPD.asked = { code: r.code, at: Date.now() }; writeJSON('updAsked', UPD.asked);
  UPD.notified = r.code; writeJSON('updNotified', r.code);
  sheetOpen(`TopShelf ${r.name} is ready`, `<p class="shsm">${esc(r.notes || 'A new version is waiting.')}</p><p class="shsm">Installing takes about half a minute; TopShelf opens again when it's done (if it doesn't, press Home).</p>`,
    [['Install now', updInstall], ['Later', null]]);
}
function updOffer() {
  const r = UPD.pending;
  if (!r || !IS_TV) return;
  const a = UPD.asked;
  if (a && a.code === r.code && Date.now() - a.at < 20 * 3600000) return;     // asked about this one less than a day ago
  if (mode !== 'grid' || tab !== 'home' || document.hidden) return;
  if (typeof saverOn === 'function' && saverOn()) return;
  let ok = false;
  try { ok = B.updAskOk ? !!B.updAskOk() : !(B.isWatching && B.isWatching()); } catch (e) {}
  if (ok) updAsk(r);
}

function updSetupSheet() {
  sheetOpen('TopShelf updates', IS_TV
    ? `<p class="shsm">Updates and reports go through your private GitHub repository <b>${esc(updInfo().repo || '')}</b>. On your phone, open TopShelf → Settings → <b>Updates access token</b>, paste the token, and it's sent to this TV.</p>`
    : `<p class="shsm">On github.com: Settings → Developer settings → Personal access tokens → <b>Fine-grained tokens</b> → Generate new token. Repository access: <b>Only select repositories</b> → <b>${esc(updInfo().repo || '')}</b>. Permissions → Repository permissions → <b>Contents: Read and write</b>. Generate, copy it, then paste it into Settings → <b>Updates access token</b> here.</p>`,
    [['OK', null]]);
}

/* save the token here and, from the phone, on the TV too */
async function updSetToken(v) {
  const t = String(v || '').trim();
  // (an empty box never removes the token: that has its own setting, so backing out the wrong way can't break updates)
  if (!t) return toast(updInfo().token ? 'Nothing typed, so your token is unchanged' : 'No token typed');
  B.updSetToken(t, null);
  if (!IS_TV && typeof lkOn === 'function' && lkOn()) {
    const r = await lkSend({ type: 'ghtoken', token: t });
    toast(r ? `Token saved here and on ${lkTvName()}` : 'Token saved on this phone (the TV didn\'t answer)');
  } else toast('Token saved');
  setTimeout(() => updCheck(true), 600);
}
function updRemoveToken() {
  if (!updInfo().token) return toast('There\'s no token saved');
  sheetOpen('Remove the updates access token?', `<p class="shsm">${IS_TV ? 'This TV' : 'This phone'} won't be able to fetch updates or send reports until a token is pasted in again.${IS_TV ? '' : ' The token on your TV stays as it is.'}</p>`,
    [['Remove', () => { B.updSetToken('', null); toast('Updates access token removed'); if (typeof refreshSettings === 'function') refreshSettings(); }], ['Cancel', null]]);
}
function updLinkCmd(c) {
  if (!c.token) return '';
  B.updSetToken(String(c.token).trim(), null);
  toast('Updates access token received from your phone');
  setTimeout(() => updCheck(true), 800);
  return JSON.stringify({ ok: true });
}

/* reports: every diagnostic is also uploaded */
function updUploadReport(rep, by) {
  if (!rep || !updReady()) return;
  const stamp = new Date().toISOString().slice(0, 16).replace(/[:T]/g, '-');
  const ver = rep.version || 'dev';
  UPD.uploadNote = true;
  B.updUpload(`reports/${stamp}-${ver}-${IS_TV ? 'tv' : 'phone'}.json`, JSON.stringify(rep, null, 1), `Diagnostic ${ver} (${by || (IS_TV ? 'TV' : 'phone')})`);
}
(function () {
  if (typeof diagRun !== 'function') return;
  const run0 = diagRun;
  diagRun = async function (...a) { const r = await run0.apply(this, a); try { updUploadReport(r); } catch (e) {} return r; };
})();

/* check a little after start, then every few hours */
setTimeout(() => updCheck(false), 25000);
try { if (window.TopShelf && TopShelf.pageAlive && typeof S !== 'undefined' && typeof openSettings === 'function') TopShelf.pageAlive(); } catch (e) {}
setInterval(() => { if (Date.now() - UPD.lastCheck > 4 * 3600000) updCheck(false); }, 15 * 60000);
setInterval(() => { if (UPD.pending) updOffer(); }, 3000);
