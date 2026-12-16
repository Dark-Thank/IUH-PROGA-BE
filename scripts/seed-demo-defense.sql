-- =============================================================================
-- IUH-PROGA — BỘ DỮ LIỆU DEMO CHÍNH THỨC (MỐC THỜI GIAN: THỨ 4, 16/12/2026)
-- =============================================================================
-- CAM KẾT AN TOÀN:
--   - TUYỆT ĐỐI KHÔNG đụng vào proga_auth_db (giữ nguyên 100% users, mật khẩu BCrypt, email).
--   - Ánh xạ tự động user_id thật từ proga_auth_db (tập trung vào son_luu, lead_khanh, duy_dev
--     cùng toàn bộ thành viên khác trong hệ thống).
--   - Quy mô đầy đủ cho báo cáo phản biện:
--       3 Workspaces | 4 Spaces | 14 Sprints | 72 Tasks | 38 Bình luận | 36 Nhật ký | 16 Thông báo
--   - Timeline khớp Thứ 4 ngày 16/12/2026, có task trễ từ Sprint 2 & Sprint 3,
--     có task chưa phân công ở cả Sprint hiện tại lẫn Sprint sắp tới (FUTURE).
--
-- Cách chạy:
--   Azure VM (Linux)  : sed -i 's/\r$//' scripts/reset-demo-data.sh && bash scripts/reset-demo-data.sh
--   Local (Windows)   : .\scripts\reset-demo-data.ps1
-- =============================================================================

\set ON_ERROR_STOP on

-- =============================================================================
-- 1. WORKSPACE SERVICE DATABASE (proga_workspace_db)
-- =============================================================================
\c proga_workspace_db;

TRUNCATE TABLE
    task_notes,
    workspace_logs,
    tasks,
    sprints,
    space_members,
    spaces,
    workspace_members,
    workspaces
RESTART IDENTITY CASCADE;

-- -----------------------------------------------------------------------------
-- 1.1 WORKSPACES (3 Workspaces độc lập)
-- -----------------------------------------------------------------------------
INSERT INTO workspaces (id, name, description, owner_id, created_at) VALUES
(1,
 'Phòng Kỹ Thuật Phần Mềm — IUH TechLab',
 'Không gian điều hành các dự án nghiên cứu và phát triển phần mềm nòng cốt theo mô hình Agile Scrum kết hợp bộ ba AI Agents hỗ trợ ra quyết định.',
 :u_son,
 TIMESTAMP '2026-11-05 08:30:00'),
(2,
 'Trung Tâm Chuyển Đổi Số — Dự Án Doanh Nghiệp',
 'Không gian triển khai các giải pháp số hóa vận hành, cổng thanh toán trực tuyến và hệ thống quản lý chuỗi dịch vụ cho đối tác.',
 :u_khanh,
 TIMESTAMP '2026-11-18 09:00:00'),
(3,
 'Nhóm Nghiên Cứu AI & Dữ Liệu — IUH Research',
 'Không gian nghiên cứu ứng dụng mô hình ngôn ngữ lớn, kiến trúc RAG và tự động hóa quy trình kỹ thuật phần mềm.',
 :u_son,
 TIMESTAMP '2026-11-28 08:45:00');

-- Workspace Members (Role: 1=ADMIN, 2=PM, 3=MEMBER, 4=ASSISTANT)
INSERT INTO workspace_members (workspace_id, user_id, role_id, status, joined_at) VALUES
-- Workspace 1: Đầy đủ đội ngũ (son_luu = PM, khanh = ASSISTANT, duy = MEMBER + các bạn khác)
(1, :u_son,    2, 'ACCEPTED', TIMESTAMP '2026-11-05 08:30:00'),
(1, :u_khanh,  4, 'ACCEPTED', TIMESTAMP '2026-11-05 09:00:00'),
(1, :u_duy,    3, 'ACCEPTED', TIMESTAMP '2026-11-05 09:15:00'),
(1, :u_pm2,    2, 'ACCEPTED', TIMESTAMP '2026-11-06 08:30:00'),
(1, :u_asst,   4, 'ACCEPTED', TIMESTAMP '2026-11-06 09:00:00'),
(1, :u_tri,    3, 'ACCEPTED', TIMESTAMP '2026-11-06 09:30:00'),
(1, :u_nam,    3, 'ACCEPTED', TIMESTAMP '2026-11-06 10:00:00'),
(1, :u_hoa,    3, 'ACCEPTED', TIMESTAMP '2026-11-07 08:30:00'),
(1, :u_thao,   3, 'ACCEPTED', TIMESTAMP '2026-11-07 09:00:00'),
(1, :u_bao,    3, 'ACCEPTED', TIMESTAMP '2026-11-07 09:30:00'),
(1, :u_linh,   3, 'ACCEPTED', TIMESTAMP '2026-11-07 10:00:00'),
-- Workspace 2: khanh = PM chính, son_luu = PM phối hợp, duy = Member chủ lực
(2, :u_khanh,  2, 'ACCEPTED', TIMESTAMP '2026-11-18 09:00:00'),
(2, :u_son,    2, 'ACCEPTED', TIMESTAMP '2026-11-18 09:15:00'),
(2, :u_asst,   4, 'ACCEPTED', TIMESTAMP '2026-11-19 08:30:00'),
(2, :u_duy,    3, 'ACCEPTED', TIMESTAMP '2026-11-19 09:00:00'),
(2, :u_nam,    3, 'ACCEPTED', TIMESTAMP '2026-11-19 09:30:00'),
(2, :u_tri,    3, 'ACCEPTED', TIMESTAMP '2026-11-20 08:30:00'),
(2, :u_linh,   3, 'ACCEPTED', TIMESTAMP '2026-11-20 09:00:00'),
-- Workspace 3: AI Research
(3, :u_son,    2, 'ACCEPTED', TIMESTAMP '2026-11-28 08:45:00'),
(3, :u_khanh,  4, 'ACCEPTED', TIMESTAMP '2026-11-28 09:00:00'),
(3, :u_duy,    3, 'ACCEPTED', TIMESTAMP '2026-11-28 09:30:00'),
(3, :u_thao,   3, 'ACCEPTED', TIMESTAMP '2026-11-28 10:00:00'),
(3, :u_hoa,    3, 'ACCEPTED', TIMESTAMP '2026-11-29 08:30:00')
ON CONFLICT (workspace_id, user_id) DO NOTHING;

-- -----------------------------------------------------------------------------
-- 1.2 SPACES (4 Dự án chuyên nghiệp — Mốc hiện tại: 16/12/2026)
-- -----------------------------------------------------------------------------
INSERT INTO spaces (id, workspace_id, name, start_date, end_date, is_private, created_at) VALUES
(1, 1,
 'Hệ Thống Quản Lý Dự Án Tích Hợp AI — IUH-PROGA',
 TIMESTAMP '2026-11-09 08:00:00',
 TIMESTAMP '2027-01-10 18:00:00',
 false,
 TIMESTAMP '2026-11-08 09:00:00'),
(2, 1,
 'Nền Tảng Y Tế Số & Khám Bệnh Từ Xa Telehealth',
 TIMESTAMP '2026-11-16 08:00:00',
 TIMESTAMP '2027-01-05 18:00:00',
 false,
 TIMESTAMP '2026-11-15 09:00:00'),
(3, 2,
 'Cổng Thanh Toán & Quản Lý Chuỗi Nhà Hàng POS',
 TIMESTAMP '2026-11-23 08:00:00',
 TIMESTAMP '2027-01-08 18:00:00',
 false,
 TIMESTAMP '2026-11-22 09:00:00'),
(4, 3,
 'Hệ Thống Tri Thức RAG & Phân Tích Tài Liệu Doanh Nghiệp',
 TIMESTAMP '2026-12-01 08:00:00',
 TIMESTAMP '2027-01-12 18:00:00',
 false,
 TIMESTAMP '2026-11-30 09:00:00');

-- Space Members (Space 1: son_luu = PM (2), khanh = ASSISTANT (4), duy = MEMBER (3) -> đủ 3 tầng RBAC trên đúng 3 tài khoản test chính!)
INSERT INTO space_members (space_id, user_id, role_id, joined_at) VALUES
-- Space 1: IUH-PROGA (đủ toàn bộ đội ngũ)
(1, :u_son,    2, TIMESTAMP '2026-11-08 09:00:00'),
(1, :u_khanh,  4, TIMESTAMP '2026-11-08 09:05:00'),
(1, :u_duy,    3, TIMESTAMP '2026-11-08 09:10:00'),
(1, :u_pm2,    2, TIMESTAMP '2026-11-08 09:15:00'),
(1, :u_asst,   4, TIMESTAMP '2026-11-08 09:20:00'),
(1, :u_tri,    3, TIMESTAMP '2026-11-08 09:25:00'),
(1, :u_nam,    3, TIMESTAMP '2026-11-08 09:30:00'),
(1, :u_hoa,    3, TIMESTAMP '2026-11-08 09:35:00'),
(1, :u_thao,   3, TIMESTAMP '2026-11-08 09:40:00'),
(1, :u_bao,    3, TIMESTAMP '2026-11-08 09:45:00'),
(1, :u_linh,   3, TIMESTAMP '2026-11-08 09:50:00'),
-- Space 2: Telehealth (son_luu = PM, khanh = PM kỹ thuật, duy = Member)
(2, :u_son,    2, TIMESTAMP '2026-11-15 09:00:00'),
(2, :u_khanh,  2, TIMESTAMP '2026-11-15 09:10:00'),
(2, :u_asst,   4, TIMESTAMP '2026-11-15 09:15:00'),
(2, :u_duy,    3, TIMESTAMP '2026-11-15 09:20:00'),
(2, :u_tri,    3, TIMESTAMP '2026-11-15 09:25:00'),
(2, :u_hoa,    3, TIMESTAMP '2026-11-15 09:30:00'),
(2, :u_bao,    3, TIMESTAMP '2026-11-15 09:35:00'),
-- Space 3: POS Nhà hàng (khanh = PM chính, son_luu = PM phối hợp, duy = Member)
(3, :u_khanh,  2, TIMESTAMP '2026-11-22 09:00:00'),
(3, :u_son,    2, TIMESTAMP '2026-11-22 09:10:00'),
(3, :u_asst,   4, TIMESTAMP '2026-11-22 09:15:00'),
(3, :u_duy,    3, TIMESTAMP '2026-11-22 09:20:00'),
(3, :u_nam,    3, TIMESTAMP '2026-11-22 09:25:00'),
(3, :u_linh,   3, TIMESTAMP '2026-11-22 09:30:00'),
-- Space 4: RAG Research
(4, :u_son,    2, TIMESTAMP '2026-11-30 09:00:00'),
(4, :u_khanh,  4, TIMESTAMP '2026-11-30 09:10:00'),
(4, :u_duy,    3, TIMESTAMP '2026-11-30 09:15:00'),
(4, :u_thao,   3, TIMESTAMP '2026-11-30 09:20:00'),
(4, :u_hoa,    3, TIMESTAMP '2026-11-30 09:25:00')
ON CONFLICT (space_id, user_id) DO NOTHING;

-- -----------------------------------------------------------------------------
-- 1.3 SPRINTS (14 Sprints khớp chặt mốc Thứ 4 ngày 16/12/2026)
-- -----------------------------------------------------------------------------
INSERT INTO sprints (id, space_id, name, goal, status, start_date, end_date, created_at) VALUES
-- === SPACE 1: IUH-PROGA (6 Sprints: 3 CLOSED, 1 ACTIVE chứa 16/12/2026, 2 FUTURE) ===
(1, 1, 'Sprint 1: Khởi Tạo Kiến Trúc Microservices & Bảo Mật JWT',
 'Thiết kế 4 cơ sở dữ liệu PostgreSQL phân tán, dựng Eureka Server, API Gateway, Auth Service bảo mật JWT và giao diện xác thực.',
 'CLOSED', TIMESTAMP '2026-11-09 08:00:00', TIMESTAMP '2026-11-18 18:00:00', TIMESTAMP '2026-11-08 10:00:00'),

(2, 1, 'Sprint 2: Quản Lý Workspace, Phân Quyền 3 Tầng & Kanban',
 'Phát triển đầy đủ CRUD Workspace/Space, phân quyền 3 tầng PM/Assistant/Member, bảng Kanban 4 cột kéo thả và hồ sơ cá nhân.',
 'CLOSED', TIMESTAMP '2026-11-19 08:00:00', TIMESTAMP '2026-11-28 18:00:00', TIMESTAMP '2026-11-18 17:00:00'),

(3, 1, 'Sprint 3: WebSocket Thời Gian Thực, Rollover & AI Phân Rã',
 'Hoàn thiện đồng bộ WebSocket STOMP, tự động chuyển tiếp việc khi đóng Sprint, luồng Email thông báo và Requirement Agent 3 bước.',
 'CLOSED', TIMESTAMP '2026-11-29 08:00:00', TIMESTAMP '2026-12-08 18:00:00', TIMESTAMP '2026-11-28 17:00:00'),

(4, 1, 'Sprint 4: Bộ Ba AI Agents, Email OTP & Tối Ưu Vận Hành',
 'Hoàn thiện AI Cảnh báo Rủi ro, AI Tổng hợp Báo cáo xuất Excel 3 trang tính, Quên mật khẩu OTP, tối ưu Redis Cache và Mobile Kanban.',
 'ACTIVE', TIMESTAMP '2026-12-09 08:00:00', TIMESTAMP '2026-12-20 18:00:00', TIMESTAMP '2026-12-08 17:00:00'),

