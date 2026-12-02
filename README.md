# Khai RC

**Khai RC** là ứng dụng điều khiển thiết bị trong nhà dành cho Android, kết hợp **hồng ngoại (IR)**, **Wake-on-LAN (WOL)**, **Tuya Cloud** và **ESP32-S3 Hub qua HTTPS** trong một giao diện thống nhất. Ứng dụng được viết bằng **Kotlin**, **Jetpack Compose** và **Material 3**, theo cấu trúc Gradle đa module.

> **Trạng thái dự án:** Các chức năng IR, WOL và điều khiển Rạng Đông OC09 đã được kiểm thử trên thiết bị thực tế. Với ESP32 Hub, kết nối HTTPS và điều khiển Milife 10A đã đạt trên LAN và 4G. Điều khiển Toshiba AC đã đạt trong LAN. Xem [biên bản nghiệm thu HTTPS Hub](docs/HUB_HTTPS_ANDROID_STAGE1.md).

## 1. Thiết bị và chức năng

| Thiết bị | Kết nối | Chức năng chính |
| --- | --- | --- |
| Quạt trần | IR trên điện thoại | HIGH, SWING, OFF |
| Daikin AC (`BRC4C153`) | IR trên điện thoại | Power, nhiệt độ, chế độ, tốc độ quạt, swing |
| Toshiba AC | ESP32 Hub qua HTTPS → IR 38 kHz | Power, COOL, nhiệt độ, FAN, FIX, SWING |
| PC | Wake-on-LAN (UDP) | Gửi magic packet để đánh thức máy; không xác nhận trạng thái bật/tắt thực |
| Rạng Đông / Ralli OC09 | Tuya Cloud, Singapore | Bật/tắt 5 ổ cắm và USB, Power tổng, đọc trạng thái Cloud, đổi tên ổ cắm |
| Milife 10A | ESP32 Hub qua HTTPS → miIO LAN | Bật/tắt và đọc lại trạng thái nguồn để xác nhận |
| ESP32 Hub | HTTPS (chứng chỉ tự ký, pin SHA-256) | Kiểm tra kết nối bằng `GET /api/v1/health` trong thẻ **HTTPS Hub · Stage 2A** |

**Lưu ý về trạng thái:** Điều khiển IR là một chiều, nên trạng thái hiển thị trên ứng dụng có thể khác với thiết bị thực. Điều này cũng đúng với Toshiba AC qua Hub: Hub chỉ xác nhận đã phát IR, trạng thái trên app chỉ là ước lượng. Nếu không rõ lệnh đã phát hay chưa (timeout, phản hồi lạ), card Toshiba khóa thao tác cho đến khi người dùng xác nhận đã kiểm tra máy lạnh. Wake-on-LAN chỉ xác nhận quá trình gửi gói tin, không xác nhận PC đã bật. OC09 (qua Cloud) và Milife (qua Hub) có thể đọc lại trạng thái thực.

## 2. Giao diện Rạng Đông OC09

Card OC09 được thiết kế tối giản theo Material 3:

- **Tiêu đề** hiển thị tên thiết bị, trạng thái kết nối và các nút **Micro**, **Hẹn giờ**, **Làm mới**, **⋮**. Chọn **⋮** để đổi tên ổ cắm hoặc mở cấu hình Tuya.
- **Nguồn tổng:** khu vực riêng với nút Power. Khi *ít nhất một* kênh bật, nguồn tổng hiển thị ON; khi *cả sáu* kênh tắt, hiển thị OFF.
- **Sáu kênh:** lưới **2 cột × 3 hàng**, theo thứ tự vật lý ổ cắm 1–5 và USB. Mỗi ô hiển thị tên, trạng thái và nút Power dạng biểu tượng thay cho nút chữ BẬT/TẮT.
- **Tên tùy chỉnh:** chọn **⋮ → Đổi tên ổ cắm** để đổi tên từng ổ cắm (tối đa 24 ký tự). Tên được lưu trên điện thoại và giữ nguyên khi khởi động lại ứng dụng; xóa trắng tên để trở về tên mặc định.
- **Lệnh và trạng thái:** nút điều khiển bị khóa khi đang thực hiện lệnh hoặc chưa xác minh được trạng thái. Ứng dụng đọc lại Cloud sau thao tác, không báo thành công dựa trên phản hồi POST đơn thuần.

