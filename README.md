<div align="center">

<img src="docs/icon.svg" width="112" alt="Ark browser icon" />

# Ark: a fast, private Android browser with the Arc layout

**An Arc Search–style web browser for Android, built on Firefox's GeckoView engine, in Material 3 Expressive.**
Built-in ad blocker, Firefox add-ons, AI summaries, spaces, profiles and installable web apps. No ads, no tracking, no account.

<a href="https://github.com/visiuun/ark-browser/releases/latest/download/Ark.apk">
  <img src="https://img.shields.io/badge/Download-APK-white?style=for-the-badge&logo=android&logoColor=black&labelColor=white&color=black" alt="Download the Ark browser APK for Android">
</a>

<br><br>

<img src="https://img.shields.io/github/v/release/visiuun/ark-browser?style=flat-square&color=8E3F63&label=release" alt="Latest release">
<img src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+">
<img src="https://img.shields.io/badge/engine-GeckoView%20(Firefox)-ff7139?style=flat-square&logo=firefox&logoColor=white" alt="GeckoView (Firefox engine)">
<img src="https://img.shields.io/badge/license-PolyForm%20Noncommercial%20%2B%20credit-black?style=flat-square" alt="PolyForm Noncommercial 1.0.0 + Ark terms">
<img src="https://img.shields.io/badge/written%20in-Kotlin%20%2B%20Compose-black?style=flat-square" alt="Kotlin + Jetpack Compose">

</div>

<br>

<img src="docs/screenshots/hero.png" alt="Ark browser for Android in OLED black: home screen with weather and pins, a web page, the Arc-style menu, settings with profiles and accent colours, and the card tab switcher" width="100%" />