(5, 1, 'Sprint 5: Kiểm Thử Hệ Thống UAT, Mobile & Bảo Mật Đầu Cuối',
 'Chạy toàn bộ kịch bản kiểm thử hộp đen/hộp trắng, kiểm thử chịu tải API Gateway, kiểm tra tương thích Mobile và vá lỗi bảo mật.',
 'FUTURE', TIMESTAMP '2026-12-21 08:00:00', TIMESTAMP '2026-12-30 18:00:00', TIMESTAMP '2026-12-08 17:30:00'),

(6, 1, 'Sprint 6: Đóng Gói Triển Khai Production & Hoàn Thiện Bảo Vệ',
 'Hoàn thiện giám sát vận hành trên Azure VM, sao lưu dữ liệu tự động, viết tài liệu đặc tả triển khai và diễn tập bảo vệ khóa luận.',
 'FUTURE', TIMESTAMP '2026-12-31 08:00:00', TIMESTAMP '2027-01-10 18:00:00', TIMESTAMP '2026-12-08 17:45:00'),

-- === SPACE 2: TELEHEALTH (3 Sprints) ===
(7, 2, 'Sprint 1: Hồ Sơ Bệnh Án Điện Tử EHR & Mã Hóa AES-256',
 'Thiết kế CSDL bệnh án điện tử tuân thủ Thông tư 46/2018/TT-BYT và lớp mã hóa dữ liệu nhạy cảm.',
 'CLOSED', TIMESTAMP '2026-11-16 08:00:00', TIMESTAMP '2026-11-30 18:00:00', TIMESTAMP '2026-11-15 10:00:00'),

(8, 2, 'Sprint 2: Đặt Lịch Khám Bác Sĩ & Tư Vấn Video WebRTC',
 'Xây dựng đặt lịch theo chuyên khoa, phòng khám video 1-1 WebRTC và kê đơn thuốc điện tử xuất PDF.',
 'ACTIVE', TIMESTAMP '2026-12-01 08:00:00', TIMESTAMP '2026-12-19 18:00:00', TIMESTAMP '2026-11-30 17:00:00'),

(9, 2, 'Sprint 3: Nhắc Lịch Uống Thuốc & Kiểm Thử Chịu Tải',
 'Triển khai nhắc lịch uống thuốc tự động qua Email và kiểm thử chất lượng phòng gọi video trên mạng 4G.',
 'FUTURE', TIMESTAMP '2026-12-20 08:00:00', TIMESTAMP '2027-01-05 18:00:00', TIMESTAMP '2026-11-30 17:30:00'),

-- === SPACE 3: POS NHÀ HÀNG (3 Sprints) ===
(10, 3, 'Sprint 1: Sơ Đồ Bàn Ăn Trực Tuyến & Quét Mã QR Gọi Món',
 'Hoàn thiện quản lý thực đơn, sơ đồ bàn ăn theo tầng và luồng khách tự quét mã QR gọi món tại bàn.',
 'CLOSED', TIMESTAMP '2026-11-23 08:00:00', TIMESTAMP '2026-12-06 18:00:00', TIMESTAMP '2026-11-22 10:00:00'),

(11, 3, 'Sprint 2: Màn Hình Bếp KDS Thời Gian Thực & Thanh Toán VNPAY',
 'Đẩy đơn món tức thì xuống bếp qua WebSocket, xử lý IPN Callback VNPAY và đối soát hóa đơn theo ca.',
 'ACTIVE', TIMESTAMP '2026-12-07 08:00:00', TIMESTAMP '2026-12-21 18:00:00', TIMESTAMP '2026-12-06 17:00:00'),

(12, 3, 'Sprint 3: Báo Cáo Doanh Thu Chuỗi & Kiểm Thử Tách Hóa Đơn',
 'Tổng hợp doanh thu đa chi nhánh, cảnh báo tồn kho nguyên liệu và kiểm thử tách/gộp bàn giờ cao điểm.',
 'FUTURE', TIMESTAMP '2026-12-22 08:00:00', TIMESTAMP '2027-01-08 18:00:00', TIMESTAMP '2026-12-06 17:30:00'),

-- === SPACE 4: RAG RESEARCH (2 Sprints) ===
(13, 4, 'Sprint 1: Bộ Bóc Tách Tài Liệu PDF/DOCX & Chuẩn Hóa Chunking',
 'Xây dựng pipeline trích xuất văn bản bằng Apache Tika, lọc bảng biểu và chuẩn hóa bộ 12 mẫu tri thức ngành.',
 'ACTIVE', TIMESTAMP '2026-12-01 08:00:00', TIMESTAMP '2026-12-20 18:00:00', TIMESTAMP '2026-11-30 10:00:00'),

(14, 4, 'Sprint 2: Đánh Giá Độ Chính Xác Prompt & Tối Ưu Chi Phí Token',
 'Đo lường độ chính xác đầu ra JSON, kiểm thử cơ chế bộ nhớ đệm theo dấu vân tay dữ liệu và viết báo cáo thực nghiệm.',
 'FUTURE', TIMESTAMP '2026-12-21 08:00:00', TIMESTAMP '2027-01-12 18:00:00', TIMESTAMP '2026-11-30 10:30:00');

-- =============================================================================
-- 1.4 TASKS — SPACE 1: IUH-PROGA (47 Tasks siêu chi tiết, bám mốc 16/12/2026)
-- =============================================================================
INSERT INTO tasks (id, space_id, sprint_id, title, description, status, priority, owner_id, start_date, due_date, created_at, is_deleted) VALUES
-- -----------------------------------------------------------------------------
-- SPRINT 1 (CLOSED: 09/11 – 18/11/2026) — 6/6 DONE
-- -----------------------------------------------------------------------------
(1, 1, 1,
 'Thiết kế kiến trúc Microservices & lược đồ 4 CSDL PostgreSQL độc lập',
 'Thiết kế sơ đồ phân tách dữ liệu theo từng miền nghiệp vụ (auth, workspace, ai, notification), chuẩn hóa khóa chính, chỉ mục tìm kiếm và kịch bản khởi tạo tự động.

### 📋 Các bước thực hiện:
- [x] Vẽ sơ đồ ERD cho 4 cơ sở dữ liệu độc lập
- [x] Chuẩn hóa bảng users, roles, workspaces, spaces, sprints, tasks
- [x] Viết script init-databases.sql chạy tự động trong Docker',
 'DONE', 'URGENT', :u_son, TIMESTAMP '2026-11-09 08:30:00', TIMESTAMP '2026-11-11 18:00:00', TIMESTAMP '2026-11-09 08:00:00', false),

(2, 1, 1,
 'Cấu hình Eureka Discovery Server & Spring Cloud API Gateway',
 'Thiết lập trung tâm định tuyến API Gateway (port 8080), cấu hình chính sách CORS cho localhost và Vercel production, cân bằng tải động qua Eureka Server.

### 📋 Các bước thực hiện:
- [x] Cấu hình tuyến đường cho 4 microservices nghiệp vụ
- [x] Thiết lập response-timeout 120s cho luồng gọi AI
- [x] Xác minh toàn bộ service đăng ký ổn định trên Eureka',
 'DONE', 'URGENT', :u_khanh, TIMESTAMP '2026-11-09 09:00:00', TIMESTAMP '2026-11-12 18:00:00', TIMESTAMP '2026-11-09 08:15:00', false),

(3, 1, 1,
 'Xây dựng Auth Service với bảo mật JWT & mã hóa mật khẩu BCrypt',
 'Triển khai đầy đủ API Đăng ký, Đăng nhập, kiểm tra trùng Email không phân biệt hoa thường (HTTP 409) và bộ lọc xác thực JWT Bearer Token.

### 📋 Các bước thực hiện:
- [x] Triển khai JwtTokenProvider và CustomUserDetailsService
- [x] Áp dụng ràng buộc đầu vào với Jakarta Validation
- [x] Xử lý ngoại lệ trùng tài khoản trả mã HTTP 409 rõ ràng',
 'DONE', 'URGENT', :u_tri, TIMESTAMP '2026-11-10 08:30:00', TIMESTAMP '2026-11-14 18:00:00', TIMESTAMP '2026-11-10 08:00:00', false),

(4, 1, 1,
 'Xây dựng khung giao diện Next.js 16, Layout Dashboard & Auth UI',
 'Khởi tạo dự án Frontend Next.js 16 + TypeScript + TailwindCSS, thiết kế luồng Đăng nhập, Đăng ký có thông báo lỗi chi tiết và bố cục Dashboard chuẩn.

### 📋 Các bước thực hiện:
- [x] Cấu hình Axios Interceptor tự động đính kèm JWT Token
- [x] Thiết kế màn hình Đăng nhập và Đăng ký căn giữa hiện đại
- [x] Kết nối xác thực phiên đăng nhập với API /auth/me',
 'DONE', 'HIGH', :u_duy, TIMESTAMP '2026-11-11 08:30:00', TIMESTAMP '2026-11-15 18:00:00', TIMESTAMP '2026-11-11 08:00:00', false),

(5, 1, 1,
 'Đóng gói Docker Compose đa container cho 6 Microservices & Redis',
 'Viết Dockerfile multi-stage cho các dịch vụ Java 21, cấu hình healthcheck PostgreSQL 16, Redis và giới hạn bộ nhớ JVM phù hợp máy ảo Azure.

### 📋 Các bước thực hiện:
- [x] Tối ưu lớp cache Maven trong Dockerfile giảm thời gian build
- [x] Thiết lập biến môi trường tách biệt giữa Local và Production
- [x] Kiểm tra khởi chạy đồng bộ toàn bộ 8 container',
 'DONE', 'HIGH', :u_khanh, TIMESTAMP '2026-11-13 08:30:00', TIMESTAMP '2026-11-17 18:00:00', TIMESTAMP '2026-11-13 08:00:00', false),

(6, 1, 1,
 'Thiết kế Trang chủ giới thiệu hệ thống & kiến trúc Bộ Ba AI Agents',
 'Xây dựng trang Landing Page toàn màn hình giới thiệu đúng 3 tác tử AI thực tế, bảng Kanban 4 cột và các điểm mạnh kỹ thuật của IUH-PROGA.

### 📋 Các bước thực hiện:
- [x] Thiết kế thanh điều hướng nối mượt tới từng khu vực nội dung
- [x] Xây dựng hộp thoại trải nghiệm nhanh 3 AI Agents trên trang chủ
- [x] Kiểm thử hiển thị trên màn hình rộng và thiết bị di động',
 'DONE', 'MEDIUM', :u_nam, TIMESTAMP '2026-11-14 08:30:00', TIMESTAMP '2026-11-18 18:00:00', TIMESTAMP '2026-11-14 08:00:00', false),

-- -----------------------------------------------------------------------------
-- SPRINT 2 (CLOSED: 19/11 – 28/11/2026) — 6 DONE + 1 TASK TRỄ TỪ SPRINT 2!
-- -----------------------------------------------------------------------------
(7, 1, 2,
 'Phát triển API Quản lý Workspace, Space & Mời thành viên qua Email',
 'Xây dựng toàn bộ API CRUD Workspace, Space, quản lý thành viên tham gia và tách biệt dữ liệu nghiêm ngặt giữa các không gian làm việc.

### 📋 Các bước thực hiện:
- [x] Triển khai WorkspaceController và SpaceController
- [x] Xử lý mời thành viên theo Email có kiểm tra trùng lặp
- [x] Kiểm thử tách biệt dữ liệu giữa nhiều Workspace',
 'DONE', 'URGENT', :u_khanh, TIMESTAMP '2026-11-19 08:30:00', TIMESTAMP '2026-11-22 18:00:00', TIMESTAMP '2026-11-19 08:00:00', false),

(8, 1, 2,
 'Triển khai cơ chế phân quyền 3 tầng PM – Assistant – Member',
 'Kiểm soát quyền truy cập ở cả Backend lẫn Frontend: PM quản trị toàn quyền, Assistant hỗ trợ điều phối và kiểm tra sơ bộ, Member thực thi và nộp duyệt.

### 📋 Các bước thực hiện:
- [x] Xây dựng kiểm tra quyền trên các endpoint duyệt việc và đóng Sprint
- [x] Ẩn/hiện các nút điều hành theo vai trò trong Space
- [x] Kiểm thử truy cập trái phép từ tài khoản Member',
 'DONE', 'URGENT', :u_son, TIMESTAMP '2026-11-19 09:00:00', TIMESTAMP '2026-11-23 18:00:00', TIMESTAMP '2026-11-19 08:30:00', false),

(9, 1, 2,
 'Xây dựng Bảng Kanban 4 cột kéo thả & luồng Kiểm duyệt chất lượng',
 'Phát triển giao diện bảng Kanban 4 trạng thái (Cần làm, Đang thực hiện, Chờ duyệt, Đã hoàn thành); thành viên hoàn thành công việc tự động đẩy sang Chờ duyệt.

### 📋 Các bước thực hiện:
- [x] Triển khai kéo thả mượt mà giữa 4 cột trạng thái
- [x] Thêm nút Duyệt hoàn thành và Yêu cầu sửa kèm ghi chú
- [x] Hiển thị nhãn xác nhận kiểm tra sơ bộ của Assistant',
 'DONE', 'URGENT', :u_duy, TIMESTAMP '2026-11-20 08:30:00', TIMESTAMP '2026-11-25 18:00:00', TIMESTAMP '2026-11-20 08:00:00', false),

