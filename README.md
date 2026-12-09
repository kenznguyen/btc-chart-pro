# BTC Chart Pro

App Android xem chart **BTCUSDT.P** (Binance USDⓈ-M Futures) realtime kiểu TradingView:
nến, Bollinger Bands, DMI/ADX và MFI &amp; %B.

## Tính năng

- 6 khung thời gian: `1m 5m 15m 1h 4h 1D`, lịch sử tối đa 3000 nến (REST phân trang 1500 nến/request) + stream realtime (WebSocket).
- Chart Lightweight Charts chạy trong WebView: nến, Bollinger Bands, DMI/ADX, MFI &amp; %B.
- StrategyEngine mô phỏng Entry M15 + lọc H1, Take Profit, DCA, Soft/Emergency Stop Loss,
  phí và trượt giá; state lưu dạng JSON.
- Cảnh báo chiến lược chạy bằng foreground service: lọc theo `Off/Entry/Exit/All`,
  bật/tắt LONG/SHORT và từng loại sự kiện, âm thanh/rung, lịch sử trong app,
  action `Tắt 1 giờ` và `Mở chart` trên notification.
- Hai chiến lược song song: RSI (cắt 30/70 + ROE ≥ 5%) và MFI (combined cắt 10/60 + ADX màu + ROE ≥ 5%);
  mỗi nhóm lệnh gắn nguồn (`RSI`/`MFI`), hiển thị trên marker chart và thông báo.
- Giới hạn 100 marker gần nhất trên chart; cache sự kiện để mở app ngay có nhãn.
- Dark mode theo hệ thống, nhớ mức zoom riêng cho từng khung thời gian.
- Không cần API key: chỉ dùng dữ liệu công khai của Binance.

## Yêu cầu

- Android 7.0+ (`minSdk 24`).
- JDK 17+ và Android SDK 37 để build.

## Build và chạy

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Kiểm tra chất lượng:

```bash
./gradlew testDebugUnitTest lint
```

## Ký bản release

Bản release dùng keystore riêng. Khai báo trong `local.properties` (đã git-ignore) hoặc biến môi trường:

```properties
RELEASE_STORE_FILE=/duong/dan/release.jks
RELEASE_STORE_PASSWORD=...
RELEASE_KEY_ALIAS=...
RELEASE_KEY_PASSWORD=...
```

Thiếu cấu hình thì `assembleRelease` báo lỗi; có thể build tạm bằng debug key với `-PallowDebugSigning`.

## CI / Release

Workflow `.github/workflows/android.yml`:

- push `main` / pull request: unit test, lint, build debug.
- push tag `v*`: build APK release có ký và tạo GitHub Release.

Repository secrets cần có: `RELEASE_STORE_BASE64`, `RELEASE_STORE_PASSWORD`,
`RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`.

## Kiến trúc

```
app/src/main/
  assets/lwc/                 chart JS (Lightweight Charts + app.js)
  java/com/kenznguyen/btcchart/
    data/                     REST + WebSocket Binance, merge, retry, shared streams
    domain/                   Candle, Timeframe, merge
    chart/lwc/                chỉ báo, WebView host
    chart/webview/            payload JSON gửi JS, bridge
    strategy/                 StrategyEngine mô phỏng Entry/TP/DCA/SL, state JSON
    notification/             foreground service, alert settings, lịch sử, âm thanh
    ui/                       Compose UI, ViewModel, cài đặt
  res/                        strings, theme, icon
app/src/test/                 JVM unit tests
```

## Chỉ báo và cách đọc

### Bollinger Bands & %B

- **Dải Bollinger**: SMA 20 của close ± 2 độ lệch chuẩn (dân số). Vẽ ở pane giá chính.
- **%B**: vị trí giá trong dải, `(close − lower) / (upper − lower)`; 1 = chạm dải trên, 0 = chạm dải dưới.
- **Cách đọc**: giá chạm/vượt dải trên là quá mua ngắn hạn, dưới dải dưới là quá bán; dải co hẹp
  là biến động thấp, dải mở rộng là biến động tăng.

