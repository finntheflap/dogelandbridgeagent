# DogelandBridgeAgent

Paper plugin (agent) cho hệ thống Dogeland: poll API web để nhận **lệnh moderation**
(ban/kick/mute…) và **lệnh shop theo server**, rồi chạy chúng trên console của server.
Ngoài ra hỗ trợ đọc dữ liệu item từ **MMOItems** (`mmodescribe`) để gửi ngược về web.

- `groupId`: `vn.dogeland`
- `artifactId`: `dogeland-bridge-agent`
- `main`: `vn.dogeland.bridgeagent.BridgeAgent`
- API Paper: `1.20` (build target Java 21, chạy tốt trên Paper 1.21.x)

## Cách hoạt động

1. Mỗi `poll-seconds` giây, agent gọi `GET {web-url}/bridge/commands?after={lastId}`
   (kèm `&server={server-name}` nếu có) với header `x-bridge-token`.
2. Mỗi lệnh trả về được chạy trên console qua `Bukkit.dispatchCommand`.
   - Lệnh đặc biệt `mmodescribe <shopItemId> <type> <id>` sẽ đọc item từ MMOItems
     và POST kết quả về `{web-url}/shop/item-data`.
3. Con trỏ lệnh (`lastId`) được lưu vào `command-cursor.txt` trong data folder để
   không chạy lại lệnh cũ sau khi restart. Lần đầu khởi tạo lấy từ `{web-url}/bridge/cursor`.

## Cấu hình (`config.yml`)

| Khóa | Mô tả |
|------|-------|
| `web-url` | Địa chỉ API web. **Phải** dùng `https` + domain (web bật SSL, `http` bị 301 redirect mà HttpClient không tự follow). |
| `token` | Phải khớp `BRIDGE_TOKEN` trong `apps/api/.env` của web. |
| `server-name` | Tên server NÀY, khớp đúng tên trong `velocity.toml`. Để trống = chỉ nhận lệnh moderation, không nhận lệnh shop. |
| `poll-seconds` | Chu kỳ hỏi web có lệnh mới (mặc định 3). |

## Build

```bash
mvn clean package
```

Kết quả: `target/DogelandBridgeAgent-1.0.6.jar` → copy vào thư mục `plugins/` của server Paper.

## Phụ thuộc khi chạy

- Paper 1.20+ (cung cấp sẵn Gson + Adventure lúc runtime).
- MMOItems — *tùy chọn*, chỉ cần nếu dùng tính năng `mmodescribe`. Plugin nạp qua
  reflection nên không cần phụ thuộc lúc build.