Tên tùy chỉnh chỉ thay đổi **nhãn hiển thị**, không thay đổi mã lệnh Tuya hoặc thứ tự vật lý của các ổ cắm. Tên được lưu riêng trong SharedPreferences `tuya_oc09_labels`; nơi này **không chứa** Tuya Client ID, Client Secret, Device ID hay access token.

### Ánh xạ đã xác minh trên OC09

| Kênh vật lý | Tuya DP code |
| --- | --- |
| Ổ cắm 1 | `switch_5` |
| Ổ cắm 2 | `switch_4` |
| Ổ cắm 3 | `switch_3` |
| Ổ cắm 4 | `switch_2` |
| Ổ cắm 5 | `switch_1` |
| USB | `switch_6` |

**Power tổng:** OC09 không công bố DP tổng tên `switch` trong instruction set. Khai RC sử dụng **một request POST chứa sáu lệnh** `switch_1` đến `switch_6` để bật/tắt đồng thời các kênh; phương án này đã được thử thành công trên thiết bị thực. Việc thực thi không được giả định là nguyên tử, nên ứng dụng luôn đọc lại và xác minh trạng thái của cả sáu kênh.

**Đồng bộ trạng thái:** tự đọc khi ứng dụng mở/trở lại foreground, sau mỗi thao tác điều khiển và khi người dùng nhấn Refresh. Không chạy polling định kỳ. Khi Cloud chưa cập nhật ngay, ứng dụng có thể thử đọc lại trạng thái trong một khoảng giới hạn mà **không gửi lại lệnh POST**.

## 3. Yêu cầu và thiết lập dự án

- **Android:** `minSdk 26`, `targetSdk 37`, `compileSdk 37` (theo `app/build.gradle.kts`).
- **Công cụ:** Android Studio, Android SDK phù hợp và Gradle Wrapper có sẵn trong repository.
- **Ngôn ngữ/UI:** Kotlin, Jetpack Compose, Material 3.
- **IR:** cần điện thoại có phần cứng phát hồng ngoại (IR blaster). Các chức năng WOL/Tuya không yêu cầu IR blaster.
- **WOL:** cần cấu hình MAC Address và địa chỉ đích trong card PC; quyền truy cập mạng nội bộ có thể cần được cấp trên các phiên bản Android mới.
- **Tuya:** điện thoại và thiết bị OC09 cần có kết nối Internet để sử dụng Tuya Cloud.

Clone dự án và mở trong Android Studio:

```powershell
git clone https://github.com/khaivn1996/KhaiRC.git
cd KhaiRC
```

Build và chạy toàn bộ unit test từ PowerShell trên Windows:

```powershell
.\gradlew.bat testDebugUnitTest :app:assembleDebug
```

Lệnh có ghi log dùng cho agent và cách chạy riêng một test nằm ở `AGENTS.md` §4.

Sau khi build thành công, có thể cài `app/build/outputs/apk/debug/app-debug.apk` lên điện thoại. Nếu cần kiểm tra tình trạng Git trước khi commit:

```powershell
git status --short
git diff --check
```

## 4. Cấu hình Tuya Cloud cho OC09

