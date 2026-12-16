<#
.SYNOPSIS
    IUH-PROGA - Reset & Seed Defense Demo Data (Local Windows Docker)
    TUYET DOI GIU NGUYEN 100% TAI KHOAN & MAT KHAU TRONG proga_auth_db!
.EXAMPLE
    .\scripts\reset-demo-data.ps1
#>

param(
    [string]$Container = "proga-postgres",
    [string]$PgUser = "postgres"
)

$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$SqlFile = Join-Path $ScriptDir "seed-demo-defense.sql"

if (-not (Test-Path $SqlFile)) {
    Write-Error "Khong tim thay file $SqlFile"
    exit 1
}

Write-Host "=====================================================================" -ForegroundColor Cyan
Write-Host " IUH-PROGA - NAP DU LIEU DEMO DOT 1 (MOC 16/12/2026 | GIU NGUYEN USER)" -ForegroundColor Cyan
Write-Host "=====================================================================" -ForegroundColor Cyan

$running = docker ps --format "{{.Names}}" | Where-Object { $_ -eq $Container }
if (-not $running) {
    Write-Error "Container PostgreSQL '$Container' chua chay! Hay chay docker compose up -d truoc."
    exit 1
}

Write-Host "`n[1/4] Doc danh sach tai khoan hien co trong proga_auth_db (CHI DOC, KHONG SUA)..." -ForegroundColor Yellow
docker exec $Container psql -U $PgUser -d proga_auth_db -c "SELECT id, username, email, COALESCE(full_name, '') AS full_name, is_admin FROM users ORDER BY id;"

$allIdsRaw = docker exec $Container psql -U $PgUser -d proga_auth_db -t -A -c "SELECT id FROM users WHERE is_admin = false ORDER BY id;"
$AllUserIds = @($allIdsRaw -split "`r?`n" | ForEach-Object { $_.Trim() } | Where-Object { $_ -match '^\d+$' })

if ($AllUserIds.Count -eq 0) {
    $allIdsRaw = docker exec $Container psql -U $PgUser -d proga_auth_db -t -A -c "SELECT id FROM users ORDER BY id;"
    $AllUserIds = @($allIdsRaw -split "`r?`n" | ForEach-Object { $_.Trim() } | Where-Object { $_ -match '^\d+$' })
}

if ($AllUserIds.Count -eq 0) {
    Write-Error "Bang users trong proga_auth_db dang rong!"
    exit 1
}

function Resolve-UserId {
    param([string]$Pattern, [int]$FallbackIdx)
    $query = "SELECT id FROM users WHERE LOWER(username) SIMILAR TO '$Pattern' OR LOWER(email) SIMILAR TO '$Pattern' ORDER BY is_admin ASC, id ASC LIMIT 1;"
    $found = (docker exec $Container psql -U $PgUser -d proga_auth_db -t -A -c $query) -join ""
    $found = $found.Trim()
    if ($found -match '^\d+$') {
        return $found
    }
    return $AllUserIds[$FallbackIdx % $AllUserIds.Count]
}

# 3 tai khoan trong tam (pm_sonluu, lead_khanh, dev_duy) + cac thanh vien khac
$U_SON   = Resolve-UserId "%(pm_sonluu|son_luu|sonluu|luungoccaoson0401)%" 0
$U_KHANH = Resolve-UserId "%(lead_khanh|dang_khanh|dangkhanh|luungoccaoson1712|khanh)%" 1
$U_DUY   = Resolve-UserId "%(dev_duy|duy_dev|sonarro1712|duy)%" 2
$U_PM2   = Resolve-UserId "%(pm_lananh|lananh)%" 3
$U_ASST  = Resolve-UserId "%(ba_tuan|sonarro0401|tuan)%" 4
$U_TRI   = Resolve-UserId "%(dev_minhtri|minhtri|tri)%" 5
$U_NAM   = Resolve-UserId "%(fe_nam|nam)%" 6
$U_HOA   = Resolve-UserId "%(tester_hoa|luungoccaoson2003|hoa)%" 7
$U_THAO  = Resolve-UserId "%(ai_thao|thao)%" 8
$U_BAO   = Resolve-UserId "%(devops_bao|bao)%" 9
$U_LINH  = Resolve-UserId "%(qa_linh|linh)%" 10

