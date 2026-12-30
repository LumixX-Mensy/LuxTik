# LuxTik

![LuxTik](assets/luxtik.png)

[ English | [Русский](README-RU.md) ]

LuxTik adds its own settings page to TikTok for Android: streaks that keep themselves going, fewer ads, saving without the watermark, and several hundred switches. Everything is free. LuxTik is unofficial and has nothing to do with TikTok or ByteDance.

This repository holds the source and the ready patch bundle. TikTok itself isn't here, because it belongs to its owner. You bring the official APK and [Morphe Manager](https://github.com/MorpheApp/morphe-manager) puts LuxTik into it on your phone.

## Automatic streaks

- LuxTik finds everyone you have a streak with by itself. TikTok keeps the list, LuxTik only reads it.
- Each of them gets a random GIF from the ones you sent lately or saved. If you have none, one of your 10 emojis goes instead.
- You choose the interval, from every hour to every 23 hours. It starts at 22 hours.
- A streak that ends is left alone, a new one joins on its own. Group chats aren't included unless you add them by name.
- If the phone was off or offline, the message is tried again. The settings show what was sent and what wasn't.

Turn it on in Settings → LuxTik → **Keep a streak going**, the first row. It is off at first.

LuxTik sends your half of the streak. If TikTok wants a message from the other person too, they still have to write.

## No ads, less tracking

This is on from the start, there is nothing to set up.

- **Ads are hidden** in the feed, on LIVE, over the comments and when TikTok opens. So are TikTok Shop posts and paid partnerships.
- **Outside trackers get nothing.** LuxTik refuses every connection to AppsFlyer, Google Analytics, Google's ad servers and Facebook's tracking servers. The advertising ID permission is out of the app.
- **TikTok's usage reports stop:** what you tap, how long you look, crash and speed reports.
- **TikTok can't read** your contacts, location, clipboard, motion sensors or list of apps.
- **LuxTik collects nothing.** It has no server, no account and no statistics.

What has to stay: your login, the feed, likes, comments and messages go through TikTok's servers, and so do the security checks TikTok asks for at login. TikTok still knows your account, your IP address and which videos it sent you. No changed app can hide that and still work.

## Also new here

- **Pick the recording quality.** A button on the camera opens one page with the size from 720p to 4K, 30 or 60 frames a second, the detail and stabilization, and it says about how many megabytes a minute takes up. The front camera can zoom too.
- **Post without extra compression.** A video you didn't edit goes out as the same file. TikTok's servers still make smaller copies for viewers, and no app can change that.
- **Short, plain settings.** The first page has the switches most people want, each with a line that says what it does. Everything else is under `All settings`.
- **Set up from the start.** Posts go up in the best quality TikTok takes, videos save in the best quality without the watermark, and a profile says when that person follows you. The box that saves stickers in chats is off.
- **11 app icons.** 10 foxes and a flame. Pick one in LuxTik settings > `App icon`.
- **Read every chat at once.** Press and hold the Inbox tab, then tap `Mark all chats as read`.
- **Share with up to 50 people in one go.** TikTok stops at about 10.
- **Know when your message is read.** LuxTik can tell you who just read it, while TikTok is running. Starts off.

## Install

1. The TikTok from the store can stay. LuxTik is an app of its own next to it, with its own login. It needs a 64-bit phone with Android 7 or newer.
2. Install [Morphe Manager](https://github.com/MorpheApp/morphe-manager/releases/latest) 2.12.0 or newer.
3. In the Manager open Sources, tap + and paste `https://github.com/LumixX-Mensy/LuxTik`.
4. Get the official TikTok **48.3.3** (`com.zhiliaoapp.musically`), for example from [APKMirror](https://www.apkmirror.com/apk/tiktok-pte-ltd/tik-tok-including-musical-ly/tiktok-videos-shop-live-48-3-3-release/), and pick it in the Manager.
5. Patch, install, and log in. Logging in with Facebook doesn't work in a changed app, the other ways do.

## Updates

LuxTik looks here for a new version a few times a day. When there is one, an **Update** button shows at the top right of the feed. The top of LuxTik settings shows the same: the version you have, the newest one and a `Check` or `Update` button. Tap it and LuxTik downloads only what changed, usually around 10 MB of 400, puts the new version together on the phone and installs it. It always goes straight to the newest version, however many you skipped. A new TikTok version underneath makes that one update bigger. Hold the button to read what's new.

The check asks api.github.com for this project's latest release, and the button downloads from github.com. GitHub sees your IP address and LuxTik's version, nothing about you or your account.

That works for the ready LuxTik APK. If you patched TikTok yourself, Morphe Manager downloads the new bundle. Keep the Manager's signing key, or Android won't accept the update over the old one. The switch is in LuxTik settings > App.

`Telegram channel` in the settings opens [LuXGrame](https://t.me/LuXGrame), where new versions are posted too, in your browser or Telegram, only when you tap it.

## Know before you use it

TikTok's rules don't allow changed apps or automatic messages. An account can be limited for either. Nobody can promise that it won't happen.

## Build it yourself

You need JDK 21 and the Android SDK.

```
./gradlew :patches:buildAndroid
```

The bundle appears in `patches/build/release`.

## Credits and licence

LuxTik is built on [Hushfeed](https://github.com/SysAdminDoc/hushfeed) 0.90.0 by SysAdminDoc, which did nearly all of the work here. Hushfeed is built on [tiktok-patches-for-morphe](https://github.com/icysymmetra/tiktok-patches-for-morphe) by icysymmetra, and that on [Morphe](https://github.com/MorpheApp) and ReVanced. [NOTICE](NOTICE) names every project, and [docs/HUSHFEED.md](docs/HUSHFEED.md) describes each patch. The idea to read every chat at once came from [TiktokPatchXposed](https://github.com/hik0w/TiktokPatchXposed). If you want to thank somebody, [thank the author of Hushfeed](https://ko-fi.com/X8K126YVER).

The licence is the [GNU GPL v3](LICENSE) with the additional terms in [NOTICE](NOTICE). What LuxTik changed is in the [changelog](CHANGELOG.md).
