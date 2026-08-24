# Giải Thích Cấu Hình Kỹ Thuật

## 1. Lý do giới hạn `maximum-pool-size: 4` cho Supabase Free Tier

### 1.1. Giới hạn kết nối của Supabase Free Tier
Supabase Free Tier (Hobby plan) giới hạn **tối đa 100 kết nối đồng thời** (max_connections = 100) cho từng project. Đây là giới hạn cứng tại cấp độ PostgreSQL.

### 1.2. Phân bổ kết nối hợp lý
Với `maximum-pool-size: 4`, ứng dụng Spring Boot chỉ giữ tối đa 4 kết nối persistent trong pool HikariCP. Điều này đảm bảo:

| Yếu tố | Giải thích |
|--------|------------|
| **Headroom cho các dịch vụ khác** | Supabase cung cấp: Dashboard, Realtime, Auth, Storage, pgbouncer... Mỗi dịch vụ cần kết nối riêng. Để ~90 kết nối cho hệ thống Supabase nội bộ. |
| **Tránh "connection exhaustion"** | Nếu set pool size lớn (ví dụ 20-50), một instance ứng dụng có thể chiếm hết quota, khiến các dịch vụ khác hoặc instance khác không kết nối được. |
| **Phù hợp với workload ETL** | Pipeline nạp tài liệu (batch/ETL) thường chạy tuần tự, không cần concurrency cao. 4 kết nối đủ cho: 1 cho schema init, 1-2 cho embedding batch insert, 1 dự phòng. |
| **Chi phí tài nguyên** | Mỗi kết nối PostgreSQL tốn ~1-2MB RAM server-side. Giữ ít kết nối = tiết kiệm resource cho Supabase. |

### 1.3. Cấu hình bổ sung liên quan
```yaml
hikari:
  maximum-pool-size: 4        # Giới hạn tối đa
  minimum-idle: 2             # Giữ 2 kết nối warm sẵn sàng
  idle-timeout: 30000         # Đóng kết nối idle sau 30s (giải phóng resource)
  connection-timeout: 20000   # Timeout lấy connection từ pool: 20s
```

> **Lưu ý production**: Nếu scale lên multiple instances (K8s, VMs), cần giảm `maximum-pool-size` nữa (ví dụ 2-3 per instance) hoặc dùng **PgBouncer** (transaction pooling) do Supabase cung cấp sẵn ở port 6543.

---

## 2. Phân tích tham số `minChunkSizeChars = 120` trong `TokenTextSplitter`

### 2.1. Ý nghĩa tham số
`TokenTextSplitter(chunkSize=600, minChunkSizeChars=120, maxTokens=10000)`

| Tham số | Giá trị | Vai trò |
|---------|---------|---------|
| `chunkSize` | 600 | Kích thước mục tiêu của mỗi chunk (tính bằng token) |
| `minChunkSizeChars` | **120** | **Ngưỡng tối thiểu ký tự** cho một chunk được chấp nhận |
| `maxTokens` | 10000 | Giới hạn token tối đa cho toàn bộ document đầu vào |

### 2.2. Tác động đến chất lượng RAG (Retrieval-Augmented Generation)

#### ✅ Lợi ích khi set `minChunkSizeChars = 120`:

1. **Loại bỏ chunk quá nhỏ (noise)**
   - Markdown có heading ngắn (`## 3.1 Tiếp nhận`), bullet points đơn lẻ, dòng trống
   - Nếu không có ngưỡng, splitter tạo chunk 10-20 chars → embedding yếu, retrieval trả về rác
   - 120 chars ≈ 20-30 từ → đủ ngữ cảnh tối thiểu cho câu hỏi thực tế

2. **Cân bằng precision/recall**
   - Chunk quá nhỏ → recall cao nhưng precision thấp (nhiều false positive)
   - Chunk quá lớn → precision cao nhưng recall thấp (mất chi tiết, context window wasted)
   - 120 chars là "sweet spot" cho tài liệu quy trình CSKH (có cấu trúc heading + nội dung)

3. **Tối ưu chi phí embedding & storage**
   - Giảm số vector lưu trữ trong pgvector
   - Giảm token tiêu tốn khi gọi embedding model (nomic-embed-text)

#### ⚠️ Rủi ro nếu set quá cao (ví dụ 300-500):

| Vấn đề | Hậu quả |
|--------|---------|
| **Mất thông tin quan trọng** | Heading quan trọng, định nghĩa thuật ngữ, quy trình bước quan trọng bị gộp hoặc bỏ qua |
| **Chunk không đều** | Một số section ngắn (vd: "Lưu ý: Giữ hóa đơn") bị merge vào chunk trước → dilution ngữ cảnh |
| **Retrieval kém cho câu hỏi cụ thể** | User hỏi "Thời gian phản hồi khiếu nại?" → chunk chứa thông tin này bị nhúng trong context dài → similarity score giảm |

#### ⚠️ Rủi ro nếu set quá thấp (ví dụ 20-50):

| Vấn đề | Hậu quả |
|--------|---------|
| **Chunk fragmentation** | Một câu hoàn chỉnh bị cắt làm 2-3 chunk → mất tính mạch lạc |
| **Noise trong vector store** | Nhiều chunk chỉ chứa "### 3.2", "- Đổi hàng", "→" → embedding kém ý nghĩa |
| **Tăng latency query** | Top-K retrieval phải scan qua nhiều vector vô nghĩa hơn |

### 2.3. Khuyến nghị cho tài liệu CRM Markdown

Dựa trên đặc thước tài liệu quy trình CSKH (có heading rõ ràng, bullet points, bảng, đoạn văn trung bình 200-400 chars):

```java
// Cấu hình tối ưu cho CRM docs
new TokenTextSplitter(
    600,      // chunkSize: ~600 token ≈ 450-500 từ tiếng Việt (đủ 1-2 section con)
    120,      // minChunkSizeChars: loại heading đơn lẻ, bullet ngắn, giữ lại paragraph có nghĩa
    10000     // maxTokens: xử lý được doc ~7000 từ (đủ lớn cho mọi quy trình)
)
```

**Kết quả mong đợi:**
- Mỗi chunk đại diện cho 1 ý chính hoàn chỉnh (1 bước quy trình, 1 chính sách, 1 case handling)
- Retrieval trả về context đủ cho LLM sinh câu trả lời chính xác, không bịa đặt
- Vector store gọn nhẹ, query nhanh

---

## 3. Tóm tắt Best Practices

| Cấu hình | Giá trị | Lý do chính |
|----------|---------|-------------|
| `maximum-pool-size` | 4 | Tuân thủ quota 100 connections của Supabase Free Tier, dành headroom cho PgBouncer & services khác |
| `minChunkSizeChars` | 120 | Loại bỏ noise từ Markdown structure, đảm bảo chunk có ngữ cảnh semantic đủ cho RAG retrieval |

> **Tham khảo**: Supabase Docs - Connection Pooling | Spring AI TokenTextSplitter JavaDoc | RAG Chunking Strategies (LangChain, LlamaIndex)