Write-Host "`n[2/4] Anh xa user_id that cho bo du lieu demo:" -ForegroundColor Yellow
Write-Host "  [Trong tam 1] pm_sonluu  (PM chinh)     = ID $U_SON" -ForegroundColor Green
Write-Host "  [Trong tam 2] lead_khanh (Assistant/PM) = ID $U_KHANH" -ForegroundColor Green
Write-Host "  [Trong tam 3] dev_duy    (Member chinh) = ID $U_DUY" -ForegroundColor Green
Write-Host "  --- Thanh vien phoi hop ---"
Write-Host "  PM phu = ID $U_PM2 | BA Tuan = ID $U_ASST | Tri = ID $U_TRI | Nam = ID $U_NAM"
Write-Host "  QA Hoa = ID $U_HOA | AI Thao = ID $U_THAO | DevOps Bao = ID $U_BAO | QA Linh = ID $U_LINH"

Write-Host "`n[3/4] Copy UTF-8 SQL vao container & nap 72 Tasks / 38 Thao luan / 36 Logs..." -ForegroundColor Yellow
docker cp "$SqlFile" "${Container}:/tmp/seed-demo-defense.sql"
if ($LASTEXITCODE -ne 0) {
    Write-Error "Khong the copy file SQL vao container $Container"
    exit $LASTEXITCODE
}

docker exec $Container psql -U $PgUser -d postgres -v ON_ERROR_STOP=1 `
    -v u_son=$U_SON `
    -v u_khanh=$U_KHANH `
    -v u_duy=$U_DUY `
    -v u_pm2=$U_PM2 `
    -v u_asst=$U_ASST `
    -v u_tri=$U_TRI `
    -v u_nam=$U_NAM `
    -v u_hoa=$U_HOA `
    -v u_thao=$U_THAO `
    -v u_bao=$U_BAO `
    -v u_linh=$U_LINH `
    -f /tmp/seed-demo-defense.sql

$psqlExit = $LASTEXITCODE
docker exec $Container rm -f /tmp/seed-demo-defense.sql | Out-Null

if ($psqlExit -ne 0) {
    Write-Error "Nap SQL that bai voi exit code $psqlExit"
    exit $psqlExit
}

Write-Host "`n[4/4] Dam bao moi tai khoan that hien co deu nhin thay Workspace 1 & Space 1..." -ForegroundColor Yellow
foreach ($uid in $AllUserIds) {
    $q = "INSERT INTO workspace_members (workspace_id, user_id, role_id, status, joined_at) VALUES (1, $uid, 3, 'ACCEPTED', TIMESTAMP '2026-11-10 09:00:00') ON CONFLICT (workspace_id, user_id) DO NOTHING; INSERT INTO space_members (space_id, user_id, role_id, joined_at) VALUES (1, $uid, 3, TIMESTAMP '2026-11-10 09:00:00') ON CONFLICT (space_id, user_id) DO NOTHING;"
    docker exec $Container psql -U $PgUser -d proga_workspace_db -q -c $q
}

$redisRunning = docker ps --format "{{.Names}}" | Where-Object { $_ -eq "proga-redis" }
if ($redisRunning) {
    docker exec proga-redis redis-cli FLUSHALL | Out-Null
    Write-Host "  -> Da xoa bo nho dem Redis (proga-redis)." -ForegroundColor Green
}

Write-Host "`n=====================================================================" -ForegroundColor Green
Write-Host " HOAN TAT NAP DU LIEU DEMO (MOC 16/12/2026)! THONG KE:" -ForegroundColor Green
Write-Host "=====================================================================" -ForegroundColor Green
docker exec $Container psql -U $PgUser -d proga_workspace_db -c "SELECT id, name, owner_id FROM workspaces ORDER BY id;"
docker exec $Container psql -U $PgUser -d proga_workspace_db -c "SELECT 'workspaces' AS table_name, COUNT(*) AS rows FROM workspaces UNION ALL SELECT 'spaces', COUNT(*) FROM spaces UNION ALL SELECT 'sprints', COUNT(*) FROM sprints UNION ALL SELECT 'tasks', COUNT(*) FROM tasks UNION ALL SELECT 'task_notes', COUNT(*) FROM task_notes UNION ALL SELECT 'workspace_logs', COUNT(*) FROM workspace_logs;"
docker exec $Container psql -U $PgUser -d proga_notification_db -c "SELECT 'notifications' AS table_name, COUNT(*) AS rows FROM notifications;"
Write-Host "XAC NHAN: 100% tai khoan & mat khau trong proga_auth_db giu nguyen khong thay doi!" -ForegroundColor Green