(10, 1, 2,
 'Xây dựng Ngăn kéo chi tiết công việc, Checklist từng bước & Thảo luận',
 'Cho phép xem và sửa đầy đủ mô tả, hạn chót, độ ưu tiên, danh sách các bước thực hiện (Checklist) và khung bình luận thảo luận trực tiếp trên từng thẻ việc.

### 📋 Các bước thực hiện:
- [x] Thiết kế TaskDetailDrawer tối ưu thao tác nhanh
- [x] Triển khai bộ phân tích Checklist nhúng trong mô tả công việc
- [x] Kết nối API thêm/xem bình luận task_notes theo thời gian thực',
 'DONE', 'HIGH', :u_duy, TIMESTAMP '2026-11-21 08:30:00', TIMESTAMP '2026-11-26 18:00:00', TIMESTAMP '2026-11-21 08:00:00', false),

(11, 1, 2,
 'Phát triển Quản lý Sprint & danh sách Backlog theo không gian làm việc',
 'Cho phép PM tạo Sprint mới, đặt mục tiêu, chọn ngày bắt đầu/kết thúc, khởi chạy Sprint và kéo công việc từ Backlog vào Sprint.

### 📋 Các bước thực hiện:
- [x] Xây dựng SprintController với 3 trạng thái FUTURE, ACTIVE, CLOSED
- [x] Ràng buộc mỗi Space chỉ có 1 Sprint đang chạy tại một thời điểm
- [x] Hiển thị thanh tiến độ hoàn thành theo từng Sprint',
 'DONE', 'HIGH', :u_tri, TIMESTAMP '2026-11-22 08:30:00', TIMESTAMP '2026-11-27 18:00:00', TIMESTAMP '2026-11-22 08:00:00', false),

(12, 1, 2,
 'Xây dựng Trang Hồ sơ cá nhân, Chuyên môn & Đổi mật khẩu bảo mật',
 'Cho phép thành viên cập nhật họ tên, chức danh kỹ thuật (phục vụ thuật toán gợi ý giao việc), giới thiệu bản thân và đổi mật khẩu tự động đăng xuất bắt buộc đăng nhập lại.

### 📋 Các bước thực hiện:
- [x] Xây dựng API cập nhật hồ sơ và API đổi mật khẩu kiểm tra mật khẩu cũ
- [x] Tự động xóa phiên đăng nhập và chuyển về /login sau khi đổi mật khẩu
- [x] Kiểm thử hiển thị hồ sơ thành viên khác ở chế độ chỉ đọc',
 'DONE', 'MEDIUM', :u_nam, TIMESTAMP '2026-11-24 08:30:00', TIMESTAMP '2026-11-28 18:00:00', TIMESTAMP '2026-11-24 08:00:00', false),

-- >>> TASK TRỄ HẠN TỪ SPRINT 2 (Nợ kỹ thuật chưa đóng dứt điểm) <<<
(13, 1, 2,
 'Chuẩn hóa bộ chỉ mục tìm kiếm nâng cao & phân trang lịch sử hoạt động',
 'Tối ưu truy vấn bảng workspace_logs khi dữ liệu lớn hơn 10.000 dòng bằng composite index và phân trang cursor-based; hiện còn nợ tối ưu chỉ mục trên môi trường Azure.

### 📋 Các bước thực hiện:
- [x] Phân tích kế hoạch thực thi EXPLAIN ANALYZE trên bảng workspace_logs
- [ ] Bổ sung composite index (workspace_id, created_at DESC) và cập nhật API phân trang
- [ ] Đo lại thời gian phản hồi tải lịch sử nhật ký dưới 80ms',
 'IN_PROGRESS', 'HIGH', :u_khanh, TIMESTAMP '2026-11-24 09:00:00', TIMESTAMP '2026-11-28 18:00:00', TIMESTAMP '2026-11-24 08:30:00', false),

-- -----------------------------------------------------------------------------
-- SPRINT 3 (CLOSED: 29/11 – 08/12/2026) — 6 DONE + 2 TASKS TRỄ TỪ SPRINT 3!
-- -----------------------------------------------------------------------------
(14, 1, 3,
 'Cấu hình WebSocket STOMP đồng bộ bảng Kanban tức thì giữa các thiết bị',
 'Thiết lập kênh WebSocket STOMP trên workspace-service phát sự kiện ngay khi kéo thả thẻ, giao việc hoặc bình luận giúp Web và Mobile cập nhật không cần tải lại trang.

### 📋 Các bước thực hiện:
- [x] Cấu hình STOMP Broker và endpoint /ws-workspace
- [x] Tích hợp STOMP Client trên Frontend tự động lắng nghe theo Space
- [x] Kiểm thử đồng bộ đồng thời giữa 2 trình duyệt Web và Mobile',
 'DONE', 'URGENT', :u_khanh, TIMESTAMP '2026-11-29 08:30:00', TIMESTAMP '2026-12-03 18:00:00', TIMESTAMP '2026-11-29 08:00:00', false),

(15, 1, 3,
 'Triển khai nghiệp vụ Đóng Sprint & Tự động chuyển tiếp việc chưa xong (Rollover)',
 'Khi PM đóng Sprint đang chạy, hệ thống tự động thống kê việc đã hoàn thành và chuyển tiếp toàn bộ công việc dang dở sang Sprint kế tiếp hoặc Backlog trong cùng giao dịch.

### 📋 Các bước thực hiện:
- [x] Viết hàm closeSprint trong Transaction đảm bảo không thất lạc Task
- [x] Xây dựng hộp thoại xác nhận đóng Sprint hiển thị số lượng chuyển tiếp
- [x] Ghi đầy đủ nhật ký chuyển Sprint vào workspace_logs',
 'DONE', 'HIGH', :u_duy, TIMESTAMP '2026-11-30 08:30:00', TIMESTAMP '2026-12-04 18:00:00', TIMESTAMP '2026-11-30 08:00:00', false),

(16, 1, 3,
 'Xây dựng Notification Service & Thông báo Email thông minh theo chuỗi hội thoại',
 'Phát triển dịch vụ thông báo nội bộ và gửi Email SMTP Gmail có nút Xem công việc mở thẳng thẻ việc, hiển thị đúng mã Task theo Space và lọc chỉ gửi ở các sự kiện quan trọng.

### 📋 Các bước thực hiện:
- [x] Định tuyến gửi Email thông minh cho sự kiện Chờ duyệt, Đã xong, Yêu cầu sửa và Bình luận
- [x] Nhóm các Email cùng một công việc vào chung 1 chuỗi hội thoại Gmail
- [x] Hiển thị rõ họ tên, chức vụ người thao tác và mã Task-XX đúng Space',
 'DONE', 'HIGH', :u_tri, TIMESTAMP '2026-12-01 08:30:00', TIMESTAMP '2026-12-05 18:00:00', TIMESTAMP '2026-12-01 08:00:00', false),

(17, 1, 3,
 'Xây dựng Requirement Agent phân rã yêu cầu 3 bước & Bảng Canvas Preview',
 'Triển khai AI Phân rã theo đúng quy trình kiểm duyệt: Lượt 1 khảo sát Option A/B/C → Lượt 2 xuất Bản kế hoạch Demo cho PM chỉnh sửa → Lượt 3 sinh Bảng Canvas Preview kéo thả.

### 📋 Các bước thực hiện:
- [x] Hỗ trợ nạp và bóc tách trực tiếp tệp đặc tả PDF và Word (.docx)
- [x] Khóa chặt máy trạng thái 3 bước, cấm nhảy cóc bỏ qua Bản Demo
- [x] Tự động chuẩn hóa tên Sprint gọn sạch không dính hậu tố số ngày',
 'DONE', 'URGENT', :u_son, TIMESTAMP '2026-12-01 09:00:00', TIMESTAMP '2026-12-06 18:00:00', TIMESTAMP '2026-12-01 08:30:00', false),

(18, 1, 3,
 'Xây dựng Biểu đồ Gantt Timeline lộ trình Sprint & hạn chót công việc',
 'Hiển thị trực quan tiến độ toàn bộ các Sprint và từng thẻ công việc trên trục thời gian, đánh dấu rõ mốc ngày hiện tại và cảnh báo trực quan các đầu việc vượt hạn.

### 📋 Các bước thực hiện:
- [x] Thiết kế thanh Timeline tương tác theo ngày và theo Sprint
- [x] Tô nổi bật các thẻ quá hạn và thẻ đang chờ nghiệm thu
- [x] Bấm vào thanh công việc mở thẳng ngăn kéo chi tiết',
 'DONE', 'HIGH', :u_duy, TIMESTAMP '2026-12-02 08:30:00', TIMESTAMP '2026-12-07 18:00:00', TIMESTAMP '2026-12-02 08:00:00', false),

(19, 1, 3,
 'Xây dựng thuật toán Tự động gợi ý nhận việc & Phân công theo kỹ năng',
 'Phân tích chức danh chuyên môn và tải công việc hiện tại của từng thành viên để gợi ý phân công hợp lý khi khởi tạo dự án mới hoặc khi có việc chưa phân công.

### 📋 Các bước thực hiện:
- [x] Chuẩn hóa nhóm năng lực Frontend, Backend, Fullstack, QA, DevOps
- [x] Xây dựng hộp thoại xem trước phân công tự động cho PM duyệt
- [x] Bổ sung mục gợi ý việc phù hợp kỹ năng cho tài khoản Thành viên',
 'DONE', 'MEDIUM', :u_thao, TIMESTAMP '2026-12-03 08:30:00', TIMESTAMP '2026-12-08 18:00:00', TIMESTAMP '2026-12-03 08:00:00', false),

-- >>> 2 TASKS TRỄ HẠN TỪ SPRINT 3 (Hạn 06/12 & 08/12 — hiện 16/12 đã trễ 8–10 ngày!) <<<
(20, 1, 3,
 'Đồng bộ trạng thái ngoại tuyến & tự kết nối lại WebSocket trên trình duyệt Mobile',
 'Khắc phục tình trạng trình duyệt điện thoại tự ngắt kết nối WebSocket khi khóa màn hình quá 60 giây, đảm bảo khi mở lại màn hình bảng Kanban lập tức cập nhật dữ liệu mới.

### 📋 Các bước thực hiện:
- [x] Bắt sự kiện visibilitychange trên trình duyệt di động
- [ ] Bổ sung cơ chế reconnect backoff và đồng bộ lại danh sách công việc
- [ ] Kiểm thử thực tế trên Android Chrome và iOS Safari',
 'IN_PROGRESS', 'URGENT', :u_duy, TIMESTAMP '2026-12-02 09:00:00', TIMESTAMP '2026-12-06 18:00:00', TIMESTAMP '2026-12-02 08:30:00', false),

(21, 1, 3,
 'Tối ưu bộ nhớ đệm Redis cho danh sách công việc và xử lý xóa cache đồng bộ',
 'Giảm độ trễ tải bảng Kanban xuống dưới 120ms bằng Redis Cache nhưng đang xử lý dứt điểm lỗi ghi đè cache cũ khi nhiều người kéo thả cùng lúc.

### 📋 Các bước thực hiện:
- [x] Cấu hình Spring Data Redis và Jackson Serializer cho TaskResponse
- [x] Chuyển sang cơ chế @TransactionalEventListener(AFTER_COMMIT)
- [ ] Hoàn tất kiểm thử đồng thời 20 thao tác kéo thả liên tiếp trên Docker',
 'IN_PROGRESS', 'URGENT', :u_khanh, TIMESTAMP '2026-12-03 09:00:00', TIMESTAMP '2026-12-08 18:00:00', TIMESTAMP '2026-12-03 08:30:00', false),

-- -----------------------------------------------------------------------------
-- SPRINT 4 (ACTIVE: 09/12 – 20/12/2026 | HÔM NAY: THỨ 4, 16/12/2026) — 14 Tasks!
-- Phân bổ: 3 DONE | 4 IN_REVIEW | 4 IN_PROGRESS (2 quá hạn + 2 đúng hạn) | 3 TODO (2 chưa gán)
-- Tập trung đậm vào son_luu, lead_khanh, duy_dev + có đủ các thành viên khác
-- -----------------------------------------------------------------------------
-- (3 DONE trong Sprint 4)
(22, 1, 4,
 'Triển khai luồng Quên mật khẩu OTP 6 chữ số qua Email & chống gửi dồn',
 'Xây dựng API cấp mã OTP 6 chữ số (hiệu lực 5 phút, chống gửi lại trong 45 giây, giới hạn tối đa 5 lần nhập sai) kết nối trực tiếp notification-service gửi Gmail.

### 📋 Các bước thực hiện:
- [x] Xây dựng endpoint forgot-password và reset-password trong auth-service
- [x] Thiết kế giao diện 2 bước nhập Email và xác thực OTP có đếm ngược
- [x] Kiểm thử nhận mã OTP thực tế qua hộp thư Gmail dưới 5 giây',
 'DONE', 'URGENT', :u_khanh, TIMESTAMP '2026-12-09 08:30:00', TIMESTAMP '2026-12-12 18:00:00', TIMESTAMP '2026-12-09 08:00:00', false),

