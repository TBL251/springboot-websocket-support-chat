# Chat hỗ trợ khách hàng với WebSocket và Spring Boot

Dự án tìm hiểu cơ chế hoạt động của giao thức WebSocket và vận dụng WebSocket (STOMP + SockJS) cùng Spring Boot để xây dựng chức năng chat hỗ trợ khách hàng theo thời gian thực.

## 1. Cơ chế hoạt động của WebSocket

### WebSocket là gì

WebSocket (RFC 6455) là giao thức truyền thông hai chiều đồng thời (full-duplex) trên một kết nối TCP duy nhất. Sau khi thiết lập kết nối, cả client và server đều có thể chủ động gửi dữ liệu bất cứ lúc nào mà không cần tạo lại HTTP request mới.

### So sánh với các kỹ thuật phổ biến

| Kỹ thuật | Chiều dữ liệu | Đặc điểm |
| --- | --- | --- |
| HTTP Polling | Một chiều (client hỏi) | Client gửi request liên tục theo chu kỳ, tốn băng thông và có độ trễ. |
| Server-Sent Events (SSE) | Một chiều (server đẩy) | Server gửi sự kiện về client qua một kết nối HTTP dài hạn. |
| WebSocket | Hai chiều (full-duplex) | Một kết nối TCP duy nhất, độ trễ thấp, phù hợp chat và cập nhật trực tiếp. |

### Quy trình kết nối

1. **Opening handshake (bắt tay mở kết nối):** Client gửi một HTTP request chứa các header nâng cấp giao thức:
   ```http
   GET /ws-chat HTTP/1.1
   Host: localhost:8080
   Upgrade: websocket
   Connection: Upgrade
   Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==
   Sec-WebSocket-Version: 13
   ```
   Server phản hồi mã `101 Switching Protocols` kèm `Sec-WebSocket-Accept` (tính từ SHA-1 và mã hóa Base64 dựa trên `Sec-WebSocket-Key` và chuỗi GUID chuẩn của RFC 6455). Kể từ lúc này kết nối chuyển sang giao thức WebSocket.

2. **Trao đổi dữ liệu theo khung (frame):** Hai bên gửi nhận dữ liệu dạng frame nhẹ (text, binary). Phần tiêu đề của mỗi frame chỉ từ 2 đến 14 byte, nhỏ hơn nhiều so với HTTP header. Dữ liệu đi từ client lên server được che mặt nạ (masking) theo yêu cầu của chuẩn RFC 6455.

3. **Duy trì kết nối (Ping/Pong):** Hai bên có thể gửi control frame `Ping` và `Pong` để kiểm tra kết nối còn sống và phát hiện ngắt mạng.

4. **Closing handshake (đóng kết nối):** Một bên gửi frame `Close` kèm mã trạng thái. Bên còn lại gửi lại frame `Close` rồi giải phóng kết nối TCP.

```mermaid
sequenceDiagram
    participant C as Client (Browser)
    participant S as Server (Spring Boot)
    C->>S: HTTP GET /ws-chat (Upgrade: websocket, Sec-WebSocket-Key)
    S-->>C: HTTP 101 Switching Protocols (Sec-WebSocket-Accept)
    Note over C,S: Kết nối TCP chuyển sang WebSocket (full-duplex)
    C->>S: Frame (text/binary, có masking)
    S-->>C: Frame (text/binary)
    C->>S: Control frame Ping
    S-->>C: Control frame Pong
    C->>S: Control frame Close
    S-->>C: Control frame Close
```

### STOMP và SockJS trong Spring Boot

WebSocket thô chỉ truyền text hoặc binary mà không định nghĩa cấu trúc kênh (room, topic). Spring Boot thường kết hợp:

- **STOMP:** Giao thức con dạng khung text trên WebSocket, cung cấp mô hình publish/subscribe theo đích (`destination`). Ví dụ: client gửi tin lên `/app/chat/{roomId}/send` và lắng nghe `/topic/rooms/{roomId}`.
- **SockJS:** Thư viện dự phòng cho trình duyệt hoặc mạng proxy chặn WebSocket thuần, tự động chuyển sang HTTP streaming hoặc long polling khi cần.

## 2. Kiến trúc ứng dụng chat hỗ trợ

Luồng dữ liệu trong dự án:

