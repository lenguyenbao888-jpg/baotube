# BiEmTube

Ứng dụng Android (APK) xem YouTube bằng tiếng Việt, mở `m.youtube.com` trong một WebView gọn nhẹ.
Không cần tài khoản, không có máy chủ riêng, cài đặt chỉ lưu trên máy.

## Tính năng

| Tính năng | Cách làm |
|---|---|
| Chặn quảng cáo | Chặn request quảng cáo (`AdBlock.kt`) + xoá dữ liệu quảng cáo khỏi JSON trước khi trình phát đọc + tự bỏ qua/tua nhanh nếu vẫn lọt (`assets/bao.js`) + ẩn khung quảng cáo bằng CSS |
| Phát nền | JS giả trạng thái "đang hiển thị", không gọi `WebView.onPause()`, và Foreground Service `mediaPlayback` giữ tiến trình sống |
| Điều khiển trên thông báo | `PlaybackService` hiện tiêu đề, ảnh thumbnail, nút phát/tạm dừng (kèm MediaSession cho màn hình khoá) |
| Không Shorts, không bình luận, không tab "Bạn" | CSS trong `assets/bao.css`, bật lại được trong Cài đặt |
| Dạng danh sách | CSS thu nhỏ thumbnail sang trái, bật/tắt trong Cài đặt |
| Đã lưu | Nút dấu trang trên từng video trong danh sách, nút "Lưu video đang phát", danh sách video đã lưu (chạm để mở, ✕ để xoá). Lưu trên máy (`SavedStore.kt`) |
| Cá nhân | Biệt danh, ảnh đại diện (biểu tượng hoặc link ảnh https), màu nền. Màu nền cũng đổi màu nút nổi. Lưu trên máy |
| Nút cài đặt nổi | Kéo được, tự dính vào cạnh trái/phải, chạm để mở ngăn với ba tab: Cài đặt, Đã lưu, Cá nhân |

## Build ra APK

### Cách 1: GitHub Actions (không cần cài gì)
1. Tạo repo GitHub mới, đẩy toàn bộ thư mục này lên nhánh `main`.
2. Vào tab **Actions** → workflow **Build APK** (chạy tự động sau khi push, hoặc bấm *Run workflow*).
3. Khi xong, tải artifact **BaoTube-apk** ở cuối trang run, giải nén sẽ có `BiEmTube-release.apk`.

### Cách 2: Android Studio
Mở thư mục này bằng Android Studio (Koala trở lên), chờ Gradle sync, rồi **Build ▸ Build APK(s)**.
Hoặc dùng dòng lệnh (cần JDK 17 và Android SDK 34): `./gradlew assembleRelease`.
APK nằm ở `app/build/outputs/apk/release/BiEmTube-release.apk`.

APK được ký bằng khóa debug để cài thẳng được. Muốn phát hành chính thức thì tạo khóa riêng và sửa `signingConfig` trong `app/build.gradle.kts`.

## Cài lên điện thoại
Chép APK sang máy, mở file, cho phép "Cài đặt từ nguồn không xác định" khi được hỏi.
Android 13+ sẽ hỏi quyền thông báo, hãy cho phép để thấy thông báo điều khiển.

## Chỉnh khi YouTube đổi giao diện
YouTube thường đổi tên thẻ/class của trang di động. Phần dễ hỏng nhất là các selector trong
`app/src/main/assets/bao.css` (Shorts, bình luận, tab "Bạn", dạng danh sách, khung quảng cáo)
và danh sách nút bỏ qua quảng cáo trong `bao.js`. Chỉ cần sửa hai file này, không đụng tới code Kotlin.

## Lưu ý
- Chặn quảng cáo và phát nền khi tắt màn hình đi ngược điều khoản sử dụng của YouTube, và YouTube có thể đổi cách phục vụ bất cứ lúc nào khiến tính năng ngừng hoạt động. Không phù hợp để đưa lên Google Play.
- Google chặn đăng nhập trong WebView nhúng, nên app dùng ở chế độ không đăng nhập.
- Bản này chưa được thử trên thiết bị thật trong lúc viết, hãy test từng tính năng sau khi cài.