1. Tạo hoặc sử dụng **Tuya Developer Cloud Project** tại Data Center **Singapore**, liên kết tài khoản **Smart Life** có thiết bị OC09. Cloud Project cần được cấp quyền API phù hợp.
2. Trong Khai RC, mở card **Rạng Đông OC09** và chọn **⋮ → Cấu hình Tuya**.
3. Ở lần thiết lập đầu, nhập đủ **Client ID**, **Client Secret** và **Device ID** từ Tuya Developer Platform, rồi nhấn **LƯU**.
4. Khi chỉnh sửa cấu hình đã lưu, **để trống trường nào thì giữ nguyên giá trị trường đó**. Ứng dụng không hiển thị lại credentials đã lưu; cả ba ô được che ký tự.
5. Sau khi đồng bộ thành công, sử dụng Power của từng ổ hoặc Power tổng. Nhấn **biểu tượng Refresh** khi muốn đọc lại trạng thái thủ công.
6. Chọn **⋮ → Đổi tên ổ cắm** để đặt tên theo mục đích sử dụng như “Đèn bàn”, “Tivi” hoặc “Quạt”.

Khai RC gọi Tuya Cloud trực tiếp từ Android, **không cần** OpenWrt, ESP32 hay API Bridge để điều khiển OC09. Phần tích hợp Tuya hiện dùng endpoint tại Singapore.

### Token và xử lý lỗi

- Access token chỉ được cache trong RAM, không lưu xuống thiết bị.
- Khi Cloud từ chối token với mã `1010`, `1011`, `1012` hoặc `1400`, ứng dụng xóa token cũ.
- **GET trạng thái:** lấy token mới và thử lại tối đa một lần.
- **POST điều khiển:** **không tự gửi lại**, tránh nguy cơ phát lệnh bật/tắt trùng; hãy Refresh để kiểm tra kết quả thực trước khi thao tác tiếp.
- Khi Cloud hoặc mạng lỗi, ứng dụng báo trạng thái chưa xác minh, không giả định thiết bị đã bật/tắt thành công.

### Hẹn giờ & giọng nói

- Chọn **Hẹn giờ → Thêm**, chọn kênh, thao tác Bật/Tắt và giờ chạy. Chọn các ngày để lặp, hoặc bỏ trống để chạy một lần. Dùng danh sách Hẹn giờ để xem hoặc xóa lịch. Tuya Cloud chạy lịch theo giờ Việt Nam khi OC09 có Wi-Fi và kết nối Internet, kể cả khi đã đóng Khai RC.
- Chọn **Micro**, nói «tắt ổ ba», «bật tất cả lúc 6 giờ 30 sáng mỗi ngày» hoặc «tắt USB sau 5 phút». Khai RC thực hiện ngay khi nhận dạng được câu lệnh hợp lệ. Nút Micro dùng dịch vụ nhận dạng của điện thoại (Google hoặc nhà sản xuất). Dịch vụ có thể nhận âm thanh để xử lý.
- Trong Google Home, chọn **Thêm → Thiết lập thiết bị → Works with Google**, tìm **Smart Life** hoặc **Rang Dong Smart** và liên kết tài khoản đang quản lý OC09. Đặt tên ổ dễ đọc rồi thử «Ok Google, tắt [tên ổ]». Bạn cũng có thể tạo Routine trong Google Home với giờ bắt đầu và thao tác bật/tắt.

## 4a. Cấu hình ESP32 Hub (Toshiba AC, Milife)

1. Trong card **HTTPS Hub · Stage 2A** (tab Mạng), nhập hostname DDNS hoặc IPv4 LAN/VPN, cổng HTTPS và **SHA-256 fingerprint** của chứng chỉ tự ký trên ESP32. Cách lấy fingerprint xem `docs/HUB_HTTPS_ANDROID_STAGE1.md`.
2. Trong card **Milife 10A**, mở cấu hình **Kết nối ESP32 Hub**, nhập IP LAN của Hub và `HUB_API_KEY` (64 ký tự ASCII). Để trống ô key khi sửa thì giữ key đã lưu.
3. Card Toshiba AC dùng chung hai cấu hình trên. Trên Android 17 (SDK 37) trở lên, ứng dụng cần quyền truy cập mạng LAN (`ACCESS_LOCAL_NETWORK`).

