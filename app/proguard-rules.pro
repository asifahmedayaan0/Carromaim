# OpenCV 4.9.0 কে R8/ProGuard মিনিফিকেশন থেকে বাদ দেওয়া হয়েছে
-keep class org.opencv.** { *; }
-dontwarn org.opencv.**

# নেটিভ মেথড সুরক্ষিত রাখা
-keepclasseswithmembernames class * {
    native <methods>;
}

# CarromAim সার্ভিস ও মূল ক্লাসসমূহ সুরক্ষিত রাখা
-keep class com.aim.carrom.CaptureService { *; }
-keep class com.aim.carrom.SwipeService { *; }
-keep class com.aim.carrom.MainActivity { *; }
-keep class com.aim.carrom.AimEngine { *; }
-keep class com.aim.carrom.ShotDetector { *; }