(23, 1, 4,
 'Khắc phục lỗi đăng ký trùng Email (TC01-06) & chuẩn hóa ràng buộc biểu mẫu',
 'Bắt trọn ngoại lệ trùng Email không phân biệt hoa thường và vi phạm khóa duy nhất CSDL trả về HTTP 409 cùng thông báo tiếng Việt rõ ràng; kiểm thử đạt 7/7 Test Case TC01.

### 📋 Các bước thực hiện:
- [x] Bổ sung DuplicateResourceException và xử lý DataIntegrityViolationException
- [x] Thêm ràng buộc độ dài mật khẩu, họ tên tối đa 100 ký tự, số điện thoại tùy chọn
- [x] Chạy kiểm thử xác nhận 100% đạt từ TC01-01 đến TC01-07',
 'DONE', 'HIGH', :u_duy, TIMESTAMP '2026-12-09 09:00:00', TIMESTAMP '2026-12-13 18:00:00', TIMESTAMP '2026-12-09 08:30:00', false),

(24, 1, 4,
 'Tối ưu tốc độ tải dữ liệu song song & bộ nhớ đệm 0 token cho AI Service',
 'Chuyển toàn bộ các cuộc gọi lấy dữ liệu từ Workspace Service sang chạy song song (CompletableFuture) và bổ sung Snapshot Cache 5 phút theo dấu vân tay dữ liệu Space.

### 📋 Các bước thực hiện:
- [x] Song song hóa 6 API lấy dữ liệu cho Information Synthesizer Agent
- [x] Áp dụng Snapshot Cache 5 phút giúp bấm lại tốn 0 token và phản hồi < 20ms
- [x] Giữ nguyên cấu hình Gemini gốc và giới hạn 8192 token cho AI phân rã',
 'DONE', 'URGENT', :u_son, TIMESTAMP '2026-12-10 08:30:00', TIMESTAMP '2026-12-14 18:00:00', TIMESTAMP '2026-12-10 08:00:00', false),

-- (4 IN_REVIEW trong Sprint 4 — ĐỂ SON_LUU & KHANH DEMO NGHIỆM THU / YÊU CẦU SỬA!)
(25, 1, 4,
 'Hoàn thiện AI Cảnh báo Rủi ro tiến độ 100% tiếng Việt & Điều phối 1 chạm',
 'Nâng cấp Schedule Risk Warning Agent sử dụng số liệu thực từ Space, lọc bỏ Sprint sắp tới khỏi cảnh báo rủi ro, hiển thị tiếng Việt sạch và cung cấp nút điều phối nhân sự 1 chạm.

### 📋 Các bước thực hiện:
- [x] Đồng bộ số liệu 4 trạng thái trực tiếp từ danh sách Task thực tế
- [x] Loại bỏ toàn bộ mã tiếng Anh (TODO/IN_PROGRESS/URGENT) trên giao diện
- [x] Kiểm tra nút áp dụng điều phối không sinh lặp giải pháp
[✓ Assistant đã kiểm tra & đề xuất duyệt]',
 'IN_REVIEW', 'URGENT', :u_duy, TIMESTAMP '2026-12-10 09:00:00', TIMESTAMP '2026-12-16 18:00:00', TIMESTAMP '2026-12-10 08:30:00', false),

(26, 1, 4,
 'Xây dựng AI Tổng hợp Báo cáo 3 phần & Xuất file Excel 3 trang tính',
 'Hoàn thiện Information Synthesizer Agent trích xuất vướng mắc kỹ thuật thực tế từ bình luận/hạn chót, hiển thị cột Mức độ hoàn thành thành viên và xuất Excel 3 trang tính chuẩn UTF-8.

### 📋 Các bước thực hiện:
- [x] Thiết kế cột Mức độ hoàn thành kèm thanh tiến độ màu trực quan cho PM
- [x] Xuất Excel 3 sheet: Tổng quan, Mức độ hoàn thành thành viên, Danh sách công việc
- [x] Chỉ gọi AI tổng hợp khi PM chủ động bấm nút để tối ưu chi phí token
[✓ Assistant đã kiểm tra & đề xuất duyệt]',
 'IN_REVIEW', 'HIGH', :u_duy, TIMESTAMP '2026-12-11 08:30:00', TIMESTAMP '2026-12-17 18:00:00', TIMESTAMP '2026-12-11 08:00:00', false),

(27, 1, 4,
 'Cải tiến giao diện Trang chủ toàn màn hình & Đồng bộ nội dung thực tế',
 'Mở rộng bố cục Landing Page lên toàn màn hình 1600px, nối đầy đủ 4 liên kết điều hướng cuộn mượt và cập nhật chính xác mô tả bộ 3 AI Agents hiện tại.

### 📋 Các bước thực hiện:
- [x] Nới khung hiển thị cân đối hai bên cho màn hình máy tính độ phân giải cao
- [x] Sửa liên kết #kanban, #demo và loại bỏ mục #mobile-app không còn dùng
- [x] Cập nhật hộp thoại demo 3 AI Agents khớp 100% tính năng thực tế
[✓ Assistant đã kiểm tra & đề xuất duyệt]',
 'IN_REVIEW', 'MEDIUM', :u_nam, TIMESTAMP '2026-12-11 09:00:00', TIMESTAMP '2026-12-17 18:00:00', TIMESTAMP '2026-12-11 08:30:00', false),

(28, 1, 4,
 'Kiểm thử luồng duyệt chéo 3 tầng & Liên kết mở trực tiếp Task từ Email',
 'Chạy kiểm thử tích hợp luồng Thành viên bàn giao → Trợ lý kiểm tra Checklist → PM bấm duyệt hoàn thành, xác minh hiển thị đúng mã Task-XX trong Email và WebSocket.

### 📋 Các bước thực hiện:
- [x] Xác minh mã Task-XX trong Email khớp 100% mã hiển thị trên Space
- [x] Kiểm tra nút Xem công việc trong Gmail điều hướng chính xác vào thẻ
- [ ] Bổ sung ảnh chụp kiểm thử giao diện thông báo trên điện thoại iPhone',
 'IN_REVIEW', 'HIGH', :u_hoa, TIMESTAMP '2026-12-12 08:30:00', TIMESTAMP '2026-12-18 18:00:00', TIMESTAMP '2026-12-12 08:00:00', false),

-- (4 IN_PROGRESS trong Sprint 4 — Gồm 2 task QUÁ HẠN 13/12 & 14/12 + dồn tải vào duy_dev!)
(29, 1, 4,
 'Tinh chỉnh bảng Kanban & thao tác chạm kéo thả trên màn hình điện thoại',
 'Tối ưu hiển thị cột Kanban, ngăn kéo chi tiết công việc và thanh chuyển trạng thái nhanh trên màn hình 390px để trình chiếu trực tiếp từ điện thoại mượt mà.

### 📋 Các bước thực hiện:
- [x] Rút gọn thanh công cụ và tối ưu khoảng cách thẻ trên màn hình nhỏ
- [ ] Xử lý lỗi cuộn ngang khi kéo thẻ trên trình duyệt Android Chrome
- [ ] Kiểm thử share màn hình điện thoại thao tác đồng bộ với máy tính',
 'IN_PROGRESS', 'URGENT', :u_duy, TIMESTAMP '2026-12-10 08:30:00', TIMESTAMP '2026-12-13 18:00:00', TIMESTAMP '2026-12-10 08:00:00', false),

(30, 1, 4,
 'Hoàn thiện pipeline CI/CD GitHub Actions tự động triển khai máy ảo Azure',
 'Cấu hình quy trình kiểm tra biên dịch song song 6 microservices khi tạo Pull Request và chỉ tự động build/restart container có thay đổi khi merge vào nhánh main.

### 📋 Các bước thực hiện:
- [x] Thiết lập ma trận kiểm tra 6 services và bước chuẩn hóa ký tự dòng mvnw
- [x] Kiểm thử deploy tự động qua SSH lên máy ảo Ubuntu Azure
- [ ] Bổ sung bước kiểm tra health-check sau khi container khởi động lại',
 'IN_PROGRESS', 'URGENT', :u_khanh, TIMESTAMP '2026-12-10 09:00:00', TIMESTAMP '2026-12-14 18:00:00', TIMESTAMP '2026-12-10 08:30:00', false),

(31, 1, 4,
 'Bổ sung bộ lọc nhanh trên bảng Kanban theo thành viên và mức ưu tiên',
 'Cho phép PM và thành viên lọc tức thì các thẻ công việc trên bảng Kanban theo người phụ trách, độ ưu tiên hoặc lọc nhanh các công việc đang quá hạn.

### 📋 Các bước thực hiện:
- [x] Thiết kế thanh bộ lọc gọn ngay phía trên bảng Kanban
- [ ] Kết hợp lọc theo từ khóa tiêu đề và giữ trạng thái bộ lọc khi có WebSocket mới',
 'IN_PROGRESS', 'HIGH', :u_duy, TIMESTAMP '2026-12-13 08:30:00', TIMESTAMP '2026-12-17 18:00:00', TIMESTAMP '2026-12-13 08:00:00', false),

(32, 1, 4,
 'Viết Unit Test kiểm soát 3 giai đoạn AI Phân rã & chuẩn hóa tên Sprint',
 'Xây dựng bộ kiểm thử JUnit 5 (AiServiceStageFlowTest) xác minh chặt chẽ 3 giai đoạn phân rã, chống nhảy cóc khi có từ khóa duyệt và kiểm tra tên Sprint không dính số ngày.

### 📋 Các bước thực hiện:
- [x] Viết test case cho Bước 1, Bước 2, Bước 3, Bước 4 và chế độ Existing Space
- [ ] Bổ sung test case kiểm tra tái tạo Task từ Bản Demo khi Gemini quá thời gian',
 'IN_PROGRESS', 'HIGH', :u_thao, TIMESTAMP '2026-12-13 09:00:00', TIMESTAMP '2026-12-19 18:00:00', TIMESTAMP '2026-12-13 08:30:00', false),

-- (3 TODO trong Sprint 4 — 1 việc gán duy_dev + 2 việc CHƯA PHÂN CÔNG để demo Tự nhận việc!)
(33, 1, 4,
 'Xây dựng kịch bản dữ liệu mẫu sạch và công cụ reset nhanh cho Azure VM',
 'Chuẩn hóa bộ script SQL giữ nguyên tài khoản người dùng hiện có, xóa sạch dữ liệu thử nghiệm rác và nạp dữ liệu thực tế cho buổi báo cáo Đợt 1.

### 📋 Các bước thực hiện:
- [ ] Hoàn thiện script tự động ánh xạ user_id trên cả Local và Azure VM
- [ ] Chạy thử kiểm chứng dữ liệu hiển thị trên 4 Space và 14 Sprint',
 'TODO', 'HIGH', :u_duy, TIMESTAMP '2026-12-15 08:30:00', TIMESTAMP '2026-12-18 18:00:00', TIMESTAMP '2026-12-15 08:00:00', false),

(34, 1, 4,
 'Rà soát bảo mật các tuyến đường công khai & giới hạn kích thước tệp tải lên',
 'Kiểm tra lại toàn bộ cấu hình SecurityConfig và API Gateway, đảm bảo mọi endpoint quản trị đều kiểm tra JWT hợp lệ và từ chối tệp đặc tả vượt quá 15MB.

### 📋 Các bước thực hiện:
- [ ] Kiểm tra danh sách route permitAll trên 4 microservices
- [ ] Chạy kiểm thử tải file vượt 15MB xác nhận trả lỗi rõ ràng',
 'TODO', 'HIGH', NULL, TIMESTAMP '2026-12-16 08:30:00', TIMESTAMP '2026-12-19 18:00:00', TIMESTAMP '2026-12-15 09:00:00', false),

(35, 1, 4,
 'Bổ sung nút sao chép nhanh mã công việc & liên kết chia sẻ trên thẻ Kanban',
 'Hỗ trợ thành viên sao chép nhanh đường dẫn mở trực tiếp thẻ công việc để gửi trao đổi trong nhóm làm việc.

### 📋 Các bước thực hiện:
- [ ] Thêm nút sao chép liên kết trong tiêu đề ngăn kéo chi tiết Task
- [ ] Hiển thị thông báo xác nhận đã sao chép trong 2 giây',
 'TODO', 'LOW', NULL, TIMESTAMP '2026-12-16 09:00:00', TIMESTAMP '2026-12-20 18:00:00', TIMESTAMP '2026-12-15 09:30:00', false),

-- -----------------------------------------------------------------------------
-- SPRINT 5 (FUTURE: 21/12 – 30/12/2026) — 7 Tasks (4 CHƯA PHÂN CÔNG, 3 dự kiến)
-- -----------------------------------------------------------------------------
(36, 1, 5,
 'Kiểm thử nghiệm thu toàn hệ thống (UAT) theo kịch bản 3 phần báo cáo',
 'Chạy diễn tập toàn bộ kịch bản Master Data, Luồng chức năng chính trên Web + Mobile và Xuất báo cáo Excel trên môi trường Production thực tế.',
 'TODO', 'URGENT', :u_linh, TIMESTAMP '2026-12-21 08:00:00', TIMESTAMP '2026-12-25 18:00:00', TIMESTAMP '2026-12-14 09:00:00', false),

(37, 1, 5,
 'Kiểm thử chịu tải đồng thời 50 phiên làm việc trên API Gateway & WebSocket',
 'Đo đạc thời gian phản hồi, tỷ lệ lỗi và mức tiêu thụ RAM/CPU của máy ảo Azure khi nhiều thành viên thao tác Kanban và gọi AI đồng thời.',
 'TODO', 'HIGH', :u_khanh, TIMESTAMP '2026-12-21 09:00:00', TIMESTAMP '2026-12-26 18:00:00', TIMESTAMP '2026-12-14 09:10:00', false),

