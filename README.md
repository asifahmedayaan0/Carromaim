# CarromAim

OpenCV 4.9.0, MediaProjection, AccessibilityService ও `TYPE_APPLICATION_OVERLAY` ফ্লোটিং HUD ভিত্তিক Android স্ক্রিন-ভিশন ও অটো-সোয়াইপ অ্যাপ।

## ডাউনলোড (v1.1 — 37 MB)
- **[CarromAim-debug.apk সরাসরি ডাউনলোড করুন](https://github.com/asifahmedayaan0/Carromaim/raw/main/releases/CarromAim-debug.apk)**
- Release পেজ: [v1.1.0](https://github.com/asifahmedayaan0/Carromaim/releases/tag/v1.1.0)

## সেটআপ গাইড
1. **Accessibility Service চালু করুন:** Settings → Accessibility → Downloaded Apps / Installed Services → **CarromAim** ON করুন।
2. **"Display over other apps" অনুমতি দিন:** অ্যাপ খুললে সেটিংস খুলবে — **CarromAim** এর জন্য Allow করুন।
3. **স্ক্রিন ক্যাপচার অনুমতি দিন:** অ্যাপের লেখায় ট্যাপ করুন → **Start now / Entire screen** Allow করুন।
4. **গেমে ফিরে যান:** **Carrom Pool** খুলুন। উপরে ফ্লোটিং HUD-এ **Auto Line**, **Auto Play**, **DEBUG** সুইচ দেখা যাবে।

## ডিবাগিং ও PNG ফ্রেম সেভ
ফ্লোটিং HUD-এর **DEBUG** সুইচ চালু করলে `CarromAimDebug` ট্যাগে `white/color/pocket` গণনা লগ হবে এবং প্রতি ২ সেকেন্ডে PNG ফ্রেম সেভ হবে:
`/Android/data/com.aim.carrom/files/debug_frame_<timestamp>.png`

```bash
adb logcat -s CarromAimDebug
```
