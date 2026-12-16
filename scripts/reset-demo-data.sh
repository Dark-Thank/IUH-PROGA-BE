#!/usr/bin/env bash
set -euo pipefail

# =============================================================================
# IUH-PROGA — Reset & Seed Defense Demo Data (Azure VM / Linux)
# TUYỆT ĐỐI GIỮ NGUYÊN 100% TÀI KHOẢN & MẬT KHẨU TRONG proga_auth_db!
# Usage: sed -i 's/\r$//' scripts/reset-demo-data.sh && bash ./scripts/reset-demo-data.sh
# =============================================================================

CONTAINER="${POSTGRES_CONTAINER:-proga-postgres}"
PG_USER="${POSTGRES_USER:-postgres}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SQL_FILE="${SCRIPT_DIR}/seed-demo-defense.sql"

if [ ! -f "$SQL_FILE" ]; then
  echo "ERROR: Không tìm thấy file $SQL_FILE"
  exit 1
fi

echo "====================================================================="
echo " IUH-PROGA — NẠP DỮ LIỆU DEMO ĐỢT 1 (MỐC 16/12/2026 | GIỮ NGUYÊN USER)"
echo "====================================================================="

if ! docker ps --format '{{.Names}}' | grep -qx "$CONTAINER"; then
  echo "ERROR: Container PostgreSQL '$CONTAINER' chưa chạy! Kiểm tra bằng: docker ps"
  exit 1
fi

echo ""
echo "[1/4] Đọc danh sách tài khoản hiện có trong proga_auth_db (CHỈ ĐỌC, KHÔNG SỬA)..."
docker exec "$CONTAINER" psql -U "$PG_USER" -d proga_auth_db -c \
  "SELECT id, username, email, COALESCE(full_name, '') AS full_name, is_admin FROM users ORDER BY id;"

mapfile -t ALL_USER_IDS < <(docker exec "$CONTAINER" psql -U "$PG_USER" -d proga_auth_db -t -A -c \
  "SELECT id FROM users WHERE is_admin = false ORDER BY id;")

if [ "${#ALL_USER_IDS[@]}" -eq 0 ]; then
  mapfile -t ALL_USER_IDS < <(docker exec "$CONTAINER" psql -U "$PG_USER" -d proga_auth_db -t -A -c \
    "SELECT id FROM users ORDER BY id;")
fi

if [ "${#ALL_USER_IDS[@]}" -eq 0 ]; then
  echo "ERROR: Bảng users trong proga_auth_db đang rỗng!"
  exit 1
fi