**Contents:** [At a glance](#at-a-glance) · [Features](#features) · [The layout](#the-layout) · [Everything works](#everything-works) · [AI](#ai-summaries-and-browse-for-me) · [Spaces and profiles](#spaces-and-profiles) · [Web apps](#installable-web-apps) · [Privacy](#privacy) · [FAQ](#faq) · [Build](#build) · [License](#license)

## At a glance

```text
Problem    Arc Search on Android has the nicest layout of any mobile browser, and it's broken.
           It supports almost nothing: no location, no file uploads, no extensions, no downloads
           worth the name. The one browser that feels right doesn't actually work.

Ark        The same layout, rebuilt on Mozilla's GeckoView, the real Firefox engine. The menu,
           the tab bar and the new-tab sheet match Arc's shape and gestures, but location, camera,
           microphone, downloads, notifications, file pickers, web apps and Firefox add-ons all
           work. Material 3 Expressive throughout, with a true-black OLED mode.

Setup      Install Ark.apk and open it. Optionally set it as your default browser from Settings.
           That's it: no account, no setup, no Google Play Services.
```

## Features

| | |
|---|---|
| **Arc-style layout** | Three-button bottom bar, swipe between tabs, card tab switcher, full-screen search |
| **Firefox engine** | GeckoView, the engine inside Firefox for Android, kept up to date |
| **Ad blocker** | uBlock Origin built in and on from the first launch |
| **Firefox add-ons** | Search addons.mozilla.org inside Ark, see what an add-on can do before adding it, and open its panel from the menu |
| **AI, your choice** | Summaries and *Browse for me* answers with sources; free by default, or your own OpenAI, Gemini, Claude or OpenRouter key |
| **Spaces** | Up to five named, coloured groups of tabs, each with its own pins |
| **Profiles** | Separate tabs, history, cookies and sign-ins for work, home, school…, each with an optional lock |
| **Languages** | 17 languages. Ark follows your phone's language, or pick one in Settings › Appearance |
| **Web apps** | Install sites as apps with their own icon and window |
| **Reader tools** | Reading mode, Listen (read aloud), hide elements for good, translate on device |
| **Themes** | Material You or any accent colour, adjustable interface size and corners, OLED black, dark mode for every site |
| **Privacy** | Tracking protection, HTTPS-only, Global Privacy Control, DNS over HTTPS, forget-on-close, app lock, profile locks |
| **Encrypted backup** | Everything important in one password-protected file |
| **Widgets** | A search bar and your pinned sites on the home screen |

## The layout

The chrome is deliberately identical to Arc Search: a three-button bottom bar (tabs · new tab · menu), the same rounded menu sheet that slides up with a URL pill and a row of big action tiles, and the same full-screen new-tab search with pinned sites. The difference is underneath: it's a full browser.

- **Bottom bar**: tap for tabs, new tab and the menu. Swipe up for the menu, swipe left/right to flick between tabs, long-press for a private tab. Optionally slides out of the way while you scroll down a page and comes back when you scroll up (Settings › Appearance). What each swipe and long-press does can be changed in Settings › Menu & gestures.
- **Menu sheet**: Summarize · Pin · Find · Share across the top, then Translate, Zoom, Desktop Site and Site Settings. Scroll down (or tap **More**) for History, Downloads, Add-ons, Settings, Private, Install (or Home screen), PDF, Print, Reader, Hide, Duplicate and Reopen, and a button for each add-on that opens its panel. Hold the reload button to reload without the cache; hold the link button to copy the address without its tracking tags. Settings › Customise menu moves or removes any of them.
- **Tab switcher**: a swipeable card deck with page previews, plus a grid view, a search across open tabs, your spaces along the top, a button that reopens the tab you just closed, and a separate private space. Show tabs as cards, a grid or a compact list, grouped by site if you like. Hold a tab to pin it (Clear leaves pinned tabs alone), bookmark it, move it or close its neighbours. Its controls can sit at the bottom, within reach of your thumb.
- **One field**: type an address or a few words. Ark finishes addresses from your own history as you type, and offers open tabs, history, suggestions and *Browse for me* underneath.

## Everything works

Because Ark runs on GeckoView, the things Arc can't do are just... there:

| | |
|---|---|
| **Location** | Real GPS and network location, with a proper Android permission prompt |
| **Camera & mic** | `getUserMedia` for calls, QR scanners and voice |
| **Downloads** | Progress notifications, saved to your Downloads folder; pause, resume and retry, even after Android closes Ark |
| **File uploads** | File picker and direct camera capture for `<input type=file>` |
| **Firefox add-ons** | Search addons.mozilla.org in Ark, see each add-on's permissions in plain words before adding it, update it, and choose whether it runs in private tabs. Each add-on's toolbar button sits at the bottom of the menu: tap it to open the add-on's panel (uBlock Origin's power switch, element picker and zapper, Dark Reader's sliders) |
| **Web apps** | Install any site with a web app manifest as an app with its own icon, window and splash screen |
| **Notifications** | Web push and the Web Notifications API as real Android notifications |
| **The rest** | WebAuthn/passkeys, password manager and autofill, fullscreen video, picture-in-picture, print, share |

## Built-in ad blocker

[uBlock Origin](https://github.com/gorhill/uBlock) ships inside the app and turns itself on the first time you launch. It blocks ads, trackers, malware domains and annoyances out of the box, works in private tabs, and keeps its filter lists up to date. Turn it off or open its dashboard from **Settings › Ad blocker**. Its panel, with the per-site power switch, the element picker and the zapper, opens from the **uBlock Origin** button at the bottom of the menu.

## AI summaries and Browse for me

- **Summarize**: a real AI summary of any article, with a one-line TL;DR, the key points with the names, numbers and dates that matter, and topics. Prefer to keep everything local? Turn AI off and Ark picks the key sentences on your device instead.
- **Browse for me**: type a question and tap *Browse for me* (or the **Browse** button beside a suggestion). Ark searches DuckDuckGo, reads the top pages, and writes one short answer with numbered, tappable sources. You see each page being read, and can cancel or retry.
- **Your provider, or none**: free [Pollinations](https://pollinations.ai) by default (open source, no account, no key). Or pick OpenAI, Google Gemini, Claude (Anthropic), OpenRouter or any OpenAI-compatible server in **Settings › AI** and paste your key; it stays on your phone, encrypted with the Android Keystore.

AI only runs when you tap it, and never in private tabs.

## Spaces and profiles

- **Spaces**: up to five named, coloured groups of tabs (Work, Shopping, a trip…), with an optional emoji from your phone's own keyboard. Pick one at the top of the tab switcher; new tabs and pins go into it, and **All** shows everything. Tap a tab's space badge to move it. Spaces stay on your phone and never apply to private tabs.
- **Profiles**: up to five, from the top of **Settings**. Each has its own open tabs, history, cookies, site storage and website permissions, so being signed in to a site in one profile doesn't sign you in in another. Your settings, saved passwords, pins and spaces are shared. Give each one a colour and a picture of your choice: the first letter of its name, an emoji or symbol from your keyboard, or a photo from your gallery. Deleting a profile erases its data.
- **Profile lock**: edit a profile and turn on **Lock this profile** to open it with your fingerprint, face or screen lock. It locks again when you leave Ark or switch to another profile, and the lock screen lets you open a different profile instead. Deleting a locked profile, or putting it in a backup, asks for the same check.

## Installable web apps

When a site has a web app manifest, the menu offers **Install** instead of the plain home-screen shortcut. The app gets its own launcher icon, its own window and entry in Recents, the site's colours and a splash screen while it starts, and its own back history. Links that leave the app open in Ark, and an **Open in Ark** button is always one tap away. Web apps that accept shared text appear in Android's share sheet. Manage them in **Settings › Installed web apps**.

## Reader tools

- **Reading mode**: the article alone, in Ark's own colours, with the text size you like. Menu › More › Reader; Back or the × leaves it.
- **Listen**: in reading mode, tap **Listen** to have the article read aloud with your phone's own text-to-speech voice. Lock-screen, notification, headset and watch controls work; it pauses for calls and other audio and stops when you leave the page.
- **Hide anything, for good**: Menu › More › Hide, tap a cookie banner, a newsletter box or a rail of "related" links, check the outline (Wider selects more), then Hide. It stays hidden on that site on every later visit, before the page draws. Site Settings shows what is hidden and brings it back.
- **Reopen and duplicate**: a closed tab comes back with its back/forward history, from the Undo note, the tab switcher, Menu › More › Reopen, or the Recently closed list in History. Duplicate opens a second tab on the same page with the same history.
- **Bookmarks and reading list**: Menu › More › Add to… keeps a page in a bookmark folder or on your reading list. Both are searchable, show up while you type in Search, and bookmarks import from and export to the bookmarks file every other browser uses.
- **Lock to one tab**: Menu › More › Lock tab before you hand someone your phone. Only that page works until you unlock Ark with your fingerprint, face or screen lock.
- **Exit & clear**: Menu › More closes every tab, erases history, cookies and site data, and quits. Bookmarks stay.
- **Fewer distractions**: on YouTube, Site Settings can hide Shorts, recommendations, comments or thumbnails. Settings › Block cookie banners turns on a cookie notice list in uBlock Origin, and Settings › Show AI features removes Summarize and Browse for me completely.
- **Translate**: full-page translation using Firefox's on-device translation engine. The page never leaves your phone; language models download once.
- **Find in page**, per-site **zoom** that's remembered, and a clean **Reader-style** error page.

## A home worth opening

The new-tab screen is a small dashboard built only from free, open, key-less APIs:

- **Weather** from [Open-Meteo](https://open-meteo.com): current conditions, 12-hour and 6-day forecast, from your location or a city you set.
- **Wikipedia** featured article, in the news, on this day and most-read.
- **Hacker News** top stories.
- Your **pinned sites** and **recent history**.

No account, no API key, no tracking. Place names use [OpenStreetMap Nominatim](https://nominatim.org); search suggestions come from DuckDuckGo and are never sent in private tabs.

Prefer Arc's empty new tab? **Settings › Home › Homepage** switches between this dashboard, **Blank** (just the Ark logo, which you can grab, throw and spin, with haptics, like Arc's. Once it's loose, shake your phone to rattle it around; double-tap it to pin it back) or **any page** you like.

Two home-screen **widgets** come with Ark: a search bar (with a private-tab button) and a grid of your pinned sites.

## Make it yours

Built on Google's Material 3 Expressive: connected button groups, spring motion, expressive shapes, wavy progress. In **Settings › Appearance**:

- **Colour**: your wallpaper's colours (Material You, Android 12+), Ark pink, a preset, or any hue from a slider.
- **Interface size and text size** can be adjusted independently from 75% to 125% in Settings → Appearance. Try 75% for a compact layout with 100% text. Website text size and Android's display settings stay separate.
- **Corners**: from crisp to extra round; cards, sheets, settings and tab cards all follow.
- **Theme**: system, light, dark, and a dedicated **OLED true-black** mode.
- **Darken every site**: with websites shown dark, sites that have no dark mode of their own are darkened too, by a built-in [Dark Reader](https://darkreader.org).

### Languages

Ark is in English, Čeština, Deutsch, Ελληνικά, Español, Français, Italiano, 日本語, 한국어, Nederlands, Polski, Português (Brasil), Русский, Svenska, Türkçe, Українська and 简体中文. It follows the phone's language, and **Settings › Appearance › Language** switches it on the spot. The translations were written with AI and are waiting for native speakers to review them: corrections are welcome.

Want it in yours? English is written in the code and every other language is one file, [`app/src/main/assets/lang/es.json`](app/src/main/assets/lang/es.json), that maps each English text to its own. Copy it to `<code>.json`, translate the values (keep `%s` and the other placeholders), add the language to `Lang.NAMES` in [`Lang.kt`](app/src/main/java/dev/vis/ark/Lang.kt), and run `python tools/lang/lang.py check` to see what's missing. Anything a language doesn't have yet is shown in English.

## Fast and light

Ark is built to stay out of the way of the engine.

- **Tabs that cost nothing until you open them.** A restored tab is a title and an address. Its page is created when you switch to it.
- **Sleeping tabs.** A tab you haven't looked at for a while (30 minutes by default, your choice in Settings › Tabs & speed) goes to sleep: its page is closed, its history, scroll position and form text are kept, and it comes back when you open it. Tabs playing audio or video, on a call, private tabs, and sites you mark **Keep awake** in Site Settings never sleep. When the phone runs short of memory, everything that can sleep does, which keeps Android from killing Ark instead.
- **Quiet in the background.** When Ark leaves the screen, the page in front stops drawing and running timers unless it is playing something.
- **Connections opened ahead.** While you type, Ark opens the connection to your search engine, and to a site whose address it recognises, so the page starts loading the moment you press Go. Never in private tabs, and you can turn it off.
- **HTTP/3 and TLS early data (0-RTT)** for sites that support them: fewer round trips per page.
- **Nothing rewritten that hasn't changed.** Each tab's state is its own small file, written off the main thread, only when that tab changes. Icons and the home screen's cards are kept on disk, so they are there on the next launch instead of being fetched again.
- **A startup profile** ships in the APK, so Android compiles Ark's own code ahead of time instead of while the first screen is drawing.
- Optionally **close tabs you haven't used** for a day, a week or a month. They go to Recently closed, not into thin air.

## Updates

Ark checks GitHub releases once a day. When a new version is out you get a notification (if you allow it) and an **Update available** card on the home screen and in Settings. Tap **Update now**: it downloads the APK built for your phone's CPU, checks that it is signed with Ark's own key, and hands it to Android's installer. Your tabs, pins and settings stay. Turn this off under **Settings › Updates**.

## Encrypted backup

**Settings › Backup › Encrypted backup** saves one file, locked with a password you choose, with your settings, profiles, spaces and pins, open tabs, history, and saved passwords, cards and addresses. Restore it on a new phone from the same place. Website sign-ins aren't included, so you'll sign in to sites again. The file is encrypted with AES-256-GCM using a key derived from your password (PBKDF2); if you forget the password, it can't be opened.

## Forget everything, lock everything

- **Forget everything when closed** (Settings › Forget & lock): like DuckDuckGo, every start is a blank slate. Close Ark and it erases your tabs, history, cookies, site data, caches and permissions, so it's private browsing all the time. Ark warns you before turning it on and lets you keep the sites you're signed in to.
- **Fireproofing**: right after you sign in to a site, Ark asks whether to fireproof it: **Fireproof**, **Not now** or **Don't ask again**. Fireproofed sites keep their cookies and stay signed in; everything else goes. Manage them in Settings or from a site's info sheet.
- **App lock**: open Ark with your fingerprint, face or screen lock. Ark locks when you leave it, and on Android 13+ its preview in Recents is hidden.
- **Profile lock**: the same check for a single profile, so the rest of Ark stays open for anyone you hand your phone to. While a locked profile is in use, its preview in Recents is hidden too (Android 13+). See [Spaces and profiles](#spaces-and-profiles).

## Privacy

- No analytics, no telemetry, no account, no Google Play Services.
- Once a day Ark asks GitHub whether a newer release exists (it sends only the app version). You can turn this off.
- Enhanced Tracking Protection, HTTPS-only mode, Global Privacy Control and optional encrypted DNS (DNS over HTTPS: Cloudflare, Quad9, Mullvad, AdGuard, NextDNS or any resolver URL you enter) are all built in.
- Private tabs keep no history, cookies or cache, and never use AI or search suggestions.
- AI features only send a page's text when you tap Summarize or Browse for me, to the provider you chose.
- Websites see Firefox's normal user agent with `Ark/<version>` added at the end (like Edge adds `Edg/`). Turn it off in **Settings › Advanced** if a site misbehaves.

## FAQ

**Is Ark an Arc browser for Android?**
Ark is not made by The Browser Company. It reproduces the Arc Search layout on Android, on Firefox's engine, so everything Arc Search couldn't do works.

**Is Ark based on Firefox or Chromium?**
Firefox. Ark uses Mozilla's GeckoView, the same engine as Firefox for Android, so Firefox add-ons like uBlock Origin, Dark Reader and Bitwarden install from addons.mozilla.org.

**Does Ark block ads?**
Yes. uBlock Origin is built in and on from the first launch, including in private tabs.

**Does Ark need Google Play Services or an account?**
No. Install the APK and browse. Nothing to sign in to.

**Can I use my own AI key?**
Yes: OpenAI, Google Gemini, Claude, OpenRouter or any OpenAI-compatible server. Or keep the free default, or turn AI off entirely.

**How do I update Ark?**
Ark updates itself from GitHub releases (Settings › Updates), checking that each update is signed with Ark's key.

## Compatibility

Android 8.0 (API 26) and up. The `Ark.apk` release targets **arm64** (most phones). Phones whose Android is 32-bit, such as many Android Go phones with 2–4 GB of RAM, need `Ark-armeabi-v7a.apk`: if Android says Ark isn't compatible with your phone, install that one. An **x86_64** build (`Ark-x86_64.apk`) is provided for emulators.

## Build

```bash
git clone https://github.com/visiuun/ark-browser
cd ark-browser
./gradlew assembleArm64Release
# APK in app/build/outputs/apk/arm64/release/
```

Requires JDK 17 and the Android SDK (compileSdk 37). Release signing is read from `~/.ark-signing/signing.properties` (or the file named by `ARK_SIGNING`); without it, release builds come out unsigned and debug builds use the normal Android debug key.

## Credits

- [Mozilla GeckoView](https://mozilla.github.io/geckoview/): the Firefox web engine (MPL 2.0)
- [uBlock Origin](https://github.com/gorhill/uBlock) by Raymond Hill: bundled ad blocker (GPL 3.0)
- [Dark Reader](https://github.com/darkreader/darkreader): bundled website darkening (MIT)
- [Material Symbols](https://fonts.google.com/icons): icons (Apache 2.0)
- Data: Open-Meteo, OpenStreetMap, Wikipedia, Hacker News, DuckDuckGo, addons.mozilla.org; free AI by Pollinations

## License

Ark is **free for noncommercial use, and credit is mandatory**: [PolyForm Noncommercial 1.0.0](https://polyformproject.org/licenses/noncommercial/1.0.0) plus the Ark Additional Terms, both in [LICENSE](LICENSE).

- **You can** use Ark as your browser (at home or at work), read and modify the code, share it for free, and fork it under your own name. Schools, charities, research and reviews are all fine.
- **You must** credit "Based on Ark by visiuun" with a link to this repo, both inside your app and wherever you offer it, and keep the license with every copy.
- **You can't**, without written permission: sell it, add ads or paid placements, monetize user data, ship it in a for-profit product, or pass a fork off as Ark.

Releases before 1.5.0 were published under CC BY-NC 4.0. Bundled components (GeckoView, uBlock Origin, Dark Reader, Material Symbols) keep their own licenses, listed in [LICENSE](LICENSE).

Not affiliated with The Browser Company or Arc. "Arc" is referenced only to describe the layout this app reproduces.
