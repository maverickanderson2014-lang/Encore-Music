# Encore

A tiny Android app that opens your own Amazon Music through Amazon's own web player.

**Install:** open [Encore.apk](https://github.com/maverickanderson2014-lang/Encore-Music/releases/latest/download/Encore.apk) on your phone.

- **Home, New, Library, Search** at the bottom, and lock-screen and headphone controls.
- You sign in on Amazon's page. Encore never reads or saves your password.
- Amazon's player does the playing, so your plan's limits, ads and copy protection stay exactly as they are.
- No downloads for offline listening, because Amazon's web player doesn't have them.

Encore isn't made by or connected to Amazon.

## For whoever works on it next

- `app/src/main/assets/encore.js` talks to the page. If Amazon changes its page, fix the names in `BAR` and the tab ids in `MainActivity.bottomBar`.
- The `trial` build is the same code with a stand-in page. Tests use only that and never open Amazon.
- `build.yml` builds an unsigned app and tests it. The app is signed off GitHub, because the signing key isn't in this public repository. The signed file goes in `dist/`, and `release.yml` publishes it.
