// Checks encore.js against the stand-in page in a desktop browser. Run: node ci/js-test.mjs
import { createRequire } from 'module';
import fs from 'fs';
const { chromium } = createRequire(process.env.PW || import.meta.url)('playwright');
const root = new URL('..', import.meta.url).pathname, read = f => fs.readFileSync(root + f, 'utf8');
const b = await chromium.launch({ channel: process.env.CI ? undefined : 'chromium', args: ['--autoplay-policy=no-user-gesture-required'] });
let bad = 0;
const ok = (n, v, x = '') => { console.log((v ? 'ok   ' : 'FAIL ') + n, v ? '' : x); if (!v) bad++; };
for (const session of [false, true]) {
  const p = await (await b.newContext({ viewport: { width: 360, height: 780 }, isMobile: true, hasTouch: true })).newPage(), got = [];
  p.on('pageerror', e => ok('no page errors', false, e.message));
  await p.route('**/*', r => r.fulfill({ contentType: 'text/html', body: read('app/src/trial/assets/site.html') }));
  await p.exposeFunction('_got', s => got.push(JSON.parse(s)));
  await p.addInitScript(({ session, code }) => {
    if (!session) delete Navigator.prototype.mediaSession;
    window.encoreNative = { postMessage: s => window._got(s) };
    (0, eval)(code);
  }, { session, code: read('app/src/main/assets/encore.js') });
  const last = () => got.filter(m => m.t === 'state').at(-1) || {}, wait = ms => p.waitForTimeout(ms), cmd = (c, a) => p.evaluate(([c, a]) => __encore.cmd(c, a), [c, a]);
  const tag = session ? ' [own session]' : ' [no session]';
  await p.goto('https://encore.test/'); await wait(500);
  ok('page is drawn 600 wide' + tag, await p.evaluate(() => innerWidth) === 600, await p.evaluate(() => innerWidth));
  await p.click('[data-i="0"]'); await wait(900);
  ok('hears the song' + tag, last().playing && last().title === 'First Light' && last().artist === 'The Stand-ins', JSON.stringify(last()));
  await cmd('pause'); await wait(900); ok('pause' + tag, last().playing === false, JSON.stringify(last()));
  await cmd('play'); await wait(900); ok('play' + tag, last().playing === true);
  await cmd('next'); await wait(900); ok('next moves one song' + tag, last().title === 'Second Wind', last().title);
  await cmd('prev'); await wait(900); ok('previous' + tag, last().title === 'First Light', last().title);
  await cmd('seek', 8000); await wait(1000); ok('seek' + tag, last().pos >= 8000, last().pos);
  const h = () => p.textContent('h1');
  await p.evaluate(() => __encore.go('/my/library', 'TopNavBar_LibraryTab')); await wait(100); ok('library tab' + tag, await h() === 'Library shelf');
  await p.evaluate(() => __encore.go('/new', null)); await wait(100); ok('new music' + tag, await h() === 'New music shelf');
  await p.evaluate(() => __encore.go('/search/daft%20punk', null)); await wait(100); ok('search' + tag, await h() === 'Results for daft punk', await h());
  ok('song kept playing while moving' + tag, last().playing === true);
  await wait(5500); ok('next song starts by itself' + tag, last().title === 'Second Wind', last().title);
  await p.evaluate(() => __encore.go('/unknown', null)); await wait(2900);
  ok('says so when a page will not open' + tag, got.some(m => m.t === 'stuck' && m.path === '/unknown') && new URL(p.url()).pathname !== '/unknown', p.url());
  await p.evaluate(() => __encore.width(900)); await wait(300); ok('page size changes' + tag, await p.evaluate(() => innerWidth) === 900);
  await p.evaluate(() => __encore.check()); await wait(500); const c = got.find(m => m.t === 'check'); ok('check answers' + tag, c && c.best > 5 && c.signed === false, JSON.stringify(c));
  if (session) { const n = got.length; await cmd('pause'); await wait(4500); ok('quiet when nothing changes', got.length - n < 6, got.length - n); }
}
await b.close();
process.exit(bad ? 1 : 0);