### DMI & ADX

- `+DI`/`−DI` (14) so sánh lực tăng/giảm; ADX (14) đo độ mạnh xu hướng, ngưỡng mặc định 20.
- **Cách đọc**: ADX > 20 và đang tăng → xu hướng đáng tin; `+DI > −DI` là xu hướng tăng,
  ngược lại là giảm. ADX thấp là thị trường đi ngang.

### MFI & %B

- **MFI(14)**: money flow index từ HLC3 và volume, chuẩn hoá `(MFI − 20) / 60`.
- **Price %B**: Bollinger %B (20, 2) trên HLC3.
- **Combined**: kết hợp MFI và Price %B; > 1 (đỏ) là quá mua, < 0 (xanh) là quá bán.
- **Cách đọc**: Combined cắt lên/vượt ngưỡng cao cảnh báo quá mua; cắt xuống ngưỡng thấp cảnh báo quá bán.

### StrategyEngine (mô phỏng)

- Entry: M15 RSI cắt qua 30/70, lọc H1 bằng `+DI`/`−DI` và ADX > 20.
- TP khi ROE ≥ 5% và MFI%B combined vào vùng ngược chiều (> 0.933 với LONG, < 0.067 với SHORT)
  trong khi ADX M15 ≥ 20, đang tăng và +DI/−DI cùng hướng nến; DCA khi ROE ≤ −20%, ADX M15 > 45, RSI đúng hướng.
- Soft SL khi ROE ≤ −35%, H1 đảo chiều, ADX H1 > 35 và 2 nến xác nhận; Emergency SL ở −90% ROE.
- Đòn bẩy 13x, phí taker 0,05%/chiều, trượt giá 5 bps. Chỉ mô phỏng, không đặt lệnh.
- **Pyramiding**: tối đa 6 nhóm, chỉ mở cùng chiều. Mỗi nhóm = 1 Entry + các DCA của Entry đó.
  Margin mỗi nhóm là 20% số dư và chịu guard tích lũy (`available = balance − tổng margin đã reserve`);
  với số dư 100 ban đầu thực tế mở được tối đa 5 nhóm, cho đến khi có lãi hoặc có nhóm bị đóng.
- **Đóng theo nhóm**: Emergency, Soft và TP chỉ đóng các nhóm tự đạt điều kiện (theo `avgEntry` riêng),
  không đóng toàn bộ. DCA áp dụng cho mọi nhóm thỏa điều kiện, theo thứ tự `entryTime` tăng dần.
- State JSON lưu danh sách `positions` (tương thích key `position` cũ); mỗi event có `groupKey`
  để phân biệt nhiều nhóm đóng trong cùng một nến.

### Cảnh báo chiến lược

- `AlertMode`: `Off` không báo, `Entry` chỉ Entry/DCA, `Exit` chỉ TP/SL, `All` tất cả.
- Có thể tắt riêng LONG/SHORT và từng loại: Entry, DCA, Take Profit, Soft SL, Emergency SL.
- Chọn âm thanh/rung; notification có action tắt cảnh báo 1 giờ hoặc mở chart.
- Foreground service theo dõi M15 + H1, lưu state/vị thế và chống gửi trùng trong SharedPreferences.
- Android có thể giới hạn thời gian chạy nền; mở lại app để khởi động dịch vụ khi cần.

### Đọc nhanh

1. Xu hướng: DMI/ADX (ADX > 20, `+DI` so với `−DI`).
2. Vị trí giá: Bollinger Bands và %B.
3. Động lượng dòng tiền: MFI & Combined.

## Ghi chú

- App chỉ xem dữ liệu: không đặt lệnh, không order book, không lưu API key.
- Dữ liệu Binance có thể trễ hoặc gián đoạn; đây không phải lời khuyên đầu tư.
