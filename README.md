# LuxTik

![LuxTik](assets/luxtik.png)

[ English | [Русский](README-RU.md) ]

LuxTik adds its own settings page to TikTok for Android: streaks that keep themselves going, fewer ads, saving without the watermark, and several hundred switches. Everything is free. LuxTik is unofficial and has nothing to do with TikTok or ByteDance.

This repository holds the source and the ready patch bundle. TikTok itself isn't here, because it belongs to its owner. You bring the official APK and [Morphe Manager](https://github.com/MorpheApp/morphe-manager) puts LuxTik into it on your phone.

## Automatic streaks

- LuxTik finds everyone you have a streak with by itself. TikTok keeps the list, LuxTik only reads it.
- Each of them gets one of your 10 emojis, picked at random.
- You choose the interval, from every hour to every 23 hours. It starts at 22 hours.
- A streak that ends is left alone, a new one joins on its own. Group chats aren't included unless you add them by name.
- If the phone was off or offline, the message is tried again. The settings show what was sent and what wasn't.

Turn it on in Settings → LuxTik → Inbox → **Keep a streak going**. It is off at first.

LuxTik sends your half of the streak. If TikTok wants a message from the other person too, they still have to write.

## Also new here

- **11 app icons.** A flame and 10 foxes. Pick one in LuxTik settings > `App icon`.
- **Read every chat at once.** Press and hold the Inbox tab, then tap `Mark all chats as read`.
- **Share with up to 50 people in one go.** TikTok stops at about 10.
- **Know when your message is read.** LuxTik can tell you who just read it, while TikTok is running. Starts off.

## Install

1. Delete the usual TikTok. LuxTik is signed with a different key, and Android can't put it over the old app. Drafts are deleted with the app, so post or save them first.
2. Install [Morphe Manager](https://github.com/MorpheApp/morphe-manager/releases/latest) 2.12.0 or newer.
3. In the Manager open Sources, tap + and paste `https://github.com/LumixX-Mensy/LuxTik`.
4. Get the official TikTok **48.3.3** (`com.zhiliaoapp.musically`), for example from [APKMirror](https://www.apkmirror.com/apk/tiktok-pte-ltd/tik-tok-including-musical-ly/tiktok-videos-shop-live-48-3-3-release/), and pick it in the Manager.
5. Patch, install, and log in. Logging in with Facebook doesn't work in a changed app, the other ways do.

## Updates

LuxTik looks for a new version here once a day and shows a note when there is one. The switch is in Settings → LuxTik → About. Morphe Manager then downloads the new bundle. Keep the Manager's signing key, or Android won't accept the update over the old one.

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