(38, 1, 5,
 'Kiểm thử tương thích đa trình duyệt & tối ưu hiệu năng trang chủ Lighthouse',
 'Kiểm tra hiển thị trên Chrome, Edge, Safari Mobile và tối ưu điểm hiệu năng tải trang trên Vercel.',
 'TODO', 'MEDIUM', :u_duy, TIMESTAMP '2026-12-22 08:00:00', TIMESTAMP '2026-12-27 18:00:00', TIMESTAMP '2026-12-14 09:20:00', false),

(39, 1, 5,
 'Kiểm thử bảo mật OWASP cơ bản (XSS, SQL Injection, Brute-force OTP)',
 'Kiểm chứng cơ chế chặn nhập sai OTP quá 5 lần, kiểm tra tham số hóa JPA và làm sạch dữ liệu đầu vào trên toàn bộ biểu mẫu.',
 'TODO', 'HIGH', NULL, TIMESTAMP '2026-12-23 08:00:00', TIMESTAMP '2026-12-28 18:00:00', TIMESTAMP '2026-12-14 09:30:00', false),

(40, 1, 5,
 'Bổ sung xuất báo cáo tiến độ dạng PDF song song với file Excel',
 'Mở rộng tùy chọn tải báo cáo dạng PDF khổ A4 đẹp mắt phục vụ đính kèm vào hồ sơ nghiệm thu định kỳ.',
 'TODO', 'MEDIUM', NULL, TIMESTAMP '2026-12-24 08:00:00', TIMESTAMP '2026-12-29 18:00:00', TIMESTAMP '2026-12-14 09:40:00', false),

(41, 1, 5,
 'Xây dựng bộ kiểm thử tự động End-to-End bằng Playwright cho luồng cốt lõi',
 'Tự động hóa kịch bản Đăng nhập → Tạo Task → Kéo Kanban → Duyệt hoàn thành chạy kiểm tra trước mỗi đợt phát hành.',
 'TODO', 'MEDIUM', NULL, TIMESTAMP '2026-12-25 08:00:00', TIMESTAMP '2026-12-30 18:00:00', TIMESTAMP '2026-12-14 09:50:00', false),

(42, 1, 5,
 'Tổng hợp danh sách lỗi phát hiện trong UAT và xác nhận vá lỗi toàn diện',
 'Phân loại mức độ nghiêm trọng của các lỗi phát sinh khi kiểm thử chéo và xác nhận đóng 100% lỗi nghiêm trọng trước khi đóng gói.',
 'TODO', 'HIGH', NULL, TIMESTAMP '2026-12-26 08:00:00', TIMESTAMP '2026-12-30 18:00:00', TIMESTAMP '2026-12-14 10:00:00', false),

-- -----------------------------------------------------------------------------
-- SPRINT 6 (FUTURE: 31/12/2026 – 10/01/2027) — 5 Tasks (3 CHƯA PHÂN CÔNG, 2 dự kiến)
-- -----------------------------------------------------------------------------
(43, 1, 6,
 'Cấu hình sao lưu tự động cơ sở dữ liệu PostgreSQL hằng ngày trên Azure VM',
 'Thiết lập cron job chạy pg_dump định kỳ và lưu giữ bản sao lưu xoay vòng 7 ngày gần nhất để phòng ngừa mất mát dữ liệu.',
 'TODO', 'HIGH', :u_bao, TIMESTAMP '2026-12-31 08:00:00', TIMESTAMP '2027-01-04 18:00:00', TIMESTAMP '2026-12-14 10:10:00', false),

(44, 1, 6,
 'Hoàn thiện tài liệu đặc tả kiến trúc, sơ đồ triển khai & hướng dẫn vận hành',
 'Cập nhật sơ đồ triển khai thực tế, bảng kết quả kiểm thử và hướng dẫn cài đặt Docker vào cuốn báo cáo khóa luận tốt nghiệp.',
 'TODO', 'HIGH', :u_son, TIMESTAMP '2027-01-02 08:00:00', TIMESTAMP '2027-01-07 18:00:00', TIMESTAMP '2026-12-14 10:20:00', false),

(45, 1, 6,
 'Thiết lập bảng giám sát trạng thái 6 Microservices & cảnh báo tài nguyên RAM',
 'Theo dõi thời gian hoạt động và mức tiêu thụ bộ nhớ của từng container trên máy ảo Azure để chủ động xử lý sớm.',
 'TODO', 'MEDIUM', NULL, TIMESTAMP '2027-01-03 08:00:00', TIMESTAMP '2027-01-08 18:00:00', TIMESTAMP '2026-12-14 10:30:00', false),

(46, 1, 6,
 'Chuẩn bị slide thuyết trình dưới 20 trang & quay video dự phòng kịch bản demo',
 'Biên soạn bộ slide ngắn gọn súc tích đúng yêu cầu giảng viên hướng dẫn và quay video backup toàn bộ luồng chính.',
 'TODO', 'MEDIUM', NULL, TIMESTAMP '2027-01-04 08:00:00', TIMESTAMP '2027-01-09 18:00:00', TIMESTAMP '2026-12-14 10:40:00', false),

(47, 1, 6,
 'Diễn tập bảo vệ thử toàn nhóm & rà soát câu hỏi phản biện chuyên môn',
 'Tổ chức báo cáo thử tối thiểu 2 lượt, căn chuẩn thời lượng trình bày và kiểm tra kết nối share màn hình điện thoại.',
 'TODO', 'LOW', NULL, TIMESTAMP '2027-01-06 08:00:00', TIMESTAMP '2027-01-10 18:00:00', TIMESTAMP '2026-12-14 10:50:00', false),

-- =============================================================================
-- 1.5 TASKS — SPACE 2: TELEHEALTH (10 Tasks | Mốc 16/12/2026)
-- =============================================================================
(48, 2, 7, 'Thiết kế lược đồ Hồ sơ Bệnh án Điện tử (EHR) theo Thông tư 46',
 'Xây dựng cấu trúc bảng bệnh nhân, bác sĩ, lịch sử khám, đơn thuốc điện tử và chỉ số sinh hiệu.',
 'DONE', 'URGENT', :u_khanh, TIMESTAMP '2026-11-16 08:30:00', TIMESTAMP '2026-11-22 18:00:00', TIMESTAMP '2026-11-16 08:00:00', false),

(49, 2, 7, 'Triển khai mã hóa dữ liệu bệnh án nhạy cảm chuẩn AES-256',
 'Áp dụng mã hóa ở tầng ứng dụng cho trường chẩn đoán và tiền sử bệnh trước khi lưu xuống PostgreSQL.',
 'DONE', 'URGENT', :u_tri, TIMESTAMP '2026-11-19 08:30:00', TIMESTAMP '2026-11-26 18:00:00', TIMESTAMP '2026-11-19 08:00:00', false),

(50, 2, 7, 'Xây dựng cổng quản lý danh mục bác sĩ và khung giờ khám bệnh',
 'Cho phép phòng khám cấu hình lịch trực theo chuyên khoa và ngăn chặn đặt trùng khung giờ.',
 'DONE', 'HIGH', :u_duy, TIMESTAMP '2026-11-22 08:30:00', TIMESTAMP '2026-11-30 18:00:00', TIMESTAMP '2026-11-22 08:00:00', false),

(51, 2, 8, 'Phát triển màn hình Đặt lịch khám trực tuyến & chọn bác sĩ chuyên khoa',
 'Giao diện tìm kiếm bác sĩ theo khoa, đánh giá và xác nhận lịch hẹn trực tuyến.',
 'DONE', 'HIGH', :u_duy, TIMESTAMP '2026-12-01 08:30:00', TIMESTAMP '2026-12-07 18:00:00', TIMESTAMP '2026-12-01 08:00:00', false),

(52, 2, 8, 'Tích hợp phòng gọi Video Call WebRTC 1-1 giữa Bác sĩ và Bệnh nhân',
 'Xây dựng signaling server trao đổi SDP/ICE Candidate và giao diện phòng khám video trực tiếp.
[✓ Assistant đã kiểm tra & đề xuất duyệt]',
 'IN_REVIEW', 'URGENT', :u_khanh, TIMESTAMP '2026-12-04 08:30:00', TIMESTAMP '2026-12-16 18:00:00', TIMESTAMP '2026-12-04 08:00:00', false),

(53, 2, 8, 'Xây dựng chức năng kê đơn thuốc điện tử và xuất phiếu khám PDF',
 'Cho phép bác sĩ kê đơn thuốc trong ca khám và xuất file PDF gửi về email bệnh nhân; đang trễ hạn do điều chỉnh mẫu biểu.',
 'IN_PROGRESS', 'URGENT', :u_duy, TIMESTAMP '2026-12-06 08:30:00', TIMESTAMP '2026-12-13 18:00:00', TIMESTAMP '2026-12-06 08:00:00', false),

(54, 2, 8, 'Kiểm thử kết nối WebRTC trên mạng 4G và cấu hình TURN Server dự phòng',
 'Đánh giá chất lượng âm thanh/hình ảnh khi bệnh nhân sử dụng mạng di động 4G có Symmetric NAT.',
 'TODO', 'HIGH', :u_hoa, TIMESTAMP '2026-12-14 08:30:00', TIMESTAMP '2026-12-19 18:00:00', TIMESTAMP '2026-12-12 08:00:00', false),

(55, 2, 9, 'Thiết lập tác vụ định kỳ gửi Email nhắc lịch uống thuốc hằng ngày',
 'Cấu hình Cron Job quét đơn thuốc còn hiệu lực và tự động gửi lịch nhắc vào 7h và 19h.',
 'TODO', 'MEDIUM', :u_bao, TIMESTAMP '2026-12-20 08:00:00', TIMESTAMP '2026-12-28 18:00:00', TIMESTAMP '2026-12-12 09:00:00', false),

(56, 2, 9, 'Tích hợp thanh toán viện phí trực tuyến và đối soát biên lai điện tử',
 'Cho phép bệnh nhân thanh toán phí tư vấn trước ca khám và tự động phát hành biên lai.',
 'TODO', 'HIGH', NULL, TIMESTAMP '2026-12-22 08:00:00', TIMESTAMP '2027-01-02 18:00:00', TIMESTAMP '2026-12-12 09:15:00', false),

(57, 2, 9, 'Kiểm thử tải phòng khám đồng thời & hoàn thiện hướng dẫn cho bác sĩ',
 'Mô phỏng 30 ca khám đồng thời và tổng hợp tài liệu hướng dẫn thao tác nhanh.',
 'TODO', 'MEDIUM', NULL, TIMESTAMP '2026-12-26 08:00:00', TIMESTAMP '2027-01-05 18:00:00', TIMESTAMP '2026-12-12 09:30:00', false),

-- =============================================================================
-- 1.6 TASKS — SPACE 3: POS NHÀ HÀNG (9 Tasks | Mốc 16/12/2026)
-- =============================================================================
(58, 3, 10, 'Xây dựng sơ đồ bàn ăn trực tuyến theo tầng và trạng thái phục vụ',
 'Hiển thị trực quan bàn trống, bàn đang phục vụ và bàn chờ thanh toán trên màn hình thu ngân.',
 'DONE', 'URGENT', :u_nam, TIMESTAMP '2026-11-23 08:30:00', TIMESTAMP '2026-11-29 18:00:00', TIMESTAMP '2026-11-23 08:00:00', false),

(59, 3, 10, 'Phát triển trang quét mã QR tại bàn cho khách tự chọn món',
 'Khách hàng quét QR trên bàn để xem thực đơn có hình ảnh, chọn ghi chú và gửi đơn trực tiếp.',
 'DONE', 'HIGH', :u_duy, TIMESTAMP '2026-11-26 08:30:00', TIMESTAMP '2026-12-03 18:00:00', TIMESTAMP '2026-11-26 08:00:00', false),

(60, 3, 10, 'Xây dựng quản lý danh mục thực đơn, giá theo khung giờ và combo',
 'Hỗ trợ quản lý cửa hàng bật/tắt món hết nguyên liệu theo thời gian thực.',
 'DONE', 'MEDIUM', :u_khanh, TIMESTAMP '2026-11-30 08:30:00', TIMESTAMP '2026-12-06 18:00:00', TIMESTAMP '2026-11-30 08:00:00', false),

(61, 3, 11, 'Phát triển màn hình Bếp (KDS) nhận đơn gọi món theo thời gian thực',
 'Tự động đẩy đơn mới xuống màn hình bếp qua WebSocket và cảnh báo các món chờ quá 15 phút.
[✓ Assistant đã kiểm tra & đề xuất duyệt]',
 'IN_REVIEW', 'URGENT', :u_duy, TIMESTAMP '2026-12-07 08:30:00', TIMESTAMP '2026-12-17 18:00:00', TIMESTAMP '2026-12-07 08:00:00', false),

(62, 3, 11, 'Tích hợp thanh toán mã QR VNPAY IPN Callback & chốt hóa đơn tự động',
 'Xác thực chữ ký bảo mật HMAC-SHA512 từ cổng VNPAY và tự động giải phóng bàn sau khi thanh toán.',
 'IN_PROGRESS', 'URGENT', :u_khanh, TIMESTAMP '2026-12-08 08:30:00', TIMESTAMP '2026-12-14 18:00:00', TIMESTAMP '2026-12-08 08:00:00', false),