Ứng dụng chặn HTTP không mã hóa tới Hub. Kết nối HTTPS chỉ tin chứng chỉ đã pin và vẫn kiểm tra hostname. Ứng dụng chặn redirect và mỗi lần nhấn gửi tối đa một lệnh.

### Cập nhật firmware Hub từ xa qua VPN

OTA của Hub dùng HTTP cổng `8081` trong LAN. Nếu cần cập nhật từ xa, kết nối VPN vào LAN rồi mở `http://<IP-LAN-của-Hub>:8081/update`. Giữ cổng `8081` đóng trên Internet. Đã xác nhận từ 4G rằng cổng này không còn truy cập được trực tiếp.

## 4b. Sao lưu cloud

1. Tạo Firebase project, thêm Android app `com.khaiit.kremote` và bật Google provider trong Authentication.
2. Thêm SHA-1 của bản debug (lấy bằng `.\gradlew.bat signingReport`) vào cấu hình Android của Firebase.
3. Tạo Firestore database mặc định và áp dụng rules trong `docs/firebase/firestore.rules`. Rules chỉ cho tài khoản đã đăng nhập truy cập vault của chính mình; cần kiểm tra rules trước khi chia sẻ ứng dụng.
4. Đặt file cấu hình tải từ Firebase vào `app/google-services.json` trước khi build. File này chỉ lưu local, không đưa lên Git.
5. Mở app, đăng nhập Google và đặt mật khẩu chủ ít nhất 12 ký tự. Có thể để trống các nhóm đã có trên máy để giữ nguyên.
6. Khi cài mới, đăng nhập cùng tài khoản và nhập mật khẩu chủ để khôi phục. App chỉ lấp nhóm còn trống; nhóm đang có được giữ, rồi sao lưu bản gộp.

Bản sao gồm cấu hình Tuya, Hub, HTTPS, WOL và tên ổ cắm, được mã hóa thành một blob AES-GCM; khóa dẫn xuất từ mật khẩu chủ bằng PBKDF2-SHA256. Thay đổi cấu hình trong card sẽ tự sao lưu sau khoảng 1,5 giây; card **Sao lưu cloud** trong tab Mạng cho phép sao lưu thủ công. Trạng thái điều khiển Daikin/Toshiba không nằm trong bản sao.

**Quên mật khẩu chủ thì mất khả năng mở bản sao cũ.** Nút **Quên mật khẩu** cho nhập lại cấu hình và yêu cầu xác nhận trước khi ghi đè bản sao cloud. Chưa hỗ trợ đổi mật khẩu, đăng xuất hoặc nhiều tài khoản. Nếu mất mạng ở gate, chọn **Thử lại** hoặc **Bỏ qua lần này**; bỏ qua chỉ áp dụng trong phiên hiện tại.

## 5. Bảo mật và dữ liệu người dùng

- **Không hardcode** Client ID, Client Secret, Device ID thực hay access token trong source code, Gradle, resources, README hoặc file đưa lên GitHub.
- Credentials được mã hóa bằng **AES-GCM**, với khóa được quản lý bằng **Android Keystore**, rồi lưu trong SharedPreferences riêng `tuya_oc09_secure`. IP và API key của ESP32 Hub được mã hóa theo cùng cách trong `hub_secure_v1`.
- File lưu credentials được loại trừ khỏi **cloud backup** và **device-to-device transfer** thông qua `backup_rules.xml` và `data_extraction_rules.xml`.
- Màn hình cấu hình Tuya không điền sẵn thông tin đã lưu, dùng trường nhập che ký tự và áp dụng `SecureFlagPolicy.SecureOn` để hạn chế chụp màn hình nội dung cấu hình.
- Đối tượng `TuyaCredentials` được thiết kế để không tự in giá trị thật khi gọi `toString()`.
- **Tên ổ cắm tùy chỉnh** là dữ liệu hiển thị không nhạy cảm, được lưu riêng, không dùng chung nơi lưu credentials.