resolve_user() {
  local pattern="$1"
  local fallback_idx="$2"
  local found
  found=$(docker exec "$CONTAINER" psql -U "$PG_USER" -d proga_auth_db -t -A -c \
    "SELECT id FROM users
     WHERE LOWER(username) SIMILAR TO '${pattern}'
        OR LOWER(email) SIMILAR TO '${pattern}'
     ORDER BY is_admin ASC, id ASC LIMIT 1;" | tr -d '[:space:]')
  if [ -n "$found" ]; then
    echo "$found"
  else
    local idx=$(( fallback_idx % ${#ALL_USER_IDS[@]} ))
    echo "${ALL_USER_IDS[$idx]}"
  fi
}

# 3 tài khoản trọng tâm test (pm_sonluu, lead_khanh, dev_duy) + các thành viên khác
U_SON=$(resolve_user   "%(pm_sonluu|son_luu|sonluu|luungoccaoson0401)%" 0)
U_KHANH=$(resolve_user "%(lead_khanh|dang_khanh|dangkhanh|luungoccaoson1712|khanh)%" 1)
U_DUY=$(resolve_user   "%(dev_duy|duy_dev|sonarro1712|duy)%" 2)
U_PM2=$(resolve_user   "%(pm_lananh|lananh)%" 3)
U_ASST=$(resolve_user  "%(ba_tuan|sonarro0401|tuan)%" 4)
U_TRI=$(resolve_user   "%(dev_minhtri|minhtri|tri)%" 5)
U_NAM=$(resolve_user   "%(fe_nam|nam)%" 6)
U_HOA=$(resolve_user   "%(tester_hoa|luungoccaoson2003|hoa)%" 7)
U_THAO=$(resolve_user  "%(ai_thao|thao)%" 8)
U_BAO=$(resolve_user   "%(devops_bao|bao)%" 9)
U_LINH=$(resolve_user  "%(qa_linh|linh)%" 10)

echo ""
echo "[2/4] Ánh xạ user_id thật cho bộ dữ liệu demo:"
echo "  [Trọng tâm 1] pm_sonluu  (PM chính)     = ID $U_SON"
echo "  [Trọng tâm 2] lead_khanh (Assistant/PM) = ID $U_KHANH"
echo "  [Trọng tâm 3] dev_duy    (Member chính) = ID $U_DUY"
echo "  --- Thành viên phối hợp ---"
echo "  PM phụ = ID $U_PM2 | BA Tuấn = ID $U_ASST | Trí = ID $U_TRI | Nam = ID $U_NAM"
echo "  QA Hòa = ID $U_HOA | AI Thảo = ID $U_THAO | DevOps Bảo = ID $U_BAO | QA Linh = ID $U_LINH"

echo ""
echo "[3/4] Copy UTF-8 SQL vào container & nạp 72 Tasks / 38 Thảo luận / 36 Logs..."
docker cp "$SQL_FILE" "${CONTAINER}:/tmp/seed-demo-defense.sql"
docker exec "$CONTAINER" psql -U "$PG_USER" -d postgres -v ON_ERROR_STOP=1 \
  -v u_son="$U_SON" \
  -v u_khanh="$U_KHANH" \
  -v u_duy="$U_DUY" \
  -v u_pm2="$U_PM2" \
  -v u_asst="$U_ASST" \
  -v u_tri="$U_TRI" \
  -v u_nam="$U_NAM" \
  -v u_hoa="$U_HOA" \
  -v u_thao="$U_THAO" \
  -v u_bao="$U_BAO" \
  -v u_linh="$U_LINH" \
  -f /tmp/seed-demo-defense.sql
docker exec "$CONTAINER" rm -f /tmp/seed-demo-defense.sql

echo ""
echo "[4/4] Đảm bảo mọi tài khoản thật hiện có đều nhìn thấy Workspace 1 & Space 1..."
for uid in "${ALL_USER_IDS[@]}"; do
  [ -z "$uid" ] && continue
  docker exec "$CONTAINER" psql -U "$PG_USER" -d proga_workspace_db -q -c \
    "INSERT INTO workspace_members (workspace_id, user_id, role_id, status, joined_at) VALUES (1, ${uid}, 3, 'ACCEPTED', TIMESTAMP '2026-11-10 09:00:00') ON CONFLICT (workspace_id, user_id) DO NOTHING;
     INSERT INTO space_members (space_id, user_id, role_id, joined_at) VALUES (1, ${uid}, 3, TIMESTAMP '2026-11-10 09:00:00') ON CONFLICT (space_id, user_id) DO NOTHING;"
done

if docker ps --format '{{.Names}}' | grep -qx "proga-redis"; then
  docker exec proga-redis redis-cli FLUSHALL >/dev/null 2>&1 || true
  echo "  -> Đã xóa bộ nhớ đệm Redis (proga-redis)."
fi

echo ""
echo "====================================================================="
echo " HOÀN TẤT NẠP DỮ LIỆU DEMO (MỐC 16/12/2026)! THỐNG KÊ:"
echo "====================================================================="
docker exec "$CONTAINER" psql -U "$PG_USER" -d proga_workspace_db -c "SELECT id, name, owner_id FROM workspaces ORDER BY id;"
docker exec "$CONTAINER" psql -U "$PG_USER" -d proga_workspace_db -c "
SELECT 'workspaces'     AS table_name, COUNT(*) AS rows FROM workspaces
UNION ALL SELECT 'spaces',         COUNT(*) FROM spaces
UNION ALL SELECT 'sprints',        COUNT(*) FROM sprints
UNION ALL SELECT 'tasks',          COUNT(*) FROM tasks
UNION ALL SELECT 'task_notes',     COUNT(*) FROM task_notes
UNION ALL SELECT 'workspace_logs', COUNT(*) FROM workspace_logs;"

docker exec "$CONTAINER" psql -U "$PG_USER" -d proga_notification_db -c "
SELECT 'notifications' AS table_name, COUNT(*) AS rows FROM notifications;"

echo "XÁC NHẬN: 100% tài khoản & mật khẩu trong proga_auth_db giữ nguyên không thay đổi!"
