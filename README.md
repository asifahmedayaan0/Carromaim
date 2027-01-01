# CarromAim

OpenCV 4.9.0, MediaProjection এবং AccessibilityService ভিত্তিক Android স্ক্রিন-ভিশন ও অটো-সোয়াইপ অ্যাপ।

## ডাউনলোড (সরাসরি Android ফোনে)
- **[CarromAim-release.apk ডাউনলোড করুন (37 MB)](https://github.com/asifahmedayaan0/Carromaim/raw/main/releases/CarromAim-release.apk)**
- ফাইল পেজ: [releases/CarromAim-release.apk](https://github.com/asifahmedayaan0/Carromaim/blob/main/releases/CarromAim-release.apk)

## ইনস্টলেশন ও সেটআপ গাইড
1. উপরের লিংক থেকে APK ডাউনলোড করে ইনস্টল করুন (অথবা `adb install -r CarromAim-release.apk`)। Android 13+ হলে নোটিফিকেশন অনুমতি Allow করুন।
2. **১. Accessibility চালু করুন** বাটনে ট্যাপ করুন → Settings → Downloaded Apps/Installed Services থেকে **`CarromAim Swipe Service`** চালু (ON) করুন → অ্যাপে ফিরে আসুন।
3. **২. স্ক্রিন ক্যাপচার শুরু করুন** বাটনে ট্যাপ করুন → MediaProjection ডায়ালগে **Start now / Entire screen** অনুমতি দিন।
4. প্রয়োজনে **Auto-Shot: বন্ধ** বাটনে ট্যাপ করে **চালু** করুন।
5. **Carrom Pool** গেমে ফিরে যান।

## DEBUG ও Logcat
অ্যাপের **DEBUG (বল গণনা লগ)** বাটনে চাপলে `CarromAimDebug` ট্যাগে `white`, `color`, `pocket`, `striker` গণনা এবং বোর্ডের মাপ লগ হবে।

```bash
adb logcat -s CarromAimDebug:D CarromAimCapture:I CarromAimSwipe:D CarromAimMain:I
```

থ্রেশহোল্ড টিউন করতে `app/src/main/java/com/aim/carrom/ShotDetector.kt` এর `Thresholds` অবজেক্ট পরিবর্তন করুন।
