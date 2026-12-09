# Thiết kế ngắn: gọn nhãn chỉ báo + chọn cả 2 timeframe trong dialog PRICE

Ngày: 2026-12-09

## Ý định

Hai chỉnh sửa nhỏ trên màn hình chart:

1. Mỗi panel chỉ báo chỉ hiện đúng một giá trị. Hiện panel DMI có hai nhãn trên trục: giá trị ADX và chữ "ADX" của đường ngưỡng. Bỏ nhãn đường ngưỡng, giữ nguyên đường và giá trị ADX. Panel MFI đã chỉ có một nhãn (MFI%B) nên giữ nguyên.
2. Trong dialog toàn màn hình PRICE (2 chart), cho phép chọn timeframe riêng cho cả chart trên lẫn chart dưới, thay vì chỉ tự động cặp M15/H1.

Người dùng xem chart trên điện thoại; mục đích là đọc trục gọn hơn và so sánh hai khung thời gian bất kỳ.

## Mục tiêu

- DMI panel: một nhãn giá trị (ADX); MFI panel: một nhãn giá trị (MFI%B).
- Dialog PRICE có hai bộ chọn `TimeframeSelector`, một cho mỗi chart; hai chart dùng dữ liệu của khung tương ứng.
- Không đổi chart ở màn hình chính, không đổi strategy engine hay marker.

## Không làm

- Không lưu lựa chọn timeframe của dialog qua các lần mở lại (đóng dialog → về cặp mặc định).
- Không đưa lựa chọn vào `ChartUiState`/`ChartViewModel`.
- Không đổi danh sách 6 khung thời gian có sẵn.

## Cách làm đã chọn

**Cách A — state local trong `ChartScreen`.** Dùng 2 biến `mutableStateOf<Timeframe>` cho dialog, đặt lại khi mở dialog PRICE từ timeframe hiện tại và cặp M15/H1 cũ. Tái dùng `TimeframeSelector` có sẵn. Mỗi chart subscribe riêng qua `AppCandleStreams` bằng một helper `produceState` nhỏ, thay cho biến `secondaryCandles` và `LaunchedEffect` đơn hiện tại.

Đã cân nhắc và loại:
- **Cách B (đưa vào ViewModel):** nhớ lựa chọn khi xoay màn hình nhưng chạm vào luồng state ổn định và thêm test; không đáng với yêu cầu này.
- **Bộ chọn trong JS/WebView:** sai lớp, tách state khỏi Compose và nhân đôi nguồn dữ liệu.

## Chi tiết

- `app/src/main/assets/lwc/app.js`: trong `update()`, khi tạo `lines.adx.createPriceLine(...)` (đường ngưỡng ADX), đổi `axisLabelVisible: true` → `false`. Không đổi `price`, `color`, `title`; vẫn giữ `lastValueVisible: true` của histogram ADX.
- `app/src/main/java/.../ui/ChartScreen.kt`:
  - Bỏ `secondaryTimeframe` tính tự động và state `secondaryCandles`.
  - Thêm `dialogTop`/`dialogBottom` local; khi `onFullscreen` chọn PRICE thì gán `dialogTop = state.selectedTimeframe`, `dialogBottom = if (top == M15) H1 else M15`.
  - Thêm helper `@Composable private fun rememberCandles(timeframe: Timeframe)` dùng `produceState` + `AppCandleStreams.observeCandles(...)`, lọc theo `it.interval == timeframe`.
  - Trong nhánh `FullscreenMode.PRICE`: mỗi chart có một `TimeframeSelector` phía trên, dùng `rememberCandles(dialogTop)` / `rememberCandles(dialogBottom)`.
  - Hai nhánh DMI/MFIB vẫn dùng `state.candles` như cũ.
- Không đổi file cấu hình build, manifest, dependency.

## Kiểm tra

- `node` test một lần cho việc map pane (đã dùng ở lỗi trước) không ảnh hưởng.
- `./gradlew testDebugUnitTest` + `assembleDebug` trong proot Ubuntu; đóng gói asset JS mới; gửi APK cho người dùng tự kiểm tra trực quan 2 mục.

## Phần còn lại cho người implements

Không có quyết định nào còn mở; làm đúng chi tiết ở trên.
