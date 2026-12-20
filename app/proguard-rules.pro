# Cầu nối JavaScript: tên hàm phải giữ nguyên để trang YouTube gọi được
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-dontwarn org.chromium.**
