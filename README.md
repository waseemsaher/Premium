# Premium for Android · v1.0

An independent, open-source Android client for watching YouTube through the mobile website. Premium is the name of this project. It has no affiliation with Google or YouTube and grants no paid subscription.

[Installation guide](https://waseemsaher.github.io/Youtube-lite/) · [Download the signed APK](https://github.com/waseemsaher/Youtube-lite/raw/main/docs/Premium-1.0.apk) · [Report a problem](https://github.com/waseemsaher/Youtube-lite/issues)

## Get started

1. Use Android 8 or newer with an up-to-date Android System WebView. Install the APK above. Version 1.0 installs alongside YouTube Lite 0.x and starts with fresh settings.
2. To open links in Premium, disable supported links for older handlers including YouTube and Lite. In Premium, open Link settings, enable supported links and select the five addresses Android offers. Long-press the launcher icon to reopen setup. In-app browsers may need Share → Premium.
3. Tap the **P** at the edge of the screen. Drag it vertically if it covers a control. Choose **Save video** for automatic selection or **Downloads** for more control.
4. The first menu offers saving, downloads, speed, Focus and More. Player tools appear on the third visit and Minimize on the sixth. Turn on **Advanced controls** in More at any time.

## Watching

- Choose a Focus preset and customize distractions, including home feed, Shorts and comments. English and Arabic menus follow the page language with a manual setting.
- Hold for temporary acceleration. Release to restore your selected speed. Adjust speed from 0.25× to 8× subject to WebView support.
- Try fullscreen zoom, brightness, volume, touch lock, sleep timer, chapters, queue and mini player. Picture-in-picture depends on device settings. The dark listening view can still use video data.
- Page layout changes can affect ad filtering, GIFs and player controls. Google may restrict embedded sign-in. Check the profile after returning from sign-in.

## Saving media

The app reads available direct media URLs and supports compatible separate video and audio tracks, M4A extraction, clips and batches. Clip starts can snap to keyframes. Load playlist items first. Only discovered items can be queued. Missing or expired source URLs, protected streams and incompatible codecs may prevent saving. Resume depends on the server. Check available storage before large batches.

## Privacy and troubleshooting

Settings and queue information stay on the device. The WebView contacts YouTube, Google and their content providers. Direct downloads contact the source server. There is no project account or project analytics server. Avoid posting account details, cookies or signed media links in public issues.

Include the phone model, Android and WebView versions, app version, language, network type and steps to reproduce. Remove personal information from screenshots.

## Development

Use JDK 17, Gradle 8.10.2 and Android SDK 35. Run `gradle :app:assembleDebug` for a local debug APK. Production signing material is kept outside the repository.

Run `node tests/playback.test.js` and `node tests/gestures.test.js`. For the offline browser scenarios install Python Playwright, run `bash tests/fixtures.sh` with FFmpeg and set CHROMIUM to a Chromium executable before running `python tests/player-browser.py`. See the Android workflow for emulator tests with synthetic media. These fixtures cannot verify live Google sign-in, network availability or a specific device.

[MIT license](LICENSE)