(63, 3, 11, 'Xây dựng phiếu in tạm tính & đối soát doanh thu chốt ca thu ngân',
 'Hỗ trợ xuất hóa đơn nhiệt khổ 80mm và thống kê chênh lệch tiền mặt/chuyển khoản cuối ca.',
 'IN_PROGRESS', 'HIGH', :u_nam, TIMESTAMP '2026-12-11 08:30:00', TIMESTAMP '2026-12-19 18:00:00', TIMESTAMP '2026-12-11 08:00:00', false),

(64, 3, 11, 'Kiểm thử kịch bản gọi thêm món đồng thời từ nhiều điện thoại cùng bàn',
 'Đảm bảo tổng hóa đơn và thứ tự đơn bếp chính xác khi nhóm 4-6 khách cùng quét QR gọi món.',
 'TODO', 'HIGH', :u_linh, TIMESTAMP '2026-12-15 08:30:00', TIMESTAMP '2026-12-21 18:00:00', TIMESTAMP '2026-12-14 08:00:00', false),

(65, 3, 12, 'Xây dựng bảng tổng hợp doanh thu đa chi nhánh & món bán chạy',
 'Hiển thị biểu đồ doanh thu theo ngày/tuần và cảnh báo nguyên liệu sắp chạm ngưỡng tối thiểu.',
 'TODO', 'MEDIUM', NULL, TIMESTAMP '2026-12-22 08:00:00', TIMESTAMP '2027-01-03 18:00:00', TIMESTAMP '2026-12-14 09:00:00', false),

(66, 3, 12, 'Bổ sung chức năng tách hóa đơn và gộp bàn cho đoàn khách lớn',
 'Cho phép thu ngân tách thanh toán theo món hoặc chia đều hóa đơn nhanh chóng trong giờ cao điểm.',
 'TODO', 'MEDIUM', NULL, TIMESTAMP '2026-12-26 08:00:00', TIMESTAMP '2027-01-08 18:00:00', TIMESTAMP '2026-12-14 09:15:00', false),

-- =============================================================================
-- 1.7 TASKS — SPACE 4: RAG RESEARCH (6 Tasks | Mốc 16/12/2026)
-- =============================================================================
(67, 4, 13, 'Xây dựng bộ trích xuất nội dung PDF/DOCX bằng Apache Tika không lỗi font',
 'Hỗ trợ đọc tài liệu đặc tả tiếng Việt lên tới 15MB, giữ nguyên cấu trúc đề mục và bảng tính năng.',
 'DONE', 'URGENT', :u_son, TIMESTAMP '2026-12-01 08:30:00', TIMESTAMP '2026-12-08 18:00:00', TIMESTAMP '2026-12-01 08:00:00', false),

(68, 4, 13, 'Biên soạn 12 bộ dữ liệu mẫu tri thức WBS chuẩn IEEE 12207 & Scrum Guide',
 'Xây dựng kho mẫu cho các miền Y tế, Thương mại điện tử, Nhà hàng POS, Giáo dục và Quản lý dự án.',
 'DONE', 'HIGH', :u_thao, TIMESTAMP '2026-12-04 08:30:00', TIMESTAMP '2026-12-12 18:00:00', TIMESTAMP '2026-12-04 08:00:00', false),

(69, 4, 13, 'Tối ưu bộ chuyển đổi JSON chịu lỗi & tự sửa dấu phẩy thừa từ đầu ra AI',
 'Đảm bảo parser luôn đọc sạch JSON và có tầng tái tạo chính xác từ kế hoạch đã duyệt nếu API quá thời gian.',
 'IN_REVIEW', 'HIGH', :u_duy, TIMESTAMP '2026-12-10 08:30:00', TIMESTAMP '2026-12-17 18:00:00', TIMESTAMP '2026-12-10 08:00:00', false),

(70, 4, 13, 'Đo lường độ trễ phản hồi và lượng token tiêu thụ trên 3 tác tử AI',
 'So sánh chi phí token trước và sau khi áp dụng bộ nhớ đệm 5 phút và lọc top 12 công việc trọng tâm.',
 'IN_PROGRESS', 'MEDIUM', :u_khanh, TIMESTAMP '2026-12-12 08:30:00', TIMESTAMP '2026-12-20 18:00:00', TIMESTAMP '2026-12-12 08:00:00', false),

(71, 4, 14, 'Thử nghiệm tái sử dụng tri thức vi sai giữa các dự án tương đồng',
 'Đánh giá mức giảm thời gian lập kế hoạch khi hệ thống học lại cấu trúc Sprint từ các Space đã hoàn thành.',
 'TODO', 'MEDIUM', NULL, TIMESTAMP '2026-12-21 08:00:00', TIMESTAMP '2027-01-04 18:00:00', TIMESTAMP '2026-12-14 10:00:00', false),

(72, 4, 14, 'Tổng hợp bảng số liệu thực nghiệm AI đưa vào phụ lục báo cáo khóa luận',
 'Trình bày biểu đồ thời gian phản hồi, tỷ lệ phân rã hợp lệ và mức độ tiết kiệm token.',
 'TODO', 'LOW', NULL, TIMESTAMP '2026-12-28 08:00:00', TIMESTAMP '2027-01-12 18:00:00', TIMESTAMP '2026-12-14 10:15:00', false);

-- =============================================================================
-- 1.8 TASK NOTES — 38 BÌNH LUẬN THẢO LUẬN KỸ THUẬT THỰC TẾ (Tập trung son_luu, khanh, duy)
-- =============================================================================
INSERT INTO task_notes (id, task_id, author_id, note_content, created_at) VALUES
-- Sprint 2 overdue debt (Task 13)
(1, 13, :u_khanh,
 'Kiểm tra EXPLAIN ANALYZE trên bảng workspace_logs thấy truy vấn theo workspace_id kết hợp sắp xếp created_at đang chạy Seq Scan khi vượt 5.000 dòng. Cần thêm composite index sớm.',
 TIMESTAMP '2026-11-27 15:20:00'),
(2, 13, :u_son,
 'Khánh ưu tiên xử lý dứt điểm chỉ mục này trong tuần này để bảng nhật ký và AI Tổng hợp Báo cáo tải nhanh trên Azure nhé.',
 TIMESTAMP '2026-12-14 10:15:00'),
(3, 13, :u_khanh,
 'Đã viết xong câu lệnh tạo index và đang kiểm thử phân trang trên local Docker, sẽ đẩy PR trong chiều 16/12.',
 TIMESTAMP '2026-12-16 09:30:00'),

-- Sprint 3 (Task 17 — AI Phân rã)
(4, 17, :u_son,
 'Đã khóa chặt quy trình 3 bước của Requirement Agent: Lượt 1 luôn khảo sát Option A/B/C, Lượt 2 bắt buộc xuất Bản Demo rồi mới cho duyệt sang Canvas Preview.',
 TIMESTAMP '2026-12-05 16:40:00'),
(5, 17, :u_duy,
 'Đã kiểm tra nạp file tài liệu SRS Word và bấm duyệt kế hoạch Demo: tên Sprint trên Canvas đã sạch hoàn toàn, không còn dính hậu tố (7 ngày) nữa.',
 TIMESTAMP '2026-12-06 11:20:00'),

-- Sprint 3 overdue (Task 20 — WebSocket Mobile — duy_dev)
(6, 20, :u_duy,
 'Phát hiện lỗi kết nối WebSocket STOMP trên điện thoại: khi tắt màn hình hoặc chuyển ứng dụng quá 60 giây, trình duyệt ngắt kết nối ngầm khiến thẻ Kanban không tự cập nhật lại.',
 TIMESTAMP '2026-12-05 14:10:00'),
(7, 20, :u_khanh,
 'Duy bổ sung lắng nghe sự kiện document.visibilitychange kết hợp STOMP heartbeat 15 giây để tự động reconnect và gọi tải lại danh sách thẻ ngay khi mở sáng màn hình nhé.',
 TIMESTAMP '2026-12-07 10:05:00'),
(8, 20, :u_duy,
 'Mình đã xử lý xong phần reconnect trên Chrome Android, còn vướng một chút trên Safari iOS khi quay lại từ chế độ tiết kiệm pin nên bị quá hạn từ Sprint 3. Đang hoàn thiện nốt để kịp demo mobile.',
 TIMESTAMP '2026-12-15 16:45:00'),

-- Sprint 3 overdue (Task 21 — Redis Cache — lead_khanh)
(9, 21, :u_khanh,
 'Gặp vướng mắc kỹ thuật Redis Caching: khi 2 thành viên kéo thả liên tiếp thẻ Kanban trong vòng 1 giây, lệnh xóa cache trước khi commit Transaction gây race condition đọc lại dữ liệu cũ.',
 TIMESTAMP '2026-12-07 15:30:00'),
(10, 21, :u_son,
 'Khánh chuyển cơ chế evict cache sang @TransactionalEventListener(phase = AFTER_COMMIT) để chắc chắn PostgreSQL đã ghi xong rồi mới xóa khóa Redis.',
 TIMESTAMP '2026-12-08 09:45:00'),
(11, 21, :u_khanh,
 'Đã áp dụng AFTER_COMMIT thành công, lỗi lệch dữ liệu khi kéo thẻ liên tục đã hết hẳn. Còn bước chạy stress-test 20 thao tác song song trước khi chuyển sang Chờ duyệt.',
 TIMESTAMP '2026-12-15 14:20:00'),

-- Sprint 4 DONE (Task 22, 23, 24)
(12, 22, :u_khanh,
 'Đã triển khai xong luồng Quên mật khẩu OTP 6 chữ số (hiệu lực 5 phút, chống gửi dồn 45 giây, khóa sau 5 lần nhập sai) gửi qua notification-service.',
 TIMESTAMP '2026-12-11 17:00:00'),
(13, 22, :u_hoa,
 'Đã kiểm thử thực tế với hộp thư Gmail thật: email OTP về trong 3 giây, nhập sai 5 lần hệ thống tự hủy mã chuẩn bảo mật.',
 TIMESTAMP '2026-12-12 10:30:00'),
(14, 23, :u_duy,
 'Đã khắc phục dứt điểm Test Case TC01-06: đăng ký trùng Email (kể cả khác hoa thường) giờ trả HTTP 409 cùng thông báo tiếng Việt rõ ràng thay vì lỗi 500.',
 TIMESTAMP '2026-12-12 16:15:00'),
(15, 23, :u_son,
 'Tuyệt vời, các tài khoản đã tạo sẵn trên Local và Azure vẫn giữ nguyên BCrypt không bị ảnh hưởng gì. Duyệt hoàn thành Task-23!',
 TIMESTAMP '2026-12-13 09:10:00'),
(16, 24, :u_son,
 'Đã chuyển toàn bộ cuộc gọi lấy dữ liệu trong AI Service sang CompletableFuture song song và thêm bộ nhớ đệm 5 phút theo fingerprint Space, giảm mạnh độ trễ và token.',
 TIMESTAMP '2026-12-14 11:00:00'),

-- Sprint 4 IN_REVIEW (Task 25, 26, 27, 28)
(17, 25, :u_duy,
 'Đã hoàn thiện giao diện và logic AI Cảnh báo Rủi ro: lấy số liệu thật 4 trạng thái từ bảng Kanban, dịch 100% nhãn sang tiếng Việt và bỏ các đoạn văn lặp đôi.',
 TIMESTAMP '2026-12-15 11:30:00'),
(18, 25, :u_khanh,
 'Mình đã kiểm tra chéo số liệu giữa báo cáo AI và bảng Kanban trên Space 1: khớp 100%, Sprint 5 và Sprint 6 sắp tới đã được lọc sạch khỏi cảnh báo. Đề xuất Sơn duyệt hoàn thành!',
 TIMESTAMP '2026-12-16 08:40:00'),

(19, 26, :u_duy,
 'Đã hoàn thành AI Tổng hợp Báo cáo 3 phần và chức năng xuất file Excel 3 trang tính (Tổng quan, Mức độ hoàn thành thành viên, Danh sách công việc chi tiết).',
 TIMESTAMP '2026-12-15 15:10:00'),
(20, 26, :u_khanh,
 'Đã tải file Excel mở kiểm tra trên cả Microsoft Excel và Google Sheets: đầy đủ dữ liệu từng thành viên, không lỗi font tiếng Việt và thanh tiến độ cột Mức độ hoàn thành rất dễ nhìn. Đủ điều kiện duyệt.',
 TIMESTAMP '2026-12-16 09:15:00'),

(21, 27, :u_nam,
 'Đã mở rộng toàn bộ Landing Page ra chiều ngang màn hình 1600px, sửa hết liên kết điều hướng #kanban, #demo và đồng bộ đúng tên 3 AI Agents thực tế.',
 TIMESTAMP '2026-12-15 16:00:00'),
(22, 27, :u_khanh,
 'Giao diện trang chủ gọn và cân đối hơn trước nhiều, bấm các mục trên thanh điều hướng cuộn đúng vị trí. Đề xuất PM duyệt.',
 TIMESTAMP '2026-12-16 10:00:00'),

(23, 28, :u_hoa,
 'Đã chạy xong luồng duyệt chéo 3 tài khoản (Member -> Assistant -> PM). Email gửi đi đã hiện đúng mã Task-XX trong Space và link mở thẳng thẻ việc.',
 TIMESTAMP '2026-12-15 17:20:00'),
