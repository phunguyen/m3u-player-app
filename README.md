# M3U Player (Android TV)

App Android TV tối giản: đọc playlist M3U, hiển thị theo giải → trận → BLV, chọn là xem.

- Tự tải lại danh sách khi mở app, khi quay về từ màn hình xem, và khi link hết hạn.
- Đọc `#EXTVLCOPT:http-referrer` / `http-user-agent` và truyền cho trình phát.
- Cài đặt: thêm, sửa, xóa nhiều link M3U; chọn link đang dùng.
- Khi đang xem: Trái/Phải đổi BLV, Back quay lại.

## Build

Mỗi lần push lên `main`, GitHub Actions build APK và đăng lên Releases.
Link bản mới nhất: `https://github.com/phunguyen/m3u-player-app/releases/latest/download/m3u-player.apk`

## Cài lên TV

Chép `m3u-player.apk` vào USB rồi mở bằng trình quản lý file trên TV, hoặc dùng app Downloader nhập link ở trên.