> **Giới hạn bảo mật:** Do Android trực tiếp ký request để gọi Tuya Cloud, Client Secret vẫn phải được giải mã và sử dụng trong bộ nhớ lúc gửi yêu cầu. Android Keystore và việc ẩn Settings giúp giảm rủi ro, nhưng **không bảo đảm không thể trích xuất thông tin** trên điện thoại bị root, bị hooking hoặc đã bị xâm nhập. Không chia sẻ APK đã cấu hình hoặc bản sao dữ liệu ứng dụng cho người không tin cậy.

Nếu nghi ngờ credentials bị lộ, cần thu hồi/thay mới thông tin tương ứng trên Tuya Developer Platform và cập nhật lại cấu hình trong Khai RC.

## 6. Kiến trúc mã nguồn

Dự án gồm các module Gradle `:app`, `:core:ir`, `:core:network`, `:feature:fan`, `:feature:ac`, `:feature:wol`, `:feature:tuya`. Các module feature độc lập với nhau; khi thay đổi UI hoặc Cloud API, mục tiêu là **không làm thay đổi hành vi của các module đang hoạt động ổn định**.

Chi tiết kỹ thuật (module, vòng đời app, luồng điều khiển, giao tiếp ngoài, dữ liệu lưu trữ) nằm ở `docs/PROJECT_SPEC.md`, là nguồn sự thật kỹ thuật của dự án:

- §3: cấu trúc module.
- §4: vòng đời app.
- §5: từng module.
- §6: Tuya Cloud và API Hub.
- §7: SharedPreferences.

Đọc theo mục bằng `python tools/spec.py <mục>`. Quy trình làm việc với agent (Claude CLI, Codex) xem `docs/AGENT_WORKFLOW.md`.

## 7. Kiểm thử đề xuất trước khi commit

| Nhóm | Cần xác minh |
| --- | --- |
| Build | Unit test mọi module (`testDebugUnitTest`) và `:app:assembleDebug` thành công |
| OC09 từng kênh | Sáu nút Power hoạt động và trạng thái được cập nhật tự động |
| Power tổng | Bật/tắt đủ sáu kênh bằng một POST, trạng thái đọc lại chính xác |
| Đổi tên | Lưu tên, mở lại ứng dụng vẫn còn; để trống sẽ trở lại tên mặc định |
| Settings | Không hiển thị credentials cũ; lưu với trường trống giữ được cấu hình |
| Mất mạng | Báo lỗi, không crash; sau khi có mạng Refresh hoạt động |
| Tương thích | IR Daikin/Toshiba/quạt trần và WOL không bị ảnh hưởng |

## 8. Phạm vi hiện tại và hướng phát triển

- **Đã triển khai:** IR trên điện thoại cho quạt trần và Daikin, WOL, Rạng Đông OC09 qua Tuya Cloud, Toshiba AC qua HTTPS Hub trong LAN, và bật/tắt Milife 10A qua HTTPS Hub với bước đọc lại trạng thái.
- **Chưa tích hợp trên Android:** điều khiển quạt trần hoặc Daikin qua Hub và điều khiển OC09 qua Tuya LAN.
- **Định hướng:** mở rộng ESP32-S3 Hub thành bộ phát IR qua Wi-Fi để không phụ thuộc IR blaster của điện thoại, nhưng chưa thay đổi kiến trúc Tuya Cloud hiện hành.

---

**Repository:** [khaivn1996/KhaiRC](https://github.com/khaivn1996/KhaiRC)
**Mục đích:** dự án cá nhân, ưu tiên điều khiển ổn định, thay đổi tối thiểu và không đưa credentials thật vào mã nguồn.