- Endpoint kết nối SockJS/STOMP: `/ws-chat`
- Client gửi yêu cầu lên server qua prefix `/app`:
  - `/app/chat/{roomId}/join`: thông báo khách hàng mở hoặc tham gia phòng
  - `/app/chat/{roomId}/send`: gửi tin nhắn mới vào phòng
  - `/app/chat/{roomId}/leave`: thông báo rời phòng
- Server phát tin nhắn qua Simple Message Broker với prefix `/topic`:
  - `/topic/rooms/{roomId}`: phát tin nhắn cho các thành viên trong phòng
  - `/topic/rooms`: phát danh sách phòng đang hoạt động cho trang nhân viên hỗ trợ
- REST API hỗ trợ tải dữ liệu ban đầu:
  - `GET /api/rooms`: lấy danh sách phòng đang hoạt động
  - `GET /api/rooms/{roomId}/messages`: lấy tối đa 100 tin nhắn gần nhất của phòng

```mermaid
sequenceDiagram
    participant KH as Khách hàng (customer.html)
    participant BE as Spring Boot (ChatController & Broker)
    participant NV as Hỗ trợ (support.html)

    NV->>BE: GET /api/rooms
    BE-->>NV: Danh sách phòng hiện có
    NV->>BE: Kết nối /ws-chat & SUBSCRIBE /topic/rooms

    KH->>BE: Kết nối /ws-chat & SUBSCRIBE /topic/rooms/{roomId}
    KH->>BE: SEND /app/chat/{roomId}/join
    BE-->>KH: Phát JOIN tới /topic/rooms/{roomId}
    BE-->>NV: Cập nhật phòng mới tới /topic/rooms

    NV->>BE: Chọn phòng -> GET /api/rooms/{roomId}/messages
    BE-->>NV: Lịch sử tin nhắn gần nhất
    NV->>BE: SUBSCRIBE /topic/rooms/{roomId}

    KH->>BE: SEND /app/chat/{roomId}/send
    BE-->>KH: Phát tin nhắn tới /topic/rooms/{roomId}
    BE-->>NV: Phát tin nhắn tới /topic/rooms/{roomId}

    NV->>BE: SEND /app/chat/{roomId}/send
    BE-->>KH: Phát phản hồi tới /topic/rooms/{roomId}
    BE-->>NV: Phát phản hồi tới /topic/rooms/{roomId}
```

### Cấu trúc thư mục chính

```text
src/
├── main/
│   ├── java/com/example/supportchat/
│   │   ├── SupportchatApplication.java
│   │   ├── config/WebSocketConfig.java
│   │   ├── controller/ChatController.java
│   │   └── model/ChatMessage.java
│   └── resources/
│       ├── application.properties
│       └── static/
│           ├── index.html
│           ├── customer.html
│           ├── support.html
│           ├── chat.css
│           └── chat.js
└── test/
    └── java/com/example/supportchat/
        ├── SupportchatApplicationTests.java
        └── ChatControllerTest.java
```

## 3. Yêu cầu và cách chạy

### Yêu cầu

- Java 21 (JDK 21)
- Kết nối internet lần đầu để Maven tải thư viện và trình duyệt tải `sockjs-client` cùng `@stomp/stompjs` từ CDN

### Chạy ứng dụng

Trên Windows (PowerShell hoặc CMD):

```powershell
.\mvnw.cmd spring-boot:run
```

Trên macOS/Linux:

```bash
./mvnw spring-boot:run
```

Sau khi khởi động, mở trình duyệt tại `http://localhost:8080`.

### Kiểm thử tính năng chat

1. Mở `http://localhost:8080/support.html` ở tab thứ nhất để đóng vai nhân viên hỗ trợ.
2. Mở `http://localhost:8080/customer.html` ở tab thứ hai, nhập tên và bấm **Bắt đầu chat**.
3. Phòng mới xuất hiện ngay trên thanh bên trái của tab hỗ trợ. Nhấn vào phòng để xem lịch sử và trả lời trực tiếp.

### Chạy unit test

```powershell
.\mvnw.cmd test
```

## 4. Giới hạn hiện tại

Lịch sử tin nhắn và danh sách phòng được lưu trong bộ nhớ RAM (`ConcurrentHashMap`), giới hạn 100 tin nhắn mỗi phòng. Khi khởi động lại ứng dụng dữ liệu cũ sẽ mất. Bản demo cũng chưa có xác thực tài khoản nhân viên hỗ trợ. Nếu đưa vào dùng thực tế cần bổ sung cơ sở dữ liệu và phân quyền Spring Security.