(24, 28, :u_son,
 'Hòa bổ sung thêm giúp mình ảnh chụp kiểm thử thông báo trên Safari iPhone ở bước 3 của Checklist rồi mình bấm duyệt hoàn thành luôn nhé.',
 TIMESTAMP '2026-12-16 11:05:00'),

-- Sprint 4 IN_PROGRESS overdue (Task 29 — Mobile Kanban — duy_dev & Task 30 — CI/CD — lead_khanh)
(25, 29, :u_duy,
 'Gặp vướng mắc nhỏ trên trình duyệt Android Chrome: thao tác vuốt ngang bảng Kanban đôi khi bị nhận nhầm thành sự kiện kéo thả thẻ công việc nên hơi khó thao tác một tay.',
 TIMESTAMP '2026-12-13 15:40:00'),
(26, 29, :u_nam,
 'Duy thử thêm nút chuyển trạng thái nhanh ngay dưới chân thẻ khi màn hình dưới 640px và chỉ kích hoạt kéo thả khi giữ tay 200ms để vừa vuốt ngang mượt vừa đổi trạng thái nhanh lúc demo mobile.',
 TIMESTAMP '2026-12-14 11:10:00'),
(27, 29, :u_son,
 'Hiện Duy đang giữ khá nhiều đầu việc ưu tiên cao trong Sprint 4 (Task-20, Task-29, Task-31, Task-33). Hôm nay mình sẽ rà soát trên AI Cảnh báo Rủi ro để san sẻ bớt việc cho Nam và Bảo phụ giúp.',
 TIMESTAMP '2026-12-16 13:20:00'),

(28, 30, :u_khanh,
 'Pipeline GitHub Actions đã phát hiện chính xác service thay đổi qua git diff nên thời gian deploy lên Azure VM giảm từ 9 phút xuống còn khoảng 2 phút. Đang bổ sung bước health-check sau khi restart container.',
 TIMESTAMP '2026-12-14 14:30:00'),
(29, 30, :u_bao,
 'Lưu ý giữ lệnh sed xử lý CRLF cho file mvnw và script reset-demo-data.sh khi đẩy từ Windows lên máy ảo Ubuntu Azure để không bị lỗi thực thi.',
 TIMESTAMP '2026-12-15 10:25:00'),

(30, 31, :u_duy,
 'Đã dựng xong giao diện thanh lọc theo người phụ trách và mức ưu tiên phía trên bảng Kanban, đang nối giữ nguyên bộ lọc khi nhận bản tin WebSocket mới.',
 TIMESTAMP '2026-12-15 18:10:00'),

(31, 32, :u_thao,
 'Đã chạy xanh 6/6 kịch bản JUnit trong AiServiceStageFlowTest bảo vệ chặt luồng phân rã 3 bước không bao giờ nhảy cóc.',
 TIMESTAMP '2026-12-16 10:45:00'),

-- Space 2: Telehealth discussions
(32, 52, :u_khanh,
 'Phòng gọi khám Video WebRTC 1-1 đã kết nối ổn định qua STUN server trên Wi-Fi khác lớp mạng, chất lượng hình ảnh 720p mượt.',
 TIMESTAMP '2026-12-14 16:00:00'),
(33, 52, :u_hoa,
 'Đã kiểm thử trên 4G có Symmetric NAT đôi khi kết nối mất 6 giây, đã mở Task-54 cấu hình thêm TURN Server dự phòng.',
 TIMESTAMP '2026-12-15 11:30:00'),
(34, 53, :u_duy,
 'Đang gặp lỗi lệch căn lề bảng danh mục thuốc khi xuất file PDF nhiều hơn 12 dòng thuốc, sẽ xử lý phân trang tự động trong chiều nay.',
 TIMESTAMP '2026-12-15 14:50:00'),

-- Space 3: POS Nhà hàng discussions
(35, 61, :u_duy,
 'Màn hình Bếp KDS nhận đơn mới dưới 300ms ngay khi khách bấm đặt món từ mã QR tại bàn, có cảnh báo đỏ cho món chờ quá 15 phút.',
 TIMESTAMP '2026-12-15 13:15:00'),
(36, 62, :u_khanh,
 'Gặp vướng mắc chữ ký IPN Callback trên môi trường VNPAY Sandbox do thứ tự mã hóa URL query tiếng Việt chưa khớp chuẩn UTF-8, đang xử lý dứt điểm hôm nay.',
 TIMESTAMP '2026-12-15 16:20:00'),
(37, 62, :u_son,
 'Khánh ưu tiên xử lý xong lỗi callback VNPAY trong ngày 16/12 để Linh chạy kiểm thử thanh toán trọn luồng vào ngày mai nhé.',
 TIMESTAMP '2026-12-16 09:50:00'),

-- Space 4: RAG Research discussions
(38, 69, :u_duy,
 'Đã bổ sung cơ chế cắt dấu phẩy thừa và tầng tái tạo Task từ Bản Demo đã duyệt giúp AI Phân rã hoạt động ổn định 100% kể cả khi mạng chập chờn.',
 TIMESTAMP '2026-12-16 11:40:00');

-- =============================================================================
-- 1.9 WORKSPACE LOGS — 36 NHẬT KÝ HOẠT ĐỘNG ĐẦY ĐỦ THEO TIMELINE THỰC TẾ
-- =============================================================================
INSERT INTO workspace_logs (id, workspace_id, task_id, user_id, action_type, old_value, new_value, log_message, created_at) VALUES
(1,  1, 1,  :u_son,   'STATUS_CHANGED', 'IN_REVIEW',   'DONE',        'Lưu Ngọc Cao Sơn đã nghiệm thu hoàn thành Task-1: Thiết kế kiến trúc Microservices & 4 CSDL PostgreSQL', TIMESTAMP '2026-11-11 17:30:00'),
(2,  1, 2,  :u_son,   'STATUS_CHANGED', 'IN_REVIEW',   'DONE',        'Lưu Ngọc Cao Sơn đã nghiệm thu hoàn thành Task-2: Cấu hình Eureka Discovery Server & API Gateway', TIMESTAMP '2026-11-12 17:00:00'),
(3,  1, 3,  :u_khanh, 'STATUS_CHANGED', 'IN_REVIEW',   'DONE',        'Trần Đỗ Đăng Khánh xác nhận hoàn tất kiểm tra Auth Service JWT & BCrypt (Task-3)', TIMESTAMP '2026-11-14 16:40:00'),
(4,  1, 4,  :u_son,   'STATUS_CHANGED', 'IN_REVIEW',   'DONE',        'Lưu Ngọc Cao Sơn đã duyệt hoàn thành Task-4: Khung giao diện Next.js 16 & Auth UI của Trần Duy', TIMESTAMP '2026-11-15 17:20:00'),
(5,  1, 6,  :u_son,   'SPRINT_CLOSED',  'ACTIVE',      'CLOSED',      'Đóng Sprint 1: Khởi Tạo Kiến Trúc Microservices & Bảo Mật JWT (Hoàn thành 6/6 công việc)', TIMESTAMP '2026-11-18 17:50:00'),
(6,  1, 7,  :u_son,   'STATUS_CHANGED', 'IN_REVIEW',   'DONE',        'Lưu Ngọc Cao Sơn đã duyệt hoàn thành Task-7: API Quản lý Workspace, Space & Mời thành viên', TIMESTAMP '2026-11-22 17:00:00'),
(7,  1, 9,  :u_son,   'STATUS_CHANGED', 'IN_REVIEW',   'DONE',        'Lưu Ngọc Cao Sơn đã duyệt hoàn thành Task-9: Bảng Kanban 4 cột kéo thả của Trần Duy', TIMESTAMP '2026-11-25 17:15:00'),
(8,  1, 10, :u_khanh, 'COMMENT_ADDED',  NULL,          NULL,          'Trần Đỗ Đăng Khánh kiểm tra Checklist Task-10 (Ngăn kéo chi tiết công việc & Thảo luận) đạt yêu cầu', TIMESTAMP '2026-11-26 14:30:00'),
(9,  1, 10, :u_son,   'STATUS_CHANGED', 'IN_REVIEW',   'DONE',        'Lưu Ngọc Cao Sơn đã duyệt hoàn thành Task-10: Ngăn kéo chi tiết công việc & Checklist', TIMESTAMP '2026-11-26 17:00:00'),
(10, 1, 13, :u_son,   'SPRINT_CLOSED',  'ACTIVE',      'CLOSED',      'Đóng Sprint 2: Quản Lý Workspace, Phân Quyền 3 Tầng & Kanban (6/7 hoàn thành, Task-13 nợ tối ưu chỉ mục)', TIMESTAMP '2026-11-28 17:45:00'),
(11, 1, 14, :u_son,   'STATUS_CHANGED', 'IN_REVIEW',   'DONE',        'Lưu Ngọc Cao Sơn đã duyệt hoàn thành Task-14: Cấu hình WebSocket STOMP đồng bộ Kanban tức thì', TIMESTAMP '2026-12-03 17:30:00'),
(12, 1, 15, :u_son,   'STATUS_CHANGED', 'IN_REVIEW',   'DONE',        'Lưu Ngọc Cao Sơn đã duyệt hoàn thành Task-15: Nghiệp vụ Đóng Sprint & Tự động Rollover của Trần Duy', TIMESTAMP '2026-12-04 17:10:00'),
(13, 1, 17, :u_son,   'STATUS_CHANGED', 'IN_REVIEW',   'DONE',        'Hoàn thiện Task-17: Requirement Agent phân rã 3 bước & Bảng Canvas Preview', TIMESTAMP '2026-12-06 17:00:00'),
(14, 1, 18, :u_son,   'STATUS_CHANGED', 'IN_REVIEW',   'DONE',        'Lưu Ngọc Cao Sơn đã duyệt hoàn thành Task-18: Biểu đồ Gantt Timeline của Trần Duy', TIMESTAMP '2026-12-07 17:30:00'),
(15, 1, 20, :u_duy,   'COMMENT_ADDED',  NULL,          NULL,          'Trần Duy ghi nhận lỗi ngắt kết nối WebSocket STOMP khi khóa màn hình điện thoại trên Task-20', TIMESTAMP '2026-12-07 10:15:00'),
(16, 1, 21, :u_khanh, 'COMMENT_ADDED',  NULL,          NULL,          'Trần Đỗ Đăng Khánh báo cáo vướng mắc Redis Cache race condition trên Task-21', TIMESTAMP '2026-12-07 15:35:00'),
(17, 1, 21, :u_son,   'SPRINT_CLOSED',  'ACTIVE',      'CLOSED',      'Đóng Sprint 3: WebSocket Thời Gian Thực, Rollover & AI Phân Rã (6/8 hoàn thành, 2 việc đang tiếp tục xử lý lỗi kỹ thuật)', TIMESTAMP '2026-12-08 17:50:00'),
(18, 1, 22, :u_khanh, 'STATUS_CHANGED', 'IN_PROGRESS', 'IN_REVIEW',   'Trần Đỗ Đăng Khánh bàn giao Task-22: Luồng Quên mật khẩu OTP 6 chữ số sang Chờ duyệt', TIMESTAMP '2026-12-11 17:05:00'),
(19, 1, 22, :u_son,   'STATUS_CHANGED', 'IN_REVIEW',   'DONE',        'Lưu Ngọc Cao Sơn đã duyệt hoàn thành Task-22: Luồng Quên mật khẩu OTP qua Email', TIMESTAMP '2026-12-12 11:00:00'),
(20, 1, 23, :u_duy,   'STATUS_CHANGED', 'IN_PROGRESS', 'IN_REVIEW',   'Trần Duy bàn giao Task-23: Khắc phục lỗi trùng Email TC01-06 sang Chờ duyệt', TIMESTAMP '2026-12-12 16:20:00'),
(21, 1, 23, :u_son,   'STATUS_CHANGED', 'IN_REVIEW',   'DONE',        'Lưu Ngọc Cao Sơn đã duyệt hoàn thành Task-23: Khắc phục TC01-06 & ràng buộc biểu mẫu', TIMESTAMP '2026-12-13 09:15:00'),
(22, 1, 24, :u_son,   'STATUS_CHANGED', 'IN_PROGRESS', 'DONE',        'Lưu Ngọc Cao Sơn hoàn tất Task-24: Tối ưu tải song song & Snapshot Cache 0 token cho AI Service', TIMESTAMP '2026-12-14 11:15:00'),
(23, 1, 25, :u_duy,   'STATUS_CHANGED', 'IN_PROGRESS', 'IN_REVIEW',   'Trần Duy bàn giao Task-25: AI Cảnh báo Rủi ro 100% tiếng Việt sang cột Chờ duyệt', TIMESTAMP '2026-12-15 11:35:00'),
(24, 1, 25, :u_khanh, 'COMMENT_ADDED',  NULL,          NULL,          'Trần Đỗ Đăng Khánh (Assistant) xác nhận kiểm tra đạt chuẩn & đề xuất PM duyệt Task-25', TIMESTAMP '2026-12-16 08:45:00'),
(25, 1, 26, :u_duy,   'STATUS_CHANGED', 'IN_PROGRESS', 'IN_REVIEW',   'Trần Duy bàn giao Task-26: AI Tổng hợp Báo cáo 3 phần & Xuất Excel 3 trang tính sang Chờ duyệt', TIMESTAMP '2026-12-15 15:15:00'),
(26, 1, 26, :u_khanh, 'COMMENT_ADDED',  NULL,          NULL,          'Trần Đỗ Đăng Khánh (Assistant) xác nhận file Excel UTF-8 đạt chuẩn & đề xuất PM duyệt Task-26', TIMESTAMP '2026-12-16 09:20:00'),
(27, 1, 27, :u_nam,   'STATUS_CHANGED', 'IN_PROGRESS', 'IN_REVIEW',   'Phạm Hoàng Nam bàn giao Task-27: Giao diện Trang chủ toàn màn hình sang cột Chờ duyệt', TIMESTAMP '2026-12-15 16:05:00'),
(28, 1, 27, :u_khanh, 'COMMENT_ADDED',  NULL,          NULL,          'Trần Đỗ Đăng Khánh (Assistant) đã kiểm tra liên kết điều hướng và đề xuất duyệt Task-27', TIMESTAMP '2026-12-16 10:05:00'),
(29, 1, 28, :u_hoa,   'STATUS_CHANGED', 'IN_PROGRESS', 'IN_REVIEW',   'Nguyễn Hòa bàn giao Task-28: Kiểm thử luồng duyệt chéo 3 tầng sang cột Chờ duyệt', TIMESTAMP '2026-12-15 17:25:00'),
(30, 1, 29, :u_duy,   'COMMENT_ADDED',  NULL,          NULL,          'Trần Duy ghi nhận vướng mắc vuốt ngang Kanban trên trình duyệt Android Chrome (Task-29)', TIMESTAMP '2026-12-13 15:45:00'),
(31, 1, 30, :u_khanh, 'COMMENT_ADDED',  NULL,          NULL,          'Trần Đỗ Đăng Khánh cập nhật tiến độ pipeline CI/CD deploy nhanh lên Azure VM (Task-30)', TIMESTAMP '2026-12-14 14:35:00'),
(32, 1, 31, :u_duy,   'STATUS_CHANGED', 'TODO',        'IN_PROGRESS', 'Trần Duy bắt đầu thực hiện Task-31: Bộ lọc nhanh Kanban theo thành viên và mức ưu tiên', TIMESTAMP '2026-12-13 08:40:00'),
(33, 1, 52, :u_khanh, 'STATUS_CHANGED', 'IN_PROGRESS', 'IN_REVIEW',   'Trần Đỗ Đăng Khánh bàn giao phòng gọi khám Video WebRTC 1-1 sang Chờ duyệt (Telehealth)', TIMESTAMP '2026-12-14 16:05:00'),
(34, 1, 53, :u_duy,   'COMMENT_ADDED',  NULL,          NULL,          'Trần Duy báo lỗi căn lề trang PDF đơn thuốc điện tử (Telehealth)', TIMESTAMP '2026-12-15 14:55:00'),
(35, 2, 61, :u_duy,   'STATUS_CHANGED', 'IN_PROGRESS', 'IN_REVIEW',   'Trần Duy bàn giao màn hình Bếp KDS thời gian thực sang Chờ duyệt (POS Nhà hàng)', TIMESTAMP '2026-12-15 13:20:00'),
(36, 2, 62, :u_khanh, 'COMMENT_ADDED',  NULL,          NULL,          'Trần Đỗ Đăng Khánh đang xử lý lỗi chữ ký IPN Callback VNPAY Sandbox (POS Nhà hàng)', TIMESTAMP '2026-12-15 16:25:00');

