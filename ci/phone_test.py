"""Drives the test build on a simulated phone. The test build only opens its own stand-in page."""
import json, re, subprocess, sys, time, os
APP = 'app.encore.player.trial'
os.makedirs('shots', exist_ok=True)
bad = []

def sh(c, t=60):
    return subprocess.run(['adb'] + c, capture_output=True, timeout=t).stdout.decode('utf8', 'ignore')
def shell(c): return sh(['shell', c])
def ok(n, v, x=''):
    print(('ok    ' if v else 'FAIL  ') + n + ('' if v else '   ' + str(x)[:600]), flush=True)
    if not v: bad.append(n)
def shot(n):
    open(f'shots/{n}.png', 'wb').write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True, timeout=60).stdout)
def tree():
    shell('uiautomator dump /sdcard/u.xml'); return shell('cat /sdcard/u.xml')
def tap(name, tries=8):
    for _ in range(tries):
        for n in re.findall(r'<node [^>]+>', tree()):
            if f'text="{name}"'.lower() in n.lower() or f'content-desc="{name}"'.lower() in n.lower():
                x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())
                if x2 > x1 and y2 > y1:
                    shell(f'input tap {(x1 + x2) // 2} {(y1 + y2) // 2}'); return True
        time.sleep(1)
    print('      not on screen:', name); return False
def says(t, tries=1):
    for i in range(tries):
        if t in tree(): return True
        if i < tries - 1: time.sleep(2)
    return False
def states():
    out = []
    for l in sh(['logcat', '-d', '-s', 'ENCORE:I', '-v', 'raw']).splitlines():
        if l.startswith('{'): out.append(json.loads(l))
    return out
def now(): return ([s for s in states() if s['t'] == 'state'] or [{}])[-1]

shell('settings put global window_animation_scale 0')
shell('input keyevent 82')
ok('installs', 'Success' in sh(['install', '-r', 'trial.apk'], 180))
shell(f'am start -W -n {APP}/app.encore.player.MainActivity'); time.sleep(4)
shot('1-welcome')
ok('Start button', tap('Start')); time.sleep(6)
shot('2-home')
ok('plays a song', tap('Play First Light')); time.sleep(3)
ok('app hears the song', now().get('playing') is True, now())
shot('3-playing')
ms = shell('dumpsys media_session')
ok('lock-screen controls exist', APP in ms and 'First Light' in ms, ms[-600:])
sv = shell(f'dumpsys activity services {APP}')
ok('Android knows music is playing', 'isForeground=true' in sv, sv[-600:])
foc = shell('dumpsys audio')
f = foc[foc.find('Audio Focus stack'):][:700]
print('      audio focus:', ' | '.join(f.split('\n')[:5]))

shell('input keyevent 3'); time.sleep(1); shell('input keyevent 223')
seen = set(); t0 = time.time()
while time.time() - t0 < 50: seen.add(now().get('title')); time.sleep(4)
ok('screen is off', 'Asleep' in shell('dumpsys power | grep mWakefulness=') or 'Dozing' in shell('dumpsys power | grep mWakefulness='))
ok('keeps going to the next songs with the screen off', len(seen) >= 4 and now().get('playing'), seen)
before = now()['title']; shell('cmd media_session dispatch next'); time.sleep(3)
ok('Next works with the screen off', now()['title'] != before or now()['pos'] < 4000, now())
shell('cmd media_session dispatch pause'); time.sleep(3)
ok('Pause works with the screen off', now()['playing'] is False, now())
shell('cmd media_session dispatch play'); time.sleep(3)
ok('Play works with the screen off', now()['playing'] is True, now())

shell('input keyevent 224'); shell('wm dismiss-keyguard'); time.sleep(1)
shell('cmd statusbar expand-notifications'); time.sleep(3); shot('4-controls'); shell('cmd statusbar collapse'); time.sleep(1)
shell(f'am start -W -n {APP}/app.encore.player.MainActivity'); time.sleep(2)
tap('New'); time.sleep(2); ok('New opens while a song plays', says('New music shelf', 6) and now()['playing'])
shot('5-new')
tap('Library'); time.sleep(2); ok('Library opens while a song plays', says('Library shelf', 6) and now()['playing'])
tap('Search'); time.sleep(2); shell('input text jazz'); time.sleep(1); shot('6-search'); shell('input keyevent 66'); time.sleep(3)
ok('Search opens while a song plays', says('Results for jazz', 6) and now()['playing'])
tap('More'); time.sleep(2); shot('7-more')
tap('Check the player'); time.sleep(4); shot('8-check')
c = ([s for s in states() if s['t'] == 'check'] or [{}])[-1]
ok('player check answers', bool(c), states()[-3:]); print('      check:', c)
ok('copy-protected songs are allowed by the web engine', c.get('drm') is True, c)
ok('closes the check', tap('Done')); time.sleep(1)
tap('More'); time.sleep(1); ok('page size button', tap('Big')); time.sleep(2); shot('9-big')
ok('page size change keeps the song', now()['playing'] is True, now())
shell('input keyevent 4'); time.sleep(1); shell('input keyevent 4'); time.sleep(1)
ok('Back does not stop the song', now()['playing'] is True, now())
shell(f'cmd media_session dispatch pause'); time.sleep(2)
shell(f'am force-stop {APP}'); shell(f'am start -W -n {APP}/app.encore.player.MainActivity'); time.sleep(4)
ok('second start goes straight to the page', says('Home shelf', 10), re.findall(r'(?:text|content-desc)="([^"]+)"', tree()))
shot('10-second-start')
crash = sh(['logcat', '-d', '-b', 'crash'])
ok('no crash', 'app.encore' not in crash, crash[-1500:])

# The real build: open it, look at the welcome screen, and stop there, so Amazon is never opened from here.
ok('real build installs', 'Success' in sh(['install', '-r', 'release-check.apk'], 180))
shell('am start -W -n app.encore.player/app.encore.player.MainActivity'); time.sleep(4)
ok('real build shows its welcome screen', says('Start', 6)); shot('11-real-welcome')
print(shell('dumpsys package com.google.android.webview | grep versionName | head -2'))
print('FAILED: ' + ', '.join(bad) if bad else 'ALL PASSED')
sys.exit(1 if bad else 0)