-- Reset all sequences in proga_workspace_db
SELECT setval(pg_get_serial_sequence('workspaces', 'id'), COALESCE(MAX(id), 1)) FROM workspaces;
SELECT setval(pg_get_serial_sequence('spaces', 'id'), COALESCE(MAX(id), 1)) FROM spaces;
SELECT setval(pg_get_serial_sequence('sprints', 'id'), COALESCE(MAX(id), 1)) FROM sprints;
SELECT setval(pg_get_serial_sequence('tasks', 'id'), COALESCE(MAX(id), 1)) FROM tasks;
SELECT setval(pg_get_serial_sequence('task_notes', 'id'), COALESCE(MAX(id), 1)) FROM task_notes;
SELECT setval(pg_get_serial_sequence('workspace_logs', 'id'), COALESCE(MAX(id), 1)) FROM workspace_logs;

-- =============================================================================
-- 2. AI SERVICE DATABASE (proga_ai_db) — Làm sạch lịch sử test cũ
-- =============================================================================
\c proga_ai_db;

TRUNCATE TABLE ai_chat_messages, ai_threads RESTART IDENTITY CASCADE;

INSERT INTO ai_knowledge_samples (space_id, title, domain, requirement_text, summary, tasks_json, created_at)
SELECT 1,
       'Hệ Thống Quản Lý Dự Án Tích Hợp AI — IUH-PROGA',
       'Quản lý Dự án Phần mềm / Agile Scrum AI',
       'Xây dựng hệ thống quản lý dự án phần mềm kiến trúc Microservices tích hợp bảng Kanban 4 cột, WebSocket thời gian thực, Email OTP và bộ ba AI Agents.',
       'Bộ tri thức chuẩn 6 Sprint cho bài toán quản lý dự án phần mềm Agile Scrum tích hợp AI.',
       '[]',
       TIMESTAMP '2026-12-15 10:00:00'
WHERE NOT EXISTS (
    SELECT 1 FROM ai_knowledge_samples WHERE space_id = 1 AND title LIKE '%IUH-PROGA%'
);

SELECT setval(pg_get_serial_sequence('ai_threads', 'id'), COALESCE(MAX(id), 1)) FROM ai_threads;
SELECT setval(pg_get_serial_sequence('ai_chat_messages', 'id'), COALESCE(MAX(id), 1)) FROM ai_chat_messages;
SELECT setval(pg_get_serial_sequence('ai_knowledge_samples', 'id'), COALESCE(MAX(id), 1)) FROM ai_knowledge_samples;

-- =============================================================================
-- 3. NOTIFICATION SERVICE DATABASE (proga_notification_db) — 16 Thông báo sát mốc 16/12/2026
-- =============================================================================
\c proga_notification_db;

ALTER TABLE notifications ADD COLUMN IF NOT EXISTS space_id BIGINT;
ALTER TABLE notifications ADD COLUMN IF NOT EXISTS task_id BIGINT;

TRUNCATE TABLE notifications RESTART IDENTITY CASCADE;

INSERT INTO notification_types (id, code, label) VALUES
(1, 'TASK_ASSIGNED', 'Giao việc mới'),
(2, 'TASK_IN_REVIEW', 'Công việc chờ duyệt'),
(3, 'TASK_APPROVED_DONE', 'Đã duyệt hoàn thành'),
(4, 'WORKSPACE_INVITE', 'Lời mời tham gia Workspace'),
(5, 'DEADLINE_WARNING', 'Cảnh báo hạn chót')
ON CONFLICT (id) DO NOTHING;

INSERT INTO notifications (id, user_id, workspace_id, space_id, task_id, title, content, is_read, type_id, created_at) VALUES
-- Thông báo cho son_luu (PM chính)
(1, :u_son,   1, 1, 25, 'Task-25 đang chờ Quản lý nghiệm thu',
 'Trần Duy vừa bàn giao Task-25 (Hoàn thiện AI Cảnh báo Rủi ro tiến độ 100% tiếng Việt) sang cột Chờ duyệt. Trần Đỗ Đăng Khánh đã xác nhận đủ điều kiện duyệt.',
 false, 2, TIMESTAMP '2026-12-16 08:45:00'),
(2, :u_son,   1, 1, 26, 'Task-26 đang chờ Quản lý nghiệm thu',
 'Trần Duy vừa bàn giao Task-26 (AI Tổng hợp Báo cáo 3 phần & Xuất file Excel 3 trang tính) sang Chờ duyệt. Trợ lý đã kiểm tra file Excel đạt chuẩn.',
 false, 2, TIMESTAMP '2026-12-16 09:20:00'),
(3, :u_son,   1, 1, 27, 'Task-27 đang chờ Quản lý nghiệm thu',
 'Phạm Hoàng Nam vừa bàn giao Task-27 (Cải tiến giao diện Trang chủ toàn màn hình) sang Chờ duyệt và đã qua bước kiểm tra sơ bộ của Trợ lý.',
 false, 2, TIMESTAMP '2026-12-16 10:05:00'),
(4, :u_son,   1, 1, 28, 'Task-28 đang chờ Quản lý kiểm tra',
 'Nguyễn Hòa vừa bàn giao Task-28 (Kiểm thử luồng duyệt chéo 3 tầng & Liên kết mở Task từ Email) vào cột Chờ duyệt.',
 false, 2, TIMESTAMP '2026-12-15 17:25:00'),
(5, :u_son,   1, 1, 29, 'Cảnh báo quá hạn: Task-29 & Quá tải nhân sự Sprint 4',
 'Trần Duy hiện đang phụ trách nhiều công việc ưu tiên cao (gồm Task-20, Task-29 quá hạn). Đề xuất mở AI Cảnh báo Rủi ro để điều phối hỗ trợ.',
 false, 5, TIMESTAMP '2026-12-16 13:00:00'),
(6, :u_son,   1, 2, 52, 'Telehealth: Phòng gọi Video WebRTC 1-1 chờ nghiệm thu',
 'Trần Đỗ Đăng Khánh vừa bàn giao Task-52 trong dự án Telehealth sang cột Chờ duyệt.',
 false, 2, TIMESTAMP '2026-12-15 16:10:00'),

-- Thông báo cho lead_khanh (Assistant ở Space 1 & PM ở Space 3)
(7, :u_khanh, 1, 1, 25, 'Có công việc mới chuyển sang Chờ duyệt (Task-25)',
 'Trần Duy vừa bàn giao Task-25 sang Chờ duyệt, mời Trợ lý kiểm tra sơ bộ danh sách bước thực hiện.',
 true,  2, TIMESTAMP '2026-12-15 11:35:00'),
(8, :u_khanh, 1, 1, 21, 'Cảnh báo quá hạn: Task-21 (Tối ưu bộ nhớ đệm Redis)',
 'Task-21 đã vượt hạn từ Sprint 3 (08/12/2026). Vui lòng hoàn tất kiểm thử đồng thời và cập nhật trạng thái.',
 false, 5, TIMESTAMP '2026-12-16 08:15:00'),
(9, :u_khanh, 1, 1, 30, 'Cảnh báo quá hạn: Task-30 (CI/CD GitHub Actions Azure VM)',
 'Task-30 đã quá hạn 2 ngày (hạn 14/12/2026). Ngô Quốc Bảo vừa gửi lưu ý cấu hình lệnh sed trên Ubuntu.',
 false, 5, TIMESTAMP '2026-12-16 09:00:00'),
(10, :u_khanh, 2, 3, 61, 'POS Nhà hàng: Màn hình Bếp KDS chờ PM duyệt',
 'Trần Duy vừa bàn giao Task-61 (Màn hình Bếp KDS thời gian thực) sang cột Chờ duyệt trong Space POS Nhà hàng.',
 false, 2, TIMESTAMP '2026-12-15 13:20:00'),

-- Thông báo cho duy_dev (Member chủ lực)
(11, :u_duy,  1, 1, 23, 'Quản lý đã duyệt hoàn thành Task-23',
 'Lưu Ngọc Cao Sơn đã nghiệm thu Task-23 (Khắc phục lỗi đăng ký trùng Email TC01-06) sang trạng thái Đã hoàn thành.',
 true,  3, TIMESTAMP '2026-12-13 09:15:00'),
(12, :u_duy,  1, 1, 25, 'Trợ lý đã xác nhận kiểm tra Task-25',
 'Trần Đỗ Đăng Khánh đã kiểm tra chéo số liệu Task-25 và gửi đề xuất duyệt hoàn thành lên Quản lý dự án.',
 false, 2, TIMESTAMP '2026-12-16 08:46:00'),
(13, :u_duy,  1, 1, 29, 'Phản hồi mới từ Phạm Hoàng Nam trên Task-29',
 'Phạm Hoàng Nam vừa góp ý thêm nút chuyển trạng thái nhanh trên màn hình điện thoại dưới 640px trong thẻ Task-29.',
 false, 1, TIMESTAMP '2026-12-14 11:12:00'),
(14, :u_duy,  1, 1, 20, 'Nhắc tiến độ: Task-20 (WebSocket STOMP trên Mobile)',
 'Task-20 đã quá hạn từ Sprint 3 (06/12/2026). Cần hoàn tất kiểm thử reconnect trên Mobile để kịp demo trực tiếp.',
 false, 5, TIMESTAMP '2026-12-16 08:30:00'),
(15, :u_duy,  1, 1, 33, 'Bạn được giao công việc mới: Task-33',
 'Lưu Ngọc Cao Sơn đã giao Task-33 (Xây dựng kịch bản dữ liệu mẫu sạch và công cụ reset nhanh cho Azure VM) cho bạn trong Sprint 4.',
 false, 1, TIMESTAMP '2026-12-15 08:30:00'),

-- Thông báo cho QA
(16, :u_hoa,  1, 1, 28, 'Phản hồi mới từ Quản lý trên Task-28',
 'Lưu Ngọc Cao Sơn đề nghị bổ sung ảnh chụp kiểm thử hiển thị trên Safari iPhone ở bước cuối của Task-28 trước khi bấm duyệt.',
 false, 1, TIMESTAMP '2026-12-16 11:06:00');

SELECT setval(pg_get_serial_sequence('notification_types', 'id'), COALESCE(MAX(id), 1)) FROM notification_types;
SELECT setval(pg_get_serial_sequence('notifications', 'id'), COALESCE(MAX(id), 1)) FROM notifications;
