import hashlib
import json
import os
import re
import uuid
from contextlib import asynccontextmanager
from datetime import date
from pathlib import Path
from typing import Any

import asyncpg
import jwt
from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse, Response

from auth import ACCESS_SECONDS, decode_token, hash_password, issue_tokens, now_ms, record_flags, verify_password
from stock import (
    current_stock,
    days_in_month,
    explode_usage,
    grade,
    month_range,
    next_month,
    required_from_plans,
    allocate_finished,
    split_product_stock,
    stock_status,
)

YM_RE = re.compile(r"^\d{4}-\d{2}$")
DATE_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
TYPES = {"INBOUND", "OUTBOUND", "SCRAP", "ADJUST"}


@asynccontextmanager
async def lifespan(app: FastAPI):
    app.state.pool = await asyncpg.create_pool(os.environ["DATABASE_URL"], min_size=1, max_size=8)
    async with app.state.pool.acquire() as conn:
        await conn.execute(
            """
            CREATE TABLE IF NOT EXISTS item_photos (
                workspace_id BIGINT NOT NULL REFERENCES workspaces(id) ON DELETE CASCADE,
                kind TEXT NOT NULL,
                code_no INT NOT NULL,
                updated_at BIGINT NOT NULL,
                image BYTEA NOT NULL,
                PRIMARY KEY (workspace_id, kind, code_no)
            )
            """
        )
        await conn.execute("ALTER TABLE materials ADD COLUMN IF NOT EXISTS barcode TEXT NOT NULL DEFAULT ''")
        await conn.execute("ALTER TABLE products ADD COLUMN IF NOT EXISTS barcode TEXT NOT NULL DEFAULT ''")
        await conn.execute("ALTER TABLE finished_goods ADD COLUMN IF NOT EXISTS barcode TEXT NOT NULL DEFAULT ''")
        # 새 항목을 만든 폰이 붙인 표시. 번호가 같아도 다른 폰이 만든 다른 항목인지 구별한다.
        for table in ("materials", "products", "finished_goods"):
            await conn.execute(f"ALTER TABLE {table} ADD COLUMN IF NOT EXISTS client_uid TEXT NOT NULL DEFAULT ''")
        await conn.execute("ALTER TABLE workspaces ADD COLUMN IF NOT EXISTS screen_labels TEXT NOT NULL DEFAULT '{}'")
        await conn.execute("ALTER TABLE products ADD COLUMN IF NOT EXISTS safety_stock INT NOT NULL DEFAULT 0")
        await conn.execute("ALTER TABLE products ADD COLUMN IF NOT EXISTS made_material_id BIGINT NOT NULL DEFAULT 0")
        await conn.execute("ALTER TABLE products ADD COLUMN IF NOT EXISTS made_from TEXT NOT NULL DEFAULT ''")
        await conn.execute("ALTER TABLE finished_composition ADD COLUMN IF NOT EXISTS qty INT NOT NULL DEFAULT 1")
        await conn.execute("ALTER TABLE finished_composition ADD COLUMN IF NOT EXISTS place_id BIGINT NOT NULL DEFAULT 0")
        await conn.execute("ALTER TABLE workspaces ADD COLUMN IF NOT EXISTS manager_password_hash TEXT")
        await conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS can_edit_masters BOOLEAN NOT NULL DEFAULT FALSE")
        await conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS can_record BOOLEAN NOT NULL DEFAULT FALSE")
        await conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS can_record_inbound BOOLEAN NOT NULL DEFAULT FALSE")
        await conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS can_record_material_out BOOLEAN NOT NULL DEFAULT FALSE")
        await conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS can_record_production BOOLEAN NOT NULL DEFAULT FALSE")
        await conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS can_record_sequence BOOLEAN NOT NULL DEFAULT FALSE")
        await conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS can_record_finished BOOLEAN NOT NULL DEFAULT FALSE")
        # 이미 만들어진 칸의 기본값만 끈다. 들어 있는 담당자 권한은 바꾸지 않는다.
        await conn.execute(
            """
            ALTER TABLE users
                ALTER COLUMN can_record SET DEFAULT FALSE,
                ALTER COLUMN can_record_inbound SET DEFAULT FALSE,
                ALTER COLUMN can_record_material_out SET DEFAULT FALSE,
                ALTER COLUMN can_record_production SET DEFAULT FALSE,
                ALTER COLUMN can_record_sequence SET DEFAULT FALSE,
                ALTER COLUMN can_record_finished SET DEFAULT FALSE
            """
        )
        # 검색만으로 꺼 둔 이름은 칸이 나중에 붙으며 켜져 있었을 수 있어, 다섯 칸이 아직 모두 켜져 있을 때만 따라 끈다.
        await conn.execute(
            """
            UPDATE users SET
                can_record_inbound = FALSE,
                can_record_material_out = FALSE,
                can_record_production = FALSE,
                can_record_sequence = FALSE,
                can_record_finished = FALSE
            WHERE can_record = FALSE
              AND can_record_inbound AND can_record_material_out AND can_record_production
              AND can_record_sequence AND can_record_finished
            """
        )
        await conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS auth_version INT NOT NULL DEFAULT 0")
        await conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS masters_until BIGINT NOT NULL DEFAULT 0")
        await conn.execute(
            """
            CREATE TABLE IF NOT EXISTS product_openings (
                id BIGSERIAL PRIMARY KEY,
                workspace_id BIGINT NOT NULL REFERENCES workspaces(id),
                product_id BIGINT NOT NULL REFERENCES products(id),
                year_month CHAR(7) NOT NULL,
                qty INT NOT NULL,
                UNIQUE (workspace_id, product_id, year_month)
            )
            """
        )
        await conn.execute(
            """
            CREATE TABLE IF NOT EXISTS finished_production (
                id BIGSERIAL PRIMARY KEY,
                workspace_id BIGINT NOT NULL REFERENCES workspaces(id),
                client_uid VARCHAR(64),
                finished_good_id BIGINT NOT NULL REFERENCES finished_goods(id),
                work_date DATE NOT NULL,
                qty INT NOT NULL,
                updated_at BIGINT NOT NULL,
                updated_by BIGINT REFERENCES users(id),
                UNIQUE (workspace_id, finished_good_id, work_date)
            )
            """
        )
        await conn.execute(
            "CREATE UNIQUE INDEX IF NOT EXISTS finished_production_uid_idx "
            "ON finished_production (workspace_id, client_uid) WHERE client_uid IS NOT NULL"
        )
        await conn.execute(
            "ALTER TABLE product_openings ADD COLUMN IF NOT EXISTS sequence_qty INT NOT NULL DEFAULT 0"
        )
        await conn.execute(
            """
            CREATE TABLE IF NOT EXISTS sequence_shipments (
                id BIGSERIAL PRIMARY KEY,
                workspace_id BIGINT NOT NULL REFERENCES workspaces(id),
                client_uid VARCHAR(64),
                product_id BIGINT NOT NULL REFERENCES products(id),
                work_date DATE NOT NULL,
                qty INT NOT NULL,
                updated_at BIGINT NOT NULL,
                updated_by BIGINT REFERENCES users(id),
                UNIQUE (workspace_id, product_id, work_date)
            )
            """
        )
        await conn.execute(
            "CREATE UNIQUE INDEX IF NOT EXISTS sequence_shipments_uid_idx "
            "ON sequence_shipments (workspace_id, client_uid) WHERE client_uid IS NOT NULL"
        )
        await conn.execute(
            """
            CREATE TABLE IF NOT EXISTS sequence_scraps (
                id BIGSERIAL PRIMARY KEY,
                workspace_id BIGINT NOT NULL REFERENCES workspaces(id),
                client_uid VARCHAR(64),
                product_id BIGINT NOT NULL REFERENCES products(id),
                work_date DATE NOT NULL,
                qty INT NOT NULL,
                note TEXT NOT NULL DEFAULT '',
                updated_at BIGINT NOT NULL,
                updated_by BIGINT REFERENCES users(id),
                UNIQUE (workspace_id, product_id, work_date)
            )
            """
        )
        await conn.execute(
            "CREATE UNIQUE INDEX IF NOT EXISTS sequence_scraps_uid_idx "
            "ON sequence_scraps (workspace_id, client_uid) WHERE client_uid IS NOT NULL"
        )
        await conn.execute(
            """
            CREATE TABLE IF NOT EXISTS sequence_places (
                id BIGSERIAL PRIMARY KEY,
                workspace_id BIGINT NOT NULL REFERENCES workspaces(id),
                name VARCHAR(80) NOT NULL,
                sort_order INT NOT NULL DEFAULT 0,
                is_active BOOLEAN NOT NULL DEFAULT TRUE,
                UNIQUE (workspace_id, name)
            )
            """
        )
        await conn.execute(
            """
            CREATE TABLE IF NOT EXISTS sequence_days (
                id BIGSERIAL PRIMARY KEY,
                workspace_id BIGINT NOT NULL REFERENCES workspaces(id),
                client_uid VARCHAR(64),
                place_id BIGINT NOT NULL REFERENCES sequence_places(id),
                product_id BIGINT NOT NULL REFERENCES products(id),
                work_date DATE NOT NULL,
                inbound INT NOT NULL DEFAULT 0,
                support_qty INT NOT NULL DEFAULT 0,
                defect INT NOT NULL DEFAULT 0,
                note TEXT NOT NULL DEFAULT '',
                updated_at BIGINT NOT NULL,
                updated_by BIGINT REFERENCES users(id),
                UNIQUE (workspace_id, place_id, product_id, work_date)
            )
            """
        )
        await conn.execute(
            "ALTER TABLE sequence_days ADD COLUMN IF NOT EXISTS release_qty INT NOT NULL DEFAULT 0"
        )
        await conn.execute(
            "CREATE UNIQUE INDEX IF NOT EXISTS sequence_days_uid_idx "
            "ON sequence_days (workspace_id, client_uid) WHERE client_uid IS NOT NULL"
        )
        await conn.execute(
            """
            CREATE TABLE IF NOT EXISTS sequence_place_openings (
                id BIGSERIAL PRIMARY KEY,
                workspace_id BIGINT NOT NULL REFERENCES workspaces(id),
                place_id BIGINT NOT NULL REFERENCES sequence_places(id),
                product_id BIGINT NOT NULL REFERENCES products(id),
                year_month VARCHAR(7) NOT NULL,
                qty INT NOT NULL,
                UNIQUE (workspace_id, place_id, product_id, year_month)
            )
            """
        )
        # 서열장마다 단품별로 정한 리미트. 줄이 없으면 단품 안전재고를 따르고, 0이면 경보를 끈 것이다.
        await conn.execute(
            """
            CREATE TABLE IF NOT EXISTS sequence_place_limits (
                id BIGSERIAL PRIMARY KEY,
                workspace_id BIGINT NOT NULL REFERENCES workspaces(id),
                place_id BIGINT NOT NULL REFERENCES sequence_places(id) ON DELETE CASCADE,
                product_id BIGINT NOT NULL REFERENCES products(id) ON DELETE CASCADE,
                qty INT NOT NULL,
                UNIQUE (workspace_id, place_id, product_id)
            )
            """
        )
        await _migrate_legacy_sequence_once(conn)
        await conn.execute(
            """
            CREATE TABLE IF NOT EXISTS finished_support (
                id BIGSERIAL PRIMARY KEY,
                workspace_id BIGINT NOT NULL REFERENCES workspaces(id),
                finished_good_id BIGINT NOT NULL REFERENCES finished_goods(id),
                product_id BIGINT NOT NULL REFERENCES products(id),
                sort_order INT NOT NULL DEFAULT 0,
                qty INT NOT NULL DEFAULT 1,
                UNIQUE (finished_good_id, product_id)
            )
            """
        )
    yield
    await app.state.pool.close()


# 서버를 고쳐 배포할 때 앱 버전에 맞춰 올린다.
VERSION = "1.1.59"


def _build_id() -> str:
    """돌고 있는 코드의 지문. 버전 번호를 안 올렸어도 배포가 바뀌었는지 알 수 있다."""
    digest = hashlib.sha256()
    for path in sorted(Path(__file__).parent.glob("*.py")):
        digest.update(path.read_bytes().replace(b"\r\n", b"\n"))
    return digest.hexdigest()[:8]


BUILD = _build_id()

app = FastAPI(title="자재관리", version=VERSION, lifespan=lifespan)


def ok(data: Any = None, extra: dict | None = None, status: int = 200) -> JSONResponse:
    body: dict[str, Any] = {"ok": True, "serverTime": now_ms(), "data": data if data is not None else {}}
    if extra:
        body.update(extra)
    return JSONResponse(body, status_code=status)


def fail(code: str, message: str, status: int) -> JSONResponse:
    return JSONResponse(
        {"ok": False, "code": code, "message": message, "serverTime": now_ms()},
        status_code=status,
    )


def normalize_code(raw: str) -> str:
    return (raw or "").strip()


def valid_workspace_code(code: str) -> bool:
    return 1 <= len(code) <= 32


def valid_password(pw: str) -> bool:
    return 4 <= len(pw) <= 32


def valid_date(value: str) -> bool:
    """형식만 맞고 달력에 없는 날짜(2026-13-45)가 들어오면 묶음 전체가 실패하므로 여기서 거른다."""
    if not DATE_RE.match(value):
        return False
    try:
        date.fromisoformat(value)
    except ValueError:
        return False
    return True


def valid_ym(value: str) -> bool:
    return bool(YM_RE.match(value or ""))


def bearer(request: Request) -> str | None:
    header = request.headers.get("authorization") or request.headers.get("Authorization") or ""
    if header.lower().startswith("bearer "):
        return header[7:].strip()
    return None


async def current_actor(request: Request):
    token = bearer(request)
    if not token:
        return None, fail("UNAUTHORIZED", "토큰이 없습니다", 401)
    try:
        payload = decode_token(token, "access")
    except jwt.ExpiredSignatureError:
        return None, fail("UNAUTHORIZED", "토큰이 만료되었습니다", 401)
    except jwt.InvalidTokenError:
        return None, fail("UNAUTHORIZED", "토큰이 올바르지 않습니다", 401)
    pool: asyncpg.Pool = request.app.state.pool
    user = await pool.fetchrow(
        "SELECT u.*, w.code AS workspace_code, w.is_active AS workspace_active, w.token_version "
        "FROM users u JOIN workspaces w ON w.id = u.workspace_id WHERE u.id = $1",
        int(payload["sub"]),
    )
    if user is None or not user["is_active"]:
        return None, fail("UNAUTHORIZED", "사용자를 찾을 수 없습니다", 401)
    if not user["workspace_active"]:
        return None, fail("WORKSPACE_INACTIVE", "공장이 중지되었습니다", 403)
    if user["token_version"] != int(payload.get("tv") or 0):
        return None, fail("UNAUTHORIZED", "다시 로그인하세요", 401)
    if int(payload["wid"]) != user["workspace_id"]:
        return None, fail("FORBIDDEN", "다른 공장입니다", 403)
    if user["auth_version"] != int(payload.get("uv") or 0):
        return None, fail("UNAUTHORIZED", "다시 로그인하세요", 401)
    return user, None


def require_manager(user) -> JSONResponse | None:
    if user["role"] != "MANAGER":
        return fail("FORBIDDEN", "관리책임자만 할 수 있습니다", 403)
    return None


MASTERS_UNLOCK_MS = 60 * 60 * 1000


def can_edit_masters(user) -> bool:
    return (
        user["role"] == "MANAGER"
        or bool(user["can_edit_masters"])
        or int(user["masters_until"] or 0) > now_ms()
    )


def require_masters(user) -> JSONResponse | None:
    if not can_edit_masters(user):
        return fail("FORBIDDEN", "기초정보 수정은 관리자 암호를 넣은 뒤 할 수 있습니다", 403)
    return None


def can_record(user) -> bool:
    return record_flags(user)["canRecord"]


def allows_movement(user, typ: str, note: str = "") -> bool:
    flags = record_flags(user)
    if typ == "INBOUND":
        return flags["canRecordInbound"]
    if typ == "ADJUST":
        return user["role"] == "MANAGER"
    if typ in ("OUTBOUND", "SCRAP"):
        if flags["canRecordMaterialOut"]:
            return True
        return typ == "SCRAP" and str(note).startswith("생산불량") and flags["canRecordProduction"]
    return flags["canRecord"]


def reject_record(uid: str = "", message: str = "이 항목 저장 권한이 없습니다") -> dict[str, Any]:
    body = {"code": "FORBIDDEN", "message": message}
    if uid:
        body["clientUid"] = uid
    return body


def reject_search_only(uid: str = "") -> dict[str, Any]:
    return reject_record(uid, "검색만 가능한 이름입니다")


async def is_closed(pool, workspace_id: int, year_month: str) -> bool:
    row = await pool.fetchrow(
        "SELECT 1 FROM month_closes WHERE workspace_id = $1 AND year_month = $2",
        workspace_id,
        year_month,
    )
    return row is not None


async def made_into_materials(pool, workspace_id: int, start: date, end: date) -> dict[int, tuple[int, int]]:
    """자재로 쓰는 단품의 생산. {단품 id: (자재 id, 자재로 들어간 수량)}"""
    return {
        r["id"]: (r["made_material_id"], int(r["qty"] or 0))
        for r in await pool.fetch(
            "SELECT p.id, p.made_material_id, SUM(d.qty)::int AS qty FROM products p "
            "JOIN materials m ON m.id = p.made_material_id AND m.workspace_id = p.workspace_id AND m.is_active "
            "JOIN daily_production d ON d.product_id = p.id AND d.workspace_id = p.workspace_id "
            "WHERE p.workspace_id = $1 AND p.is_active AND p.made_from <> '' "
            "AND d.work_date >= $2 AND d.work_date < $3 AND to_char(d.work_date, 'YYYY-MM-DD') >= p.made_from "
            "GROUP BY p.id, p.made_material_id",
            workspace_id,
            start,
            end,
        )
    }


async def product_currents(pool, workspace_id: int, year_month: str) -> dict[int, dict[str, Any]]:
    start, end = month_range(year_month)
    products = await pool.fetch(
        "SELECT id FROM products WHERE workspace_id = $1 AND is_active = TRUE", workspace_id
    )
    openings: dict[int, tuple[int, int]] = {}
    for r in await pool.fetch(
        "SELECT product_id, qty, sequence_qty FROM product_openings "
        "WHERE workspace_id = $1 AND year_month = $2",
        workspace_id,
        year_month,
    ):
        openings[r["product_id"]] = (int(r["qty"]), int(r["sequence_qty"] or 0))
    made = {
        r["product_id"]: int(r["qty"] or 0)
        for r in await pool.fetch(
            "SELECT product_id, SUM(qty)::int AS qty FROM daily_production "
            "WHERE workspace_id = $1 AND work_date >= $2 AND work_date < $3 GROUP BY product_id",
            workspace_id,
            start,
            end,
        )
    }
    # 자재로 들어간 생산은 자재 재고에 있다. 단품 재고에 또 두면 두 번 세게 된다.
    for pid, (_, qty) in (await made_into_materials(pool, workspace_id, start, end)).items():
        made[pid] = made.get(pid, 0) - qty
    places = await pool.fetch(
        "SELECT id, name FROM sequence_places WHERE workspace_id = $1 AND is_active = TRUE "
        "ORDER BY sort_order, name",
        workspace_id,
    )
    day_rows = await pool.fetch(
        "SELECT place_id, product_id, SUM(inbound)::int AS inbound, SUM(support_qty)::int AS support, "
        "SUM(defect)::int AS defect, SUM(release_qty)::int AS release FROM sequence_days "
        "WHERE workspace_id = $1 AND work_date >= $2 AND work_date < $3 "
        "GROUP BY place_id, product_id",
        workspace_id,
        start,
        end,
    )
    place_open = {
        (r["place_id"], r["product_id"]): int(r["qty"] or 0)
        for r in await pool.fetch(
            "SELECT place_id, product_id, qty FROM sequence_place_openings "
            "WHERE workspace_id = $1 AND year_month = $2",
            workspace_id,
            year_month,
        )
    }
    use_places = bool(places) or bool(day_rows) or bool(place_open)
    shipped = {
        r["product_id"]: int(r["qty"] or 0)
        for r in await pool.fetch(
            "SELECT product_id, SUM(qty)::int AS qty FROM sequence_shipments "
            "WHERE workspace_id = $1 AND work_date >= $2 AND work_date < $3 GROUP BY product_id",
            workspace_id,
            start,
            end,
        )
    }
    scraps = {
        r["product_id"]: int(r["qty"] or 0)
        for r in await pool.fetch(
            "SELECT product_id, SUM(qty)::int AS qty FROM sequence_scraps "
            "WHERE workspace_id = $1 AND work_date >= $2 AND work_date < $3 GROUP BY product_id",
            workspace_id,
            start,
            end,
        )
    }
    composition: dict[int, int] = {}
    assigned: dict[int, dict[int, int]] = {}
    unassigned: dict[int, int] = {}
    place_ids = {p["id"] for p in places}
    for r in await pool.fetch(
        "SELECT c.product_id, c.place_id, SUM(f.qty * GREATEST(c.qty, 1))::int AS qty "
        "FROM finished_production f JOIN finished_composition c "
        "ON c.finished_good_id = f.finished_good_id AND c.workspace_id = f.workspace_id "
        "WHERE f.workspace_id = $1 AND f.work_date >= $2 AND f.work_date < $3 "
        "GROUP BY c.product_id, c.place_id",
        workspace_id,
        start,
        end,
    ):
        pid = r["product_id"]
        qty = int(r["qty"] or 0)
        place_id = int(r["place_id"] or 0)
        composition[pid] = composition.get(pid, 0) + qty
        if place_id in place_ids:
            assigned.setdefault(pid, {})[place_id] = assigned.get(pid, {}).get(place_id, 0) + qty
        else:
            unassigned[pid] = unassigned.get(pid, 0) + qty
    support_use: dict[int, int] = {}
    for r in await pool.fetch(
        "SELECT s.product_id, SUM(f.qty * GREATEST(s.qty, 1))::int AS qty "
        "FROM finished_production f JOIN finished_support s "
        "ON s.finished_good_id = f.finished_good_id AND s.workspace_id = f.workspace_id "
        "WHERE f.workspace_id = $1 AND f.work_date >= $2 AND f.work_date < $3 GROUP BY s.product_id",
        workspace_id,
        start,
        end,
    ):
        support_use[r["product_id"]] = int(r["qty"] or 0)
    out: dict[int, dict[str, Any]] = {}
    for p in products:
        pid = p["id"]
        opening, seq_opening = openings.get(pid, (0, 0))
        if not use_places:
            inhouse, sequence = split_product_stock(
                opening,
                made.get(pid, 0),
                shipped.get(pid, 0),
                seq_opening,
                composition.get(pid, 0) + support_use.get(pid, 0),
                scraps.get(pid, 0),
            )
            out[pid] = {"inhouse": inhouse, "sequence": sequence, "places": []}
            continue
        moves = []
        for place in places:
            hit = next((r for r in day_rows if r["place_id"] == place["id"] and r["product_id"] == pid), None)
            moves.append(
                {
                    "placeId": place["id"],
                    "opening": place_open.get((place["id"], pid), 0),
                    "inbound": int(hit["inbound"] or 0) if hit else 0,
                    "support": int(hit["support"] or 0) if hit else 0,
                    "defect": int(hit["defect"] or 0) if hit else 0,
                    "release": int(hit["release"] or 0) if hit else 0,
                }
            )
        lines, folded = allocate_finished(moves, unassigned.get(pid, 0), assigned.get(pid, {}))
        inbound_sum = sum(line["inbound"] for line in lines)
        release_sum = sum(line["release"] for line in lines)
        inhouse = opening + made.get(pid, 0) - inbound_sum + release_sum - folded
        sequence = sum(line["current"] for line in lines)
        out[pid] = {"inhouse": inhouse, "sequence": sequence, "places": lines}
    return out


async def material_currents(pool, workspace_id: int, year_month: str) -> dict[int, dict[str, Any]]:
    start, end = month_range(year_month)
    materials = await pool.fetch(
        "SELECT * FROM materials WHERE workspace_id = $1 AND is_active = TRUE ORDER BY code_no",
        workspace_id,
    )
    openings = {
        r["material_id"]: r["qty"]
        for r in await pool.fetch(
            "SELECT material_id, qty FROM opening_stocks WHERE workspace_id = $1 AND year_month = $2",
            workspace_id,
            year_month,
        )
    }
    moves = await pool.fetch(
        "SELECT material_id, type, qty, unit_price FROM stock_movements "
        "WHERE workspace_id = $1 AND occurred_on >= $2 AND occurred_on < $3",
        workspace_id,
        start,
        end,
    )
    productions = await pool.fetch(
        "SELECT product_id, SUM(qty)::int AS qty FROM daily_production "
        "WHERE workspace_id = $1 AND work_date >= $2 AND work_date < $3 GROUP BY product_id",
        workspace_id,
        start,
        end,
    )
    bom_rows = await pool.fetch("SELECT product_id, material_id, us_qty FROM product_bom WHERE workspace_id = $1", workspace_id)
    boms: dict[int, list[tuple[int, float]]] = {}
    for row in bom_rows:
        boms.setdefault(row["product_id"], []).append((row["material_id"], float(row["us_qty"])))
    usage = explode_usage({r["product_id"]: r["qty"] for r in productions}, boms)
    made: dict[int, int] = {}
    for mid, qty in (await made_into_materials(pool, workspace_id, start, end)).values():
        made[mid] = made.get(mid, 0) + qty
    out: dict[int, dict[str, Any]] = {}
    for m in materials:
        inbound = outbound = scrap = adjust = 0.0
        purchase = scrap_cost = 0.0
        for mv in moves:
            if mv["material_id"] != m["id"]:
                continue
            qty = float(mv["qty"])
            if mv["type"] == "INBOUND":
                inbound += qty
                purchase += qty * float(mv["unit_price"])
            elif mv["type"] == "OUTBOUND":
                outbound += qty
            elif mv["type"] == "SCRAP":
                scrap += qty
                scrap_cost += qty * float(mv["unit_price"])
            elif mv["type"] == "ADJUST":
                adjust += qty
        used = usage.get(m["id"], 0.0)
        opening = float(openings.get(m["id"], 0.0))
        current = current_stock(opening, inbound, outbound, scrap, adjust, used) + made.get(m["id"], 0)
        out[m["id"]] = {
            "row": m,
            "opening": opening,
            "inbound": inbound,
            "made": made.get(m["id"], 0),
            "outbound": outbound,
            "scrap": scrap,
            "adjust": adjust,
            "usage": used,
            "current": current,
            "purchaseAmount": purchase,
            "usageAmount": used * float(m["unit_price"]),
            "scrapCost": scrap_cost,
        }
    return out


@app.get("/")
@app.get("/health")
@app.get("/api/v1/health")
async def health():
    return {"ok": True, "service": "material", "version": VERSION, "build": BUILD, "serverTime": now_ms()}


APP_ADS_TXT = "google.com, pub-8340517961568043, DIRECT, f08c47fec0942fa0\n"


@app.get("/app-ads.txt")
async def app_ads_txt():
    return Response(content=APP_ADS_TXT, media_type="text/plain")


async def read_json(request: Request):
    try:
        return await request.json(), None
    except Exception:
        return None, fail("VALIDATION", "JSON 본문이 올바르지 않습니다", 400)


@app.post("/api/v1/workspaces")
async def create_workspace(request: Request):
    body, err = await read_json(request)
    if err:
        return err
    code = normalize_code(str(body.get("code") or ""))
    password = str(body.get("password") or "")
    name = normalize_code(str(body.get("name") or code))
    manager_name = normalize_code(str(body.get("managerName") or "관리자"))
    manager_password = str(body.get("managerPassword") or "")
    if not valid_workspace_code(code) or not valid_password(password):
        return fail("VALIDATION", "공장 ID는 1~32자, 암호는 4~32자입니다", 400)
    if manager_password and (not valid_password(manager_password) or manager_password == password):
        return fail("VALIDATION", "관리자 암호는 4~32자이고 공장 암호와 달라야 합니다", 400)
    pool: asyncpg.Pool = request.app.state.pool
    exists = await pool.fetchrow("SELECT id FROM workspaces WHERE code = $1", code)
    if exists:
        return fail("DUPLICATE_WORKSPACE", "이미 있는 공장입니다", 409)
    async with pool.acquire() as conn:
        async with conn.transaction():
            ws = await conn.fetchrow(
                "INSERT INTO workspaces (code, name, password_hash, manager_password_hash, created_at) "
                "VALUES ($1, $2, $3, $4, $5) RETURNING *",
                code,
                name or code,
                hash_password(password),
                hash_password(manager_password) if manager_password else None,
                now_ms(),
            )
            user = await conn.fetchrow(
                "INSERT INTO users (workspace_id, name, role, created_at, can_edit_masters, can_record, "
                "can_record_inbound, can_record_material_out, can_record_production, "
                "can_record_sequence, can_record_finished) "
                "VALUES ($1, $2, 'MANAGER', $3, TRUE, TRUE, TRUE, TRUE, TRUE, TRUE, TRUE) RETURNING *",
                ws["id"],
                manager_name or "관리자",
                now_ms(),
            )
    tokens = issue_tokens(user, ws)
    return ok(tokens)


@app.put("/api/v1/workspaces/me/password")
async def change_workspace_password(request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    denied = require_manager(user)
    if denied:
        return denied
    body, err = await read_json(request)
    if err:
        return err
    current = str(body.get("currentPassword") or "")
    password = str(body.get("password") or "")
    if not valid_password(password):
        return fail("VALIDATION", "암호는 4~32자입니다", 400)
    pool: asyncpg.Pool = request.app.state.pool
    ws = await pool.fetchrow("SELECT * FROM workspaces WHERE id = $1", user["workspace_id"])
    if ws is None or not verify_password(current, ws["password_hash"]):
        return fail("WORKSPACE_AUTH", "현재 공장 암호가 올바르지 않습니다", 401)
    if current == password:
        return fail("VALIDATION", "현재 암호와 같습니다", 400)
    if ws["manager_password_hash"] and verify_password(password, ws["manager_password_hash"]):
        return fail("VALIDATION", "공장 암호는 관리자 암호와 달라야 합니다", 400)
    ws = await pool.fetchrow(
        "UPDATE workspaces SET password_hash = $1, token_version = token_version + 1 WHERE id = $2 RETURNING *",
        hash_password(password),
        user["workspace_id"],
    )
    me = await pool.fetchrow("SELECT * FROM users WHERE id = $1", user["id"])
    return ok({"changed": True, **issue_tokens(me, ws)})


LABEL_KEYS = ("title", "materials", "production", "report")


def _clean_labels(raw: Any) -> dict:
    src = raw if isinstance(raw, dict) else {}
    out = {}
    for key in LABEL_KEYS:
        text = re.sub(r"[\r\n\t]", " ", str(src.get(key) or "")).strip()
        out[key] = text.removeprefix("(").removesuffix(")").strip()[:10]
    return out


@app.put("/api/v1/workspaces/me/labels")
async def set_screen_labels(request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    denied = require_manager(user)
    if denied:
        return denied
    body, err = await read_json(request)
    if err:
        return err
    labels = _clean_labels(body)
    pool: asyncpg.Pool = request.app.state.pool
    await pool.execute(
        "UPDATE workspaces SET screen_labels = $1 WHERE id = $2",
        json.dumps(labels, ensure_ascii=False),
        user["workspace_id"],
    )
    return ok({"labels": labels})


@app.put("/api/v1/workspaces/me/manager-password")
async def set_manager_password(request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    denied = require_manager(user)
    if denied:
        return denied
    body, err = await read_json(request)
    if err:
        return err
    current = str(body.get("currentPassword") or "")
    password = str(body.get("password") or "")
    pool: asyncpg.Pool = request.app.state.pool
    ws = await pool.fetchrow("SELECT * FROM workspaces WHERE id = $1", user["workspace_id"])
    if not valid_password(password) or verify_password(password, ws["password_hash"]):
        return fail("VALIDATION", "관리자 암호는 4~32자이고 공장 암호와 달라야 합니다", 400)
    if ws["manager_password_hash"] and not verify_password(current, ws["manager_password_hash"]):
        return fail("MANAGER_AUTH", "현재 관리자 암호가 올바르지 않습니다", 401)
    async with pool.acquire() as conn:
        async with conn.transaction():
            await conn.execute(
                "UPDATE workspaces SET manager_password_hash = $1 WHERE id = $2",
                hash_password(password),
                ws["id"],
            )
            # 예전 관리자 암호로 열어 둔 담당자 수정 권한은 닫는다.
            await conn.execute("UPDATE users SET masters_until = 0 WHERE workspace_id = $1", ws["id"])
            me = await conn.fetchrow("SELECT * FROM users WHERE id = $1", user["id"])
            ws = await conn.fetchrow("SELECT * FROM workspaces WHERE id = $1", ws["id"])
    return ok(issue_tokens(me, ws))


@app.get("/api/v1/workspaces/me/users")
async def list_users(request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    denied = require_manager(user)
    if denied:
        return denied
    rows = await request.app.state.pool.fetch(
        "SELECT * FROM users WHERE workspace_id = $1 ORDER BY role, name",
        user["workspace_id"],
    )
    return ok({
        "users": [
            {
                "id": r["id"],
                "name": r["name"],
                "role": r["role"],
                "canEditMasters": r["role"] == "MANAGER" or bool(r["can_edit_masters"]),
                **record_flags(r),
                "isActive": r["is_active"],
            }
            for r in rows
        ]
    })


@app.put("/api/v1/workspaces/me/users/{user_id}/permissions")
async def set_user_permissions(user_id: int, request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    denied = require_manager(user)
    if denied:
        return denied
    body, err = await read_json(request)
    if err:
        return err
    flag_names = {
        "canRecordInbound": "can_record_inbound",
        "canRecordMaterialOut": "can_record_material_out",
        "canRecordProduction": "can_record_production",
        "canRecordSequence": "can_record_sequence",
        "canRecordFinished": "can_record_finished",
    }
    current = await request.app.state.pool.fetchrow(
        "SELECT * FROM users WHERE id = $1 AND workspace_id = $2 AND role = 'STAFF'",
        user_id,
        user["workspace_id"],
    )
    if current is None:
        return fail("NOT_FOUND", "담당자를 찾을 수 없습니다", 404)
    values = {column: bool(current[column]) for column in flag_names.values()}
    specific = [key for key in flag_names if key in body]
    if "canRecord" in body and not specific:
        for column in values:
            values[column] = bool(body.get("canRecord"))
    else:
        for key in specific:
            values[flag_names[key]] = bool(body.get(key))
    masters = bool(body.get("canEditMasters")) if "canEditMasters" in body else bool(current["can_edit_masters"])
    if "canEditMasters" not in body and "canRecord" not in body and not specific:
        return fail("VALIDATION", "바꿀 권한이 없습니다", 400)
    any_record = any(values.values())
    row = await request.app.state.pool.fetchrow(
        "UPDATE users SET can_edit_masters = $1, can_record = $2, "
        "can_record_inbound = $3, can_record_material_out = $4, can_record_production = $5, "
        "can_record_sequence = $6, can_record_finished = $7 "
        "WHERE id = $8 RETURNING *",
        masters,
        any_record,
        values["can_record_inbound"],
        values["can_record_material_out"],
        values["can_record_production"],
        values["can_record_sequence"],
        values["can_record_finished"],
        user_id,
    )
    return ok({
        "id": row["id"],
        "name": row["name"],
        "canEditMasters": row["can_edit_masters"],
        **record_flags(row),
    })


@app.post("/api/v1/auth/login")
async def login(request: Request):
    body, err = await read_json(request)
    if err:
        return err
    code = normalize_code(str(body.get("workspaceId") or ""))
    password = str(body.get("password") or "")
    staff_name = normalize_code(str(body.get("staffName") or "담당자")) or "담당자"
    if not valid_workspace_code(code):
        return fail("WORKSPACE_AUTH", "공장 ID 또는 암호가 올바르지 않습니다", 401)
    pool: asyncpg.Pool = request.app.state.pool
    ws = await pool.fetchrow("SELECT * FROM workspaces WHERE code = $1", code)
    if ws is None or not verify_password(password, ws["password_hash"]):
        return fail("WORKSPACE_AUTH", "공장 ID 또는 암호가 올바르지 않습니다", 401)
    if not ws["is_active"]:
        return fail("WORKSPACE_INACTIVE", "공장이 중지되었습니다", 403)
    user = await pool.fetchrow(
        "SELECT * FROM users WHERE workspace_id = $1 AND name = $2",
        ws["id"],
        staff_name,
    )
    if user is None:
        user = await pool.fetchrow(
            "INSERT INTO users (workspace_id, name, role, created_at, can_record, "
            "can_record_inbound, can_record_material_out, can_record_production, "
            "can_record_sequence, can_record_finished) "
            "VALUES ($1, $2, 'STAFF', $3, FALSE, FALSE, FALSE, FALSE, FALSE, FALSE) RETURNING *",
            ws["id"],
            staff_name,
            now_ms(),
        )
    elif not user["is_active"]:
        return fail("FORBIDDEN", "중지된 사용자입니다", 403)
    return ok(issue_tokens(user, ws))


@app.post("/api/v1/auth/masters-unlock")
async def masters_unlock(request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    body, err = await read_json(request)
    if err:
        return err
    pool: asyncpg.Pool = request.app.state.pool
    ws = await pool.fetchrow("SELECT manager_password_hash FROM workspaces WHERE id = $1", user["workspace_id"])
    if not ws or not ws["manager_password_hash"]:
        return fail("NO_MANAGER_PASSWORD", "관리책임자가 먼저 설정에서 관리자 암호를 정해야 합니다", 409)
    if not verify_password(str(body.get("managerPassword") or ""), ws["manager_password_hash"]):
        return fail("MANAGER_AUTH", "관리자 암호가 올바르지 않습니다", 401)
    until = now_ms() + MASTERS_UNLOCK_MS
    await pool.execute("UPDATE users SET masters_until = $1 WHERE id = $2", until, user["id"])
    return ok({"canEditMasters": True, "mastersUntil": until})


@app.post("/api/v1/auth/refresh")
async def refresh(request: Request):
    body, err = await read_json(request)
    if err:
        return err
    token = str(body.get("refreshToken") or bearer(request) or "")
    if not token:
        return fail("UNAUTHORIZED", "토큰이 없습니다", 401)
    try:
        payload = decode_token(token, "refresh")
    except jwt.InvalidTokenError:
        return fail("UNAUTHORIZED", "토큰이 올바르지 않습니다", 401)
    pool: asyncpg.Pool = request.app.state.pool
    user = await pool.fetchrow("SELECT * FROM users WHERE id = $1 AND is_active = TRUE", int(payload["sub"]))
    ws = await pool.fetchrow("SELECT * FROM workspaces WHERE id = $1", int(payload["wid"]))
    if user is None or ws is None or not ws["is_active"]:
        return fail("UNAUTHORIZED", "다시 로그인하세요", 401)
    if ws["token_version"] != int(payload.get("tv") or 0):
        return fail("UNAUTHORIZED", "다시 로그인하세요", 401)
    if user["workspace_id"] != ws["id"] or user["auth_version"] != int(payload.get("uv") or 0):
        return fail("UNAUTHORIZED", "다시 로그인하세요", 401)
    return ok(issue_tokens(user, ws))


@app.post("/api/v1/auth/logout")
async def logout():
    return ok({"loggedOut": True})


@app.get("/api/v1/sync/snapshot")
async def snapshot(request: Request, yearMonth: str = ""):
    user, err = await current_actor(request)
    if err:
        return err
    if not valid_ym(yearMonth):
        return fail("VALIDATION", "yearMonth는 YYYY-MM 입니다", 400)
    wid = user["workspace_id"]
    pool: asyncpg.Pool = request.app.state.pool
    start, end = month_range(yearMonth)
    users = await pool.fetch("SELECT id, name, role FROM users WHERE workspace_id = $1 AND is_active = TRUE", wid)
    materials = await pool.fetch("SELECT * FROM materials WHERE workspace_id = $1 ORDER BY code_no", wid)
    openings = await pool.fetch(
        "SELECT id, material_id, year_month, qty FROM opening_stocks WHERE workspace_id = $1",
        wid,
    )
    movements = await pool.fetch(
        "SELECT * FROM stock_movements WHERE workspace_id = $1 AND occurred_on >= $2 AND occurred_on < $3 ORDER BY id",
        wid,
        start,
        end,
    )
    products = await pool.fetch("SELECT * FROM products WHERE workspace_id = $1 ORDER BY code_no", wid)
    bom = await pool.fetch("SELECT * FROM product_bom WHERE workspace_id = $1 ORDER BY product_id, sort_order", wid)
    production = await pool.fetch(
        "SELECT * FROM daily_production WHERE workspace_id = $1 AND work_date >= $2 AND work_date < $3 ORDER BY work_date",
        wid,
        start,
        end,
    )
    product_plans = await pool.fetch(
        "SELECT * FROM product_plans WHERE workspace_id = $1 AND year_month = $2",
        wid,
        yearMonth,
    )
    finished = await pool.fetch("SELECT * FROM finished_goods WHERE workspace_id = $1 ORDER BY code_no", wid)
    composition = await pool.fetch(
        "SELECT * FROM finished_composition WHERE workspace_id = $1 ORDER BY finished_good_id, sort_order",
        wid,
    )
    monthly_plans = await pool.fetch(
        "SELECT * FROM monthly_plans WHERE workspace_id = $1 AND year_month = $2",
        wid,
        yearMonth,
    )
    closes = await pool.fetch("SELECT * FROM month_closes WHERE workspace_id = $1", wid)
    product_openings = await pool.fetch(
        "SELECT * FROM product_openings WHERE workspace_id = $1",
        wid,
    )
    finished_output = await pool.fetch(
        "SELECT * FROM finished_production WHERE workspace_id = $1 AND work_date >= $2 AND work_date < $3 ORDER BY work_date",
        wid,
        start,
        end,
    )
    finished_support = await pool.fetch(
        "SELECT * FROM finished_support WHERE workspace_id = $1 ORDER BY finished_good_id, sort_order",
        wid,
    )
    sequence_shipments = await pool.fetch(
        "SELECT * FROM sequence_shipments WHERE workspace_id = $1 AND work_date >= $2 AND work_date < $3 ORDER BY work_date",
        wid,
        start,
        end,
    )
    sequence_scraps = await pool.fetch(
        "SELECT * FROM sequence_scraps WHERE workspace_id = $1 AND work_date >= $2 AND work_date < $3 ORDER BY work_date",
        wid,
        start,
        end,
    )
    sequence_places = await pool.fetch(
        "SELECT * FROM sequence_places WHERE workspace_id = $1 ORDER BY sort_order, name",
        wid,
    )
    sequence_days = await pool.fetch(
        "SELECT * FROM sequence_days WHERE workspace_id = $1 AND work_date >= $2 AND work_date < $3 ORDER BY work_date",
        wid,
        start,
        end,
    )
    sequence_place_openings = await pool.fetch(
        "SELECT * FROM sequence_place_openings WHERE workspace_id = $1",
        wid,
    )
    sequence_place_limits = await pool.fetch(
        "SELECT id, place_id, product_id, qty FROM sequence_place_limits WHERE workspace_id = $1",
        wid,
    )
    closed = any(r["year_month"] == yearMonth for r in closes)
    raw_labels = await pool.fetchval("SELECT screen_labels FROM workspaces WHERE id = $1", wid)
    try:
        labels = _clean_labels(json.loads(raw_labels or "{}"))
    except ValueError:
        labels = _clean_labels({})
    data = {
        "workspace": {"id": wid, "code": user["workspace_code"], "labels": labels},
        "yearMonth": yearMonth,
        "closed": closed,
        "serverTime": now_ms(),
        "me": {
            "id": user["id"],
            "role": user["role"],
            "canEditMasters": user["role"] == "MANAGER" or bool(user["can_edit_masters"]),
            **record_flags(user),
            "mastersUntil": int(user["masters_until"] or 0),
        },
        "users": [{"id": r["id"], "name": r["name"], "role": r["role"]} for r in users],
        "materials": [_material(r) for r in materials],
        "openings": [
            {"id": r["id"], "materialId": r["material_id"], "yearMonth": r["year_month"], "qty": float(r["qty"])}
            for r in openings
        ],
        "movements": [_movement(r) for r in movements],
        "products": [_product(r) for r in products],
        "bom": [
            {
                "id": r["id"],
                "productId": r["product_id"],
                "materialId": r["material_id"],
                "usQty": float(r["us_qty"]),
                "sortOrder": r["sort_order"],
            }
            for r in bom
        ],
        "production": [
            {"id": r["id"], "productId": r["product_id"], "workDate": r["work_date"].isoformat(), "qty": r["qty"]}
            for r in production
        ],
        "productPlans": [
            {"id": r["id"], "productId": r["product_id"], "yearMonth": r["year_month"], "qty": r["qty"]}
            for r in product_plans
        ],
        "finished": [_finished(r) for r in finished],
        "composition": [
            {
                "id": r["id"],
                "finishedGoodId": r["finished_good_id"],
                "productId": r["product_id"],
                "sortOrder": r["sort_order"],
                "qty": int(r["qty"] or 1),
                "placeId": int(r["place_id"] or 0),
                "placeName": next((p["name"] for p in sequence_places if p["id"] == r["place_id"]), ""),
            }
            for r in composition
        ],
        "productOpenings": [
            {
                "id": r["id"],
                "productId": r["product_id"],
                "yearMonth": r["year_month"],
                "qty": r["qty"],
                "sequenceQty": int(r["sequence_qty"] or 0),
            }
            for r in product_openings
        ],
        "finishedProduction": [
            {"id": r["id"], "finishedGoodId": r["finished_good_id"], "workDate": r["work_date"].isoformat(), "qty": r["qty"]}
            for r in finished_output
        ],
        "finishedSupport": [
            {
                "id": r["id"],
                "finishedGoodId": r["finished_good_id"],
                "productId": r["product_id"],
                "sortOrder": r["sort_order"],
                "qty": int(r["qty"] or 1),
            }
            for r in finished_support
        ],
        "sequenceShipments": [
            {"id": r["id"], "productId": r["product_id"], "workDate": r["work_date"].isoformat(), "qty": r["qty"]}
            for r in sequence_shipments
        ],
        "sequenceScraps": [
            {
                "id": r["id"],
                "productId": r["product_id"],
                "workDate": r["work_date"].isoformat(),
                "qty": r["qty"],
                "note": r["note"] or "",
            }
            for r in sequence_scraps
        ],
        "sequencePlaces": [
            {
                "id": r["id"],
                "name": r["name"],
                "sortOrder": r["sort_order"],
                "isActive": bool(r["is_active"]),
            }
            for r in sequence_places
        ],
        "sequenceDays": [
            {
                "id": r["id"],
                "placeId": r["place_id"],
                "productId": r["product_id"],
                "workDate": r["work_date"].isoformat(),
                "inbound": r["inbound"],
                "support": r["support_qty"],
                "defect": r["defect"],
                "release": int(r["release_qty"] or 0),
                "note": r["note"] or "",
            }
            for r in sequence_days
        ],
        "sequencePlaceOpenings": [
            {
                "id": r["id"],
                "placeId": r["place_id"],
                "productId": r["product_id"],
                "yearMonth": r["year_month"],
                "qty": r["qty"],
            }
            for r in sequence_place_openings
        ],
        "sequencePlaceLimits": [
            {"id": r["id"], "placeId": r["place_id"], "productId": r["product_id"], "qty": r["qty"]}
            for r in sequence_place_limits
        ],
        "monthlyPlans": [
            {"id": r["id"], "finishedGoodId": r["finished_good_id"], "yearMonth": r["year_month"], "qty": r["qty"]}
            for r in monthly_plans
        ],
        "closes": [
            {"yearMonth": r["year_month"], "closedAt": r["closed_at"], "closedBy": r["closed_by_name"] or str(r["closed_by"] or "")}
            for r in closes
        ],
    }
    return ok(data)


@app.post("/api/v1/sync/delete-movement")
async def delete_movement_api(request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    body, jerr = await read_json(request)
    if jerr:
        return jerr
    pool: asyncpg.Pool = request.app.state.pool
    async with pool.acquire() as conn:
        result = await _delete_movement(conn, user, body)
    if result.get("code"):
        return fail(str(result.get("code")), str(result.get("message") or "삭제하지 못했습니다"), 400)
    return ok(result)


@app.post("/api/v1/sync/delete-material")
async def delete_material_api(request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    denied = require_masters(user)
    if denied:
        return denied
    body, jerr = await read_json(request)
    if jerr:
        return jerr
    pool: asyncpg.Pool = request.app.state.pool
    async with pool.acquire() as conn:
        result = await _delete_material(conn, user, body)
    if result.get("code"):
        return fail(str(result.get("code")), str(result.get("message") or "삭제하지 못했습니다"), 400)
    return ok(result)


@app.post("/api/v1/sync/delete-product")
async def delete_product_api(request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    denied = require_masters(user)
    if denied:
        return denied
    body, jerr = await read_json(request)
    if jerr:
        return jerr
    pool: asyncpg.Pool = request.app.state.pool
    async with pool.acquire() as conn:
        result = await _delete_product(conn, user, body)
    if result.get("code"):
        return fail(str(result.get("code")), str(result.get("message") or "삭제하지 못했습니다"), 400)
    return ok(result)


@app.post("/api/v1/sync/delete-finished")
async def delete_finished_api(request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    denied = require_masters(user)
    if denied:
        return denied
    body, jerr = await read_json(request)
    if jerr:
        return jerr
    pool: asyncpg.Pool = request.app.state.pool
    async with pool.acquire() as conn:
        result = await _delete_finished(conn, user, body)
    if result.get("code"):
        return fail(str(result.get("code")), str(result.get("message") or "삭제하지 못했습니다"), 400)
    return ok(result)


PHOTO_KINDS = {"material", "product"}
PHOTO_MAX_BYTES = 400_000


def _valid_photo(kind: str, code_no: int) -> bool:
    return kind in PHOTO_KINDS and 1 <= code_no <= 1000


@app.get("/api/v1/photos")
async def photo_index(request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    pool: asyncpg.Pool = request.app.state.pool
    rows = await pool.fetch(
        "SELECT kind, code_no, updated_at FROM item_photos WHERE workspace_id = $1 ORDER BY kind, code_no",
        user["workspace_id"],
    )
    return ok(
        {
            "items": [
                {"kind": row["kind"], "codeNo": row["code_no"], "updatedAt": row["updated_at"]}
                for row in rows
            ]
        }
    )


@app.get("/api/v1/photos/{kind}/{code_no}")
async def photo_get(kind: str, code_no: int, request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    if not _valid_photo(kind, code_no):
        return fail("BAD_REQUEST", "사진 대상을 확인하세요", 400)
    pool: asyncpg.Pool = request.app.state.pool
    row = await pool.fetchrow(
        "SELECT image, updated_at FROM item_photos WHERE workspace_id = $1 AND kind = $2 AND code_no = $3",
        user["workspace_id"],
        kind,
        code_no,
    )
    if row is None:
        return fail("NOT_FOUND", "사진이 없습니다", 404)
    return Response(
        content=bytes(row["image"]),
        media_type="image/jpeg",
        headers={"X-Updated-At": str(row["updated_at"])},
    )


@app.put("/api/v1/photos/{kind}/{code_no}")
async def photo_put(kind: str, code_no: int, request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    denied = require_masters(user)
    if denied:
        return denied
    if not _valid_photo(kind, code_no):
        return fail("BAD_REQUEST", "사진 대상을 확인하세요", 400)
    updated = int(request.headers.get("x-updated-at") or 0)
    if updated <= 0:
        return fail("BAD_REQUEST", "사진 시각이 없습니다", 400)
    raw = await request.body()
    if not raw or len(raw) > PHOTO_MAX_BYTES:
        return fail("BAD_REQUEST", "사진 크기를 확인하세요", 400)
    pool: asyncpg.Pool = request.app.state.pool
    async with pool.acquire() as conn:
        existing = await conn.fetchrow(
            "SELECT updated_at FROM item_photos WHERE workspace_id = $1 AND kind = $2 AND code_no = $3",
            user["workspace_id"],
            kind,
            code_no,
        )
        if existing is not None and int(existing["updated_at"]) > updated:
            return ok({"skipped": True})
        await conn.execute(
            """
            INSERT INTO item_photos (workspace_id, kind, code_no, updated_at, image)
            VALUES ($1, $2, $3, $4, $5)
            ON CONFLICT (workspace_id, kind, code_no)
            DO UPDATE SET updated_at = EXCLUDED.updated_at, image = EXCLUDED.image
            """,
            user["workspace_id"],
            kind,
            code_no,
            updated,
            raw,
        )
    return ok({"saved": True})


@app.delete("/api/v1/photos/{kind}/{code_no}")
async def photo_delete(kind: str, code_no: int, request: Request, updatedAt: int = 0):
    user, err = await current_actor(request)
    if err:
        return err
    denied = require_masters(user)
    if denied:
        return denied
    if not _valid_photo(kind, code_no):
        return fail("BAD_REQUEST", "사진 대상을 확인하세요", 400)
    pool: asyncpg.Pool = request.app.state.pool
    async with pool.acquire() as conn:
        existing = await conn.fetchrow(
            "SELECT updated_at FROM item_photos WHERE workspace_id = $1 AND kind = $2 AND code_no = $3",
            user["workspace_id"],
            kind,
            code_no,
        )
        if existing is None:
            return ok({"deleted": True})
        if int(existing["updated_at"]) > updatedAt:
            return ok({"skipped": True})
        await conn.execute(
            "DELETE FROM item_photos WHERE workspace_id = $1 AND kind = $2 AND code_no = $3",
            user["workspace_id"],
            kind,
            code_no,
        )
    return ok({"deleted": True})


@app.post("/api/v1/sync/push")
async def push(request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    body, jerr = await read_json(request)
    if jerr:
        return jerr
    wid = user["workspace_id"]
    pool: asyncpg.Pool = request.app.state.pool
    accepted: list[dict[str, Any]] = []
    rejected: list[dict[str, Any]] = []
    notices: list[str] = []

    async with pool.acquire() as conn:
        async with conn.transaction():
            maps = {"materials": {}, "products": {}, "finished": {}, "materialCodes": {}, "productCodes": {}}
            if can_edit_masters(user):
                if body.get("masterEdits") is not None:
                    # 두 폰이 같은 때 새 항목을 올려도 번호를 하나씩 정하게 한다.
                    await conn.execute("SELECT pg_advisory_xact_lock($1)", wid)
                maps = await _upsert_masters(conn, user["workspace_id"], body)
                if body.get("masterEdits") is not None:
                    notices = await _apply_master_edits(conn, user["workspace_id"], body["masterEdits"], maps)
                # 권한이 없으면 답하지 않는다. 폰은 기초정보와 함께 두었다가 관리자 암호를 넣은 뒤 다시 보낸다.
                for item in body.get("openingEdits") or []:
                    target = "material" if item.get("target") == "material" else "product"
                    result = await _accept_opening_edit(conn, user, _kept_number(maps, target, item))
                    (accepted if "serverId" in result else rejected).append(result)
            for item in body.get("deletedMaterials") or []:
                result = await _delete_material(conn, user, item)
                (accepted if result.get("deleted") else rejected).append(result)
            for item in body.get("deletedProducts") or []:
                result = await _delete_product(conn, user, item)
                (accepted if result.get("deleted") else rejected).append(result)
            for item in body.get("deletedFinished") or []:
                result = await _delete_finished(conn, user, item)
                (accepted if result.get("deleted") else rejected).append(result)
            for item in body.get("deletedMovements") or []:
                remapped = dict(_kept_number(maps, "material", item))
                old = int(item.get("materialId") or 0)
                if old in maps["materials"]:
                    remapped["materialId"] = maps["materials"][old]
                result = await _delete_movement(conn, user, remapped)
                (accepted if "serverId" in result or result.get("deleted") else rejected).append(result)
            for item in body.get("movements") or []:
                item = _kept_number(maps, "material", item)
                remapped = dict(item)
                old = int(item.get("materialId") or 0)
                code_no = int(item.get("codeNo") or 0)
                if code_no in maps["materialCodes"]:
                    remapped["materialId"] = maps["materialCodes"][code_no]
                elif old in maps["materials"]:
                    remapped["materialId"] = maps["materials"][old]
                result = await _accept_movement(conn, user, remapped)
                (accepted if "serverId" in result else rejected).append(result)
            for item in body.get("production") or []:
                item = _kept_number(maps, "product", item)
                remapped = dict(item)
                old = int(item.get("productId") or 0)
                code_no = int(item.get("codeNo") or item.get("productCodeNo") or 0)
                if code_no in maps["productCodes"]:
                    remapped["productId"] = maps["productCodes"][code_no]
                elif old in maps["products"]:
                    remapped["productId"] = maps["products"][old]
                result = await _accept_production(conn, user, remapped)
                (accepted if "serverId" in result else rejected).append(result)
            for item in body.get("finishedProduction") or []:
                item = _kept_number(maps, "finished", item)
                remapped = dict(item)
                old = int(item.get("finishedGoodId") or 0)
                if old in maps["finished"]:
                    remapped["finishedGoodId"] = maps["finished"][old]
                result = await _accept_finished_production(conn, user, remapped)
                (accepted if "serverId" in result else rejected).append(result)
            for item in body.get("sequenceShipments") or []:
                item = _kept_number(maps, "product", item)
                remapped = dict(item)
                old = int(item.get("productId") or 0)
                code_no = int(item.get("codeNo") or item.get("productCodeNo") or 0)
                if code_no in maps["productCodes"]:
                    remapped["productId"] = maps["productCodes"][code_no]
                elif old in maps["products"]:
                    remapped["productId"] = maps["products"][old]
                result = await _accept_sequence_shipment(conn, user, remapped)
                (accepted if "serverId" in result else rejected).append(result)
            for item in body.get("sequenceScraps") or []:
                item = _kept_number(maps, "product", item)
                remapped = dict(item)
                old = int(item.get("productId") or 0)
                code_no = int(item.get("codeNo") or item.get("productCodeNo") or 0)
                if code_no in maps["productCodes"]:
                    remapped["productId"] = maps["productCodes"][code_no]
                elif old in maps["products"]:
                    remapped["productId"] = maps["products"][old]
                result = await _accept_sequence_scrap(conn, user, remapped)
                (accepted if "serverId" in result else rejected).append(result)
            for item in body.get("placeLimits") or []:
                result = await _accept_place_limit(conn, user, _kept_number(maps, "product", item))
                (accepted if "serverId" in result else rejected).append(result)
            for item in body.get("sequenceDays") or []:
                item = _kept_number(maps, "product", item)
                remapped = dict(item)
                old = int(item.get("productId") or 0)
                code_no = int(item.get("codeNo") or item.get("productCodeNo") or 0)
                if code_no in maps["productCodes"]:
                    remapped["productId"] = maps["productCodes"][code_no]
                elif old in maps["products"]:
                    remapped["productId"] = maps["products"][old]
                result = await _accept_sequence_day(conn, user, remapped)
                (accepted if "serverId" in result else rejected).append(result)
    return ok({
        "accepted": accepted,
        "rejected": rejected,
        "mastersApplied": can_edit_masters(user),
        "masterEdits": True,
        "notices": notices,
        # 폰이 보낸 번호와 다르게 저장한 항목. 폰은 남은 대기 항목과 사진을 이 번호로 옮긴다.
        "numbers": [
            {"target": target, "from": old, "to": new}
            for (target, old), new in maps.get("keptNumbers", {}).items() if new > 0
        ],
    })


@app.post("/api/v1/sync/import")
async def import_backup(request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    denied = require_manager(user)
    if denied:
        return denied
    body, jerr = await read_json(request)
    if jerr:
        return jerr
    bundle = body.get("bundle") if isinstance(body.get("bundle"), dict) else body
    wid = user["workspace_id"]
    pool: asyncpg.Pool = request.app.state.pool
    async with pool.acquire() as conn:
        async with conn.transaction():
            # 폰에는 한 달 입출고만 있다. 자료가 있는 공장을 통째로 바꾸면 다른 달과 다른 폰 입력이 사라진다.
            await conn.execute("SELECT id FROM workspaces WHERE id = $1 FOR UPDATE", wid)
            if await conn.fetchval("SELECT 1 FROM materials WHERE workspace_id = $1 LIMIT 1", wid):
                return fail("NOT_EMPTY", "서버에 이미 자료가 있어 통째로 바꾸지 않았습니다. 「서버와 맞추기」를 다시 누르세요", 409)
            await conn.execute("DELETE FROM month_closes WHERE workspace_id = $1", wid)
            await conn.execute("DELETE FROM finished_production WHERE workspace_id = $1", wid)
            await conn.execute("DELETE FROM sequence_days WHERE workspace_id = $1", wid)
            await conn.execute("DELETE FROM sequence_place_openings WHERE workspace_id = $1", wid)
            await conn.execute("DELETE FROM sequence_places WHERE workspace_id = $1", wid)
            await conn.execute("DELETE FROM sequence_scraps WHERE workspace_id = $1", wid)
            await conn.execute("DELETE FROM sequence_shipments WHERE workspace_id = $1", wid)
            await conn.execute("DELETE FROM finished_support WHERE workspace_id = $1", wid)
            await conn.execute("DELETE FROM product_openings WHERE workspace_id = $1", wid)
            await conn.execute("DELETE FROM monthly_plans WHERE workspace_id = $1", wid)
            await conn.execute("DELETE FROM finished_composition WHERE workspace_id = $1", wid)
            await conn.execute("DELETE FROM product_plans WHERE workspace_id = $1", wid)
            await conn.execute("DELETE FROM daily_production WHERE workspace_id = $1", wid)
            await conn.execute("DELETE FROM product_bom WHERE workspace_id = $1", wid)
            await conn.execute("DELETE FROM stock_movements WHERE workspace_id = $1", wid)
            await conn.execute("DELETE FROM opening_stocks WHERE workspace_id = $1", wid)
            await conn.execute("DELETE FROM finished_goods WHERE workspace_id = $1", wid)
            await conn.execute("DELETE FROM products WHERE workspace_id = $1", wid)
            await conn.execute("DELETE FROM materials WHERE workspace_id = $1", wid)
            mat_map = await _insert_materials(conn, wid, bundle.get("materials") or [])
            prod_map = await _insert_products(conn, wid, bundle.get("products") or [], mat_map)
            fin_map = await _insert_finished(conn, wid, bundle.get("finished") or [])
            await _insert_openings(conn, wid, bundle.get("openings") or [], mat_map)
            await _insert_movements(conn, wid, user, bundle.get("movements") or [], mat_map)
            await _insert_bom(conn, wid, bundle.get("bom") or [], prod_map, mat_map)
            await _insert_production(conn, wid, user, bundle.get("production") or [], prod_map)
            await _insert_product_plans(conn, wid, bundle.get("productPlans") or [], prod_map)
            place_map = await _insert_sequence_places(conn, wid, bundle.get("sequencePlaces") or [])
            await _insert_composition(conn, wid, bundle.get("composition") or [], fin_map, prod_map, place_map)
            await _insert_support(conn, wid, bundle.get("finishedSupport") or [], fin_map, prod_map)
            await _insert_monthly_plans(conn, wid, bundle.get("monthlyPlans") or [], fin_map)
            await _insert_product_openings(conn, wid, bundle.get("productOpenings") or [], prod_map)
            await _insert_finished_production(conn, wid, user, bundle.get("finishedProduction") or [], fin_map)
            await _insert_sequence_shipments(conn, wid, user, bundle.get("sequenceShipments") or [], prod_map)
            await _insert_sequence_scraps(conn, wid, user, bundle.get("sequenceScraps") or [], prod_map)
            await _insert_sequence_days(conn, wid, user, bundle.get("sequenceDays") or [], prod_map, place_map)
            await _insert_sequence_place_openings(
                conn, wid, bundle.get("sequencePlaceOpenings") or [], prod_map, place_map
            )
            await _insert_place_limits(conn, wid, bundle.get("sequencePlaceLimits") or [], prod_map, place_map)
            await _insert_closes(conn, wid, user, bundle.get("closes") or [])
    return ok(
        {
            "materials": len(mat_map),
            "products": len(prod_map),
            "finished": len(fin_map),
        }
    )


@app.post("/api/v1/stocktake")
async def stocktake(request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    denied = require_manager(user)
    if denied:
        return denied
    body, jerr = await read_json(request)
    if jerr:
        return jerr
    year_month = str(body.get("yearMonth") or "")
    occurred_on = str(body.get("occurredOn") or "")
    if not valid_ym(year_month) or not valid_date(occurred_on):
        return fail("VALIDATION", "날짜를 확인하세요", 400)
    if occurred_on[:7] != year_month:
        return fail("VALIDATION", "실사일은 해당 달이어야 합니다", 400)
    pool: asyncpg.Pool = request.app.state.pool
    if await is_closed(pool, user["workspace_id"], year_month):
        return fail("MONTH_CLOSED", "마감된 달입니다", 409)
    currents = await material_currents(pool, user["workspace_id"], year_month)
    by_code = {
        int(snap["row"]["code_no"]): mid
        for mid, snap in currents.items()
        if snap.get("row") is not None
    }
    created = []
    async with pool.acquire() as conn:
        async with conn.transaction():
            for item in body.get("counts") or []:
                mid = int(item.get("materialId") or 0)
                code_no = int(item.get("codeNo") or 0)
                if code_no > 0:
                    # 폰에서 새로 만든 자재의 id는 다른 자재의 서버 id와 같을 수 있어 번호로 찾는다.
                    mid = by_code.get(code_no, 0)
                physical = float(item.get("physicalQty"))
                snap = currents.get(mid)
                if snap is None:
                    continue
                diff = physical - snap["current"]
                if abs(diff) < 0.0001:
                    continue
                uid = str(item.get("clientUid") or "").strip() or f"stocktake-{year_month}-{code_no or mid}-{occurred_on}"
                reason = str(item.get("note") or "").strip()
                note = f"재고조사 조정 · {reason}" if reason else "재고조사 조정"
                row = await conn.fetchrow(
                    "INSERT INTO stock_movements "
                    "(workspace_id, client_uid, material_id, type, qty, unit_price, occurred_on, note, created_at, created_by, created_by_name) "
                    "VALUES ($1,$2,$3,'ADJUST',$4,$5,$6,$7,$8,$9,$10) "
                    "ON CONFLICT (workspace_id, client_uid) DO NOTHING RETURNING id",
                    user["workspace_id"],
                    uid,
                    mid,
                    diff,
                    float(snap["row"]["unit_price"]),
                    date.fromisoformat(occurred_on),
                    note,
                    now_ms(),
                    user["id"],
                    user["name"],
                )
                if row is None:
                    continue
                created.append({"materialId": mid, "qty": diff, "serverId": row["id"]})
    return ok({"adjustments": created})


@app.post("/api/v1/months/{year_month}/close")
async def close_month(year_month: str, request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    denied = require_manager(user)
    if denied:
        return denied
    if not valid_ym(year_month):
        return fail("VALIDATION", "yearMonth는 YYYY-MM 입니다", 400)
    pool: asyncpg.Pool = request.app.state.pool
    if await is_closed(pool, user["workspace_id"], year_month):
        return fail("CONFLICT", "이미 마감된 달입니다", 409)
    currents = await material_currents(pool, user["workspace_id"], year_month)
    product_stock = await product_currents(pool, user["workspace_id"], year_month)
    nxt = next_month(year_month)
    async with pool.acquire() as conn:
        async with conn.transaction():
            claimed = await conn.fetchval(
                "INSERT INTO month_closes (workspace_id, year_month, closed_at, closed_by, closed_by_name) "
                "VALUES ($1,$2,$3,$4,$5) ON CONFLICT (workspace_id, year_month) DO NOTHING RETURNING year_month",
                user["workspace_id"],
                year_month,
                now_ms(),
                user["id"],
                user["name"],
            )
            if claimed is None:
                return fail("CONFLICT", "이미 마감된 달입니다", 409)
            for mid, snap in currents.items():
                await conn.execute(
                    "INSERT INTO opening_stocks (workspace_id, material_id, year_month, qty) "
                    "VALUES ($1,$2,$3,$4) "
                    "ON CONFLICT (workspace_id, material_id, year_month) DO UPDATE SET qty = EXCLUDED.qty",
                    user["workspace_id"],
                    mid,
                    nxt,
                    snap["current"],
                )
            for pid, snap in product_stock.items():
                await conn.execute(
                    "INSERT INTO product_openings (workspace_id, product_id, year_month, qty, sequence_qty) "
                    "VALUES ($1,$2,$3,$4,$5) "
                    "ON CONFLICT (workspace_id, product_id, year_month) "
                    "DO UPDATE SET qty = EXCLUDED.qty, sequence_qty = EXCLUDED.sequence_qty",
                    user["workspace_id"],
                    pid,
                    nxt,
                    snap["inhouse"],
                    snap["sequence"],
                )
                for place in snap["places"]:
                    await conn.execute(
                        "INSERT INTO sequence_place_openings "
                        "(workspace_id, place_id, product_id, year_month, qty) "
                        "VALUES ($1,$2,$3,$4,$5) "
                        "ON CONFLICT (workspace_id, place_id, product_id, year_month) DO UPDATE SET qty = EXCLUDED.qty",
                        user["workspace_id"],
                        place["placeId"],
                        pid,
                        nxt,
                        place["current"],
                    )
    return ok({"yearMonth": year_month, "nextMonth": nxt, "openings": len(currents)})


@app.delete("/api/v1/months/{year_month}/close")
async def reopen_month(year_month: str, request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    denied = require_manager(user)
    if denied:
        return denied
    await request.app.state.pool.execute(
        "DELETE FROM month_closes WHERE workspace_id = $1 AND year_month = $2",
        user["workspace_id"],
        year_month,
    )
    return ok({"yearMonth": year_month, "closed": False})


@app.get("/api/v1/reports/{year_month}")
async def report(year_month: str, request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    if not valid_ym(year_month):
        return fail("VALIDATION", "yearMonth는 YYYY-MM 입니다", 400)
    pool: asyncpg.Pool = request.app.state.pool
    start, end = month_range(year_month)
    currents = await material_currents(pool, user["workspace_id"], year_month)
    products = await pool.fetch("SELECT * FROM products WHERE workspace_id = $1", user["workspace_id"])
    bom_rows = await pool.fetch("SELECT * FROM product_bom WHERE workspace_id = $1", user["workspace_id"])
    production = await pool.fetch(
        "SELECT product_id, SUM(qty)::int AS qty FROM daily_production "
        "WHERE workspace_id = $1 AND work_date >= $2 AND work_date < $3 GROUP BY product_id",
        user["workspace_id"],
        start,
        end,
    )
    plans = {
        r["product_id"]: r["qty"]
        for r in await pool.fetch(
            "SELECT product_id, qty FROM product_plans WHERE workspace_id = $1 AND year_month = $2",
            user["workspace_id"],
            year_month,
        )
    }
    produced = {r["product_id"]: r["qty"] for r in production}
    made = await made_into_materials(pool, user["workspace_id"], start, end)
    price_by_mat = {mid: float(s["row"]["unit_price"]) for mid, s in currents.items()}
    boms: dict[int, list[tuple[int, float]]] = {}
    for row in bom_rows:
        boms.setdefault(row["product_id"], []).append((row["material_id"], float(row["us_qty"])))
    product_out = []
    sales = usage_amt = 0.0
    produced_qty = 0
    for p in products:
        lines = boms.get(p["id"], [])
        material_cost = sum(us * price_by_mat.get(mid, 0.0) for mid, us in lines)
        qty = produced.get(p["id"], 0)
        sell = float(p["sell_price"])
        # 자재로 들어간 생산은 그 자재를 쓰는 단품에서 한 번만 센다.
        own = qty - made.get(p["id"], (0, 0))[1]
        p_sales = own * sell
        p_usage = qty * material_cost
        sales += p_sales
        usage_amt += own * material_cost
        produced_qty += qty
        ratio = 0.0 if sell <= 0 else material_cost / sell
        product_out.append(
            {
                "productId": p["id"],
                "produced": qty,
                "monthPlan": plans.get(p["id"], 0),
                "materialCost": material_cost,
                "materialRatio": ratio,
                "usageAmount": p_usage,
                "salesAmount": p_sales,
            }
        )
    purchase = sum(s["purchaseAmount"] for s in currents.values())
    scrap_cost = sum(s["scrapCost"] for s in currents.values())
    inbound_qty = sum(s["inbound"] for s in currents.values())
    ratio = 0.0 if sales <= 0 else usage_amt / sales
    days = days_in_month(year_month)
    materials_out = []
    for mid, s in currents.items():
        m = s["row"]
        cover = None
        if s["usage"] > 0:
            daily = s["usage"] / max(days, 1)
            if daily > 0:
                cover = s["current"] / daily
        materials_out.append(
            {
                "materialId": mid,
                "codeNo": m["code_no"],
                "opening": s["opening"],
                "inbound": s["inbound"],
                "made": s["made"],
                "outbound": s["outbound"],
                "scrap": s["scrap"],
                "adjust": s["adjust"],
                "usage": s["usage"],
                "current": s["current"],
                "purchaseAmount": s["purchaseAmount"],
                "usageAmount": s["usageAmount"],
                "scrapCost": s["scrapCost"],
                "status": stock_status(s["current"], float(m["safety_stock"])),
                "daysCover": cover,
            }
        )
    return ok(
        {
            "yearMonth": year_month,
            "salesAmount": sales,
            "usageAmount": usage_amt,
            "purchaseAmount": purchase,
            "scrapCost": scrap_cost,
            "producedQty": produced_qty,
            "inboundQty": inbound_qty,
            "materialRatio": ratio,
            "grade": grade(ratio, sales),
            "materials": materials_out,
            "products": product_out,
        }
    )


@app.get("/api/v1/reports/{year_month}/shortage")
async def shortage(year_month: str, request: Request):
    user, err = await current_actor(request)
    if err:
        return err
    if not valid_ym(year_month):
        return fail("VALIDATION", "yearMonth는 YYYY-MM 입니다", 400)
    pool: asyncpg.Pool = request.app.state.pool
    currents = await material_currents(pool, user["workspace_id"], year_month)
    finished_plans = {
        r["finished_good_id"]: r["qty"]
        for r in await pool.fetch(
            "SELECT finished_good_id, qty FROM monthly_plans WHERE workspace_id = $1 AND year_month = $2",
            user["workspace_id"],
            year_month,
        )
    }
    comps: dict[int, list[int]] = {}
    for row in await pool.fetch(
        "SELECT finished_good_id, product_id FROM finished_composition WHERE workspace_id = $1 ORDER BY sort_order",
        user["workspace_id"],
    ):
        comps.setdefault(row["finished_good_id"], []).append(row["product_id"])
    boms: dict[int, list[tuple[int, float]]] = {}
    for row in await pool.fetch("SELECT product_id, material_id, us_qty FROM product_bom WHERE workspace_id = $1", user["workspace_id"]):
        boms.setdefault(row["product_id"], []).append((row["material_id"], float(row["us_qty"])))
    need = required_from_plans(finished_plans, comps, boms)
    items = []
    for mid, required in need.items():
        snap = currents.get(mid)
        if snap is None:
            continue
        short = max(0.0, required - snap["current"])
        if short <= 0:
            continue
        m = snap["row"]
        items.append(
            {
                "materialId": mid,
                "codeNo": m["code_no"],
                "name": m["name"],
                "unit": m["unit"],
                "required": required,
                "current": snap["current"],
                "shortage": short,
                "leadTimeDays": m["lead_time_days"],
            }
        )
    items.sort(key=lambda x: x["shortage"], reverse=True)
    return ok({"yearMonth": year_month, "items": items})


def _material(r) -> dict[str, Any]:
    return {
        "id": r["id"],
        "codeNo": r["code_no"],
        "name": r["name"],
        "unit": r["unit"],
        "packUnit": r["pack_unit"],
        "unitPrice": float(r["unit_price"]),
        "safetyStock": float(r["safety_stock"]),
        "leadTimeDays": r["lead_time_days"],
        "barcode": r["barcode"] or "",
        "note": r["note"],
        "isActive": r["is_active"],
        "updatedAt": r["updated_at"],
    }


def _product(r) -> dict[str, Any]:
    return {
        "id": r["id"],
        "codeNo": r["code_no"],
        "name": r["name"],
        "barcode": r["barcode"] or "",
        "sellPrice": float(r["sell_price"]),
        "isActive": r["is_active"],
        "updatedAt": r["updated_at"],
        "safetyStock": int(r["safety_stock"] or 0),
        "madeMaterialId": int(r["made_material_id"] or 0),
        "madeFrom": r["made_from"] or "",
    }


def _finished(r) -> dict[str, Any]:
    return {
        "id": r["id"],
        "codeNo": r["code_no"],
        "name": r["name"],
        "sellPrice": float(r["sell_price"]),
        "barcode": r["barcode"] or "",
        "isActive": r["is_active"],
        "updatedAt": r["updated_at"],
    }


def _movement(r) -> dict[str, Any]:
    return {
        "id": r["id"],
        "clientUid": r["client_uid"],
        "materialId": r["material_id"],
        "type": r["type"],
        "qty": float(r["qty"]),
        "unitPrice": float(r["unit_price"]),
        "occurredOn": r["occurred_on"].isoformat(),
        "note": r["note"],
        "createdAt": r["created_at"],
        "createdBy": r["created_by_name"] or str(r["created_by"] or ""),
    }


async def _delete_material(conn, user, item) -> dict[str, Any]:
    if not can_edit_masters(user):
        return {"code": "FORBIDDEN", "message": "기초정보 수정 권한이 없습니다"}
    wid = user["workspace_id"]
    row = await _find_master(conn, "materials", user, item)
    if row is None:
        return {"deleted": True, "serverId": 0}
    mid = row["id"]
    code = int(row["code_no"])
    moves = await conn.fetchval(
        "SELECT COUNT(*) FROM stock_movements WHERE workspace_id = $1 AND material_id = $2",
        wid,
        mid,
    )
    bom = await conn.fetchval(
        "SELECT COUNT(*) FROM product_bom WHERE workspace_id = $1 AND material_id = $2",
        wid,
        mid,
    )
    maker = await conn.fetchval(
        "SELECT code_no FROM products WHERE workspace_id = $1 AND made_material_id = $2 ORDER BY code_no LIMIT 1",
        wid,
        mid,
    )
    if maker:
        return {"code": "IN_USE", "kind": "material", "codeNo": code,
                "message": f"자재 NO.{code}는 단품 NO.{maker} 생산과 연결되어 있어 지우지 않았습니다"}
    if moves:
        return {"code": "IN_USE", "kind": "material", "codeNo": code,
                "message": f"자재 NO.{code}는 입출고 이력이 있어 지우지 않았습니다"}
    if bom:
        return {"code": "IN_USE", "kind": "material", "codeNo": code,
                "message": f"자재 NO.{code}는 단품 투입자재에 있어 지우지 않았습니다"}
    await conn.execute(
        "DELETE FROM opening_stocks WHERE workspace_id = $1 AND material_id = $2",
        wid,
        mid,
    )
    await conn.execute("DELETE FROM materials WHERE id = $1 AND workspace_id = $2", mid, wid)
    await conn.execute(
        "DELETE FROM item_photos WHERE workspace_id = $1 AND kind = 'material' AND code_no = $2",
        wid,
        int(row["code_no"]),
    )
    return {"deleted": True, "serverId": mid}


async def _find_master(conn, table: str, user, item):
    wid = user["workspace_id"]
    if item.get("uid"):
        # 만들고 서버에 올리기 전에 지운 항목. 번호로 찾으면 다른 폰이 그 번호로 만든 항목을 지운다.
        return await conn.fetchrow(
            f"SELECT * FROM {table} WHERE workspace_id = $1 AND client_uid = $2", wid, str(item["uid"])
        )
    code_no = int(item.get("codeNo") or 0)
    if code_no > 0:
        return await conn.fetchrow(
            f"SELECT * FROM {table} WHERE workspace_id = $1 AND code_no = $2",
            wid,
            code_no,
        )
    mid = int(item.get("id") or 0)
    if mid <= 0:
        return None
    return await conn.fetchrow(
        f"SELECT * FROM {table} WHERE id = $1 AND workspace_id = $2",
        mid,
        wid,
    )


async def _delete_product(conn, user, item) -> dict[str, Any]:
    if not can_edit_masters(user):
        return {"code": "FORBIDDEN", "message": "기초정보 수정 권한이 없습니다"}
    wid = user["workspace_id"]
    row = await _find_master(conn, "products", user, item)
    if row is None:
        return {"deleted": True, "serverId": 0}
    pid = row["id"]
    production = await conn.fetchval(
        "SELECT COUNT(*) FROM daily_production WHERE workspace_id = $1 AND product_id = $2",
        wid,
        pid,
    )
    finished = await conn.fetchval(
        "SELECT COUNT(*) FROM finished_composition WHERE workspace_id = $1 AND product_id = $2",
        wid,
        pid,
    )
    code = int(row["code_no"])
    shipped = await conn.fetchval(
        "SELECT COUNT(*) FROM sequence_shipments WHERE workspace_id = $1 AND product_id = $2",
        wid,
        pid,
    )
    scraps = await conn.fetchval(
        "SELECT COUNT(*) FROM sequence_scraps WHERE workspace_id = $1 AND product_id = $2",
        wid,
        pid,
    )
    support = await conn.fetchval(
        "SELECT COUNT(*) FROM finished_support WHERE workspace_id = $1 AND product_id = $2",
        wid,
        pid,
    )
    if production:
        return {"code": "IN_USE", "kind": "product", "codeNo": code,
                "message": f"단품 NO.{code}는 생산실적이 있어 지우지 않았습니다"}
    if shipped:
        return {"code": "IN_USE", "kind": "product", "codeNo": code,
                "message": f"단품 NO.{code}는 단품출고(서열) 실적이 있어 지우지 않았습니다"}
    if scraps:
        return {"code": "IN_USE", "kind": "product", "codeNo": code,
                "message": f"단품 NO.{code}는 서열 폐기 실적이 있어 지우지 않았습니다"}
    if finished:
        return {"code": "IN_USE", "kind": "product", "codeNo": code,
                "message": f"단품 NO.{code}는 완성품 구성에 있어 지우지 않았습니다"}
    days = await conn.fetchval(
        "SELECT COUNT(*) FROM sequence_days WHERE workspace_id = $1 AND product_id = $2",
        wid,
        pid,
    )
    if days:
        return {"code": "IN_USE", "kind": "product", "codeNo": code,
                "message": f"단품 NO.{code}는 서열장 실적이 있어 지우지 않았습니다"}
    if support:
        return {"code": "IN_USE", "kind": "product", "codeNo": code,
                "message": f"단품 NO.{code}는 단품지원에 있어 지우지 않았습니다"}
    await conn.execute("DELETE FROM sequence_place_openings WHERE workspace_id = $1 AND product_id = $2", wid, pid)
    await conn.execute("DELETE FROM sequence_days WHERE workspace_id = $1 AND product_id = $2", wid, pid)
    await conn.execute("DELETE FROM product_openings WHERE workspace_id = $1 AND product_id = $2", wid, pid)
    await conn.execute("DELETE FROM sequence_shipments WHERE workspace_id = $1 AND product_id = $2", wid, pid)
    await conn.execute("DELETE FROM sequence_scraps WHERE workspace_id = $1 AND product_id = $2", wid, pid)
    await conn.execute("DELETE FROM product_bom WHERE workspace_id = $1 AND product_id = $2", wid, pid)
    await conn.execute("DELETE FROM product_plans WHERE workspace_id = $1 AND product_id = $2", wid, pid)
    await conn.execute("DELETE FROM products WHERE id = $1 AND workspace_id = $2", pid, wid)
    await conn.execute(
        "DELETE FROM item_photos WHERE workspace_id = $1 AND kind = 'product' AND code_no = $2",
        wid,
        int(row["code_no"]),
    )
    return {"deleted": True, "serverId": pid}


async def _delete_finished(conn, user, item) -> dict[str, Any]:
    if not can_edit_masters(user):
        return {"code": "FORBIDDEN", "message": "기초정보 수정 권한이 없습니다"}
    wid = user["workspace_id"]
    row = await _find_master(conn, "finished_goods", user, item)
    if row is None:
        return {"deleted": True, "serverId": 0}
    fid = row["id"]
    made = await conn.fetchval(
        "SELECT COUNT(*) FROM finished_production WHERE workspace_id = $1 AND finished_good_id = $2",
        wid,
        fid,
    )
    if made:
        code = int(row["code_no"])
        return {"code": "IN_USE", "kind": "finished", "codeNo": code,
                "message": f"완성품 NO.{code}는 실적이 있어 지우지 않았습니다"}
    await conn.execute(
        "DELETE FROM finished_composition WHERE workspace_id = $1 AND finished_good_id = $2",
        wid,
        fid,
    )
    await conn.execute(
        "DELETE FROM finished_support WHERE workspace_id = $1 AND finished_good_id = $2",
        wid,
        fid,
    )
    await conn.execute(
        "DELETE FROM monthly_plans WHERE workspace_id = $1 AND finished_good_id = $2",
        wid,
        fid,
    )
    await conn.execute("DELETE FROM finished_goods WHERE id = $1 AND workspace_id = $2", fid, wid)
    return {"deleted": True, "serverId": fid}


async def _delete_movement(conn, user, item) -> dict[str, Any]:
    wid = user["workspace_id"]
    mid = int(item.get("id") or 0)
    typ = str(item.get("type") or "")
    occurred = str(item.get("occurredOn") or "")
    qty = float(item.get("qty") or 0)
    unit_price = float(item.get("unitPrice") or 0)
    row = None
    if mid > 0:
        found = await conn.fetchrow(
            "SELECT * FROM stock_movements WHERE id = $1 AND workspace_id = $2",
            mid,
            wid,
        )
        if found is not None and (
            not typ
            or (
                found["type"] == typ
                and float(found["qty"]) == qty
                and found["occurred_on"].isoformat() == occurred
            )
        ):
            row = found
        want_code = int(item.get("codeNo") or 0)
        if row is not None and want_code > 0:
            found_code = await conn.fetchval(
                "SELECT code_no FROM materials WHERE id = $1 AND workspace_id = $2",
                row["material_id"],
                wid,
            )
            if found_code != want_code:
                row = None
    uid = str(item.get("clientUid") or "").strip()
    if row is None and uid:
        row = await conn.fetchrow(
            "SELECT * FROM stock_movements WHERE workspace_id = $1 AND client_uid = $2",
            wid,
            uid,
        )
    if row is None:
        material_id = int(item.get("materialId") or 0)
        code_no = int(item.get("codeNo") or 0)
        if code_no > 0:
            mat = await conn.fetchrow(
                "SELECT id FROM materials WHERE workspace_id = $1 AND code_no = $2",
                wid,
                code_no,
            )
            material_id = mat["id"] if mat else 0
        if material_id > 0 and typ and valid_date(occurred):
            row = await conn.fetchrow(
                "SELECT * FROM stock_movements "
                "WHERE workspace_id = $1 AND material_id = $2 AND type = $3 "
                "AND qty = $4 AND unit_price = $5 AND occurred_on = $6 "
                "ORDER BY id DESC LIMIT 1",
                wid,
                material_id,
                typ,
                qty,
                unit_price,
                date.fromisoformat(occurred),
            )
    if row is None:
        return {"deleted": True, "serverId": 0}
    occurred = row["occurred_on"]
    year_month = occurred.isoformat()[:7] if hasattr(occurred, "isoformat") else str(occurred)[:7]
    if await is_closed(conn, wid, year_month):
        return {"code": "MONTH_CLOSED", "message": "마감된 달입니다"}
    if not allows_movement(user, row["type"], row["note"] or ""):
        return reject_record(message="이 이력 삭제 권한이 없습니다")
    await conn.execute(
        "DELETE FROM stock_movements WHERE id = $1 AND workspace_id = $2",
        row["id"],
        wid,
    )
    return {"deleted": True, "serverId": row["id"]}


async def _accept_movement(conn, user, item) -> dict[str, Any]:
    uid = str(item.get("clientUid") or "").strip()
    if not uid:
        return {"clientUid": uid, "code": "VALIDATION", "message": "clientUid가 필요합니다"}
    existing = await conn.fetchrow(
        "SELECT id FROM stock_movements WHERE workspace_id = $1 AND client_uid = $2",
        user["workspace_id"],
        uid,
    )
    if existing:
        return {"clientUid": uid, "serverId": existing["id"]}
    mid = int(item.get("materialId") or 0)
    typ = str(item.get("type") or "")
    if typ not in TYPES:
        return {"clientUid": uid, "code": "VALIDATION", "message": "type이 올바르지 않습니다"}
    if typ == "ADJUST" and user["role"] != "MANAGER":
        return {"clientUid": uid, "code": "FORBIDDEN", "message": "조정은 관리책임자만 할 수 있습니다"}
    occurred = str(item.get("occurredOn") or "")
    if not valid_date(occurred):
        return {"clientUid": uid, "code": "VALIDATION", "message": "날짜를 확인하세요"}
    if await is_closed(conn, user["workspace_id"], occurred[:7]):
        return {"clientUid": uid, "code": "MONTH_CLOSED", "message": "마감된 달입니다"}
    if not allows_movement(user, typ, str(item.get("note") or "")):
        return reject_record(uid, "자재 입고 권한이 없습니다" if typ == "INBOUND" else "반출·폐기 권한이 없습니다")
    mat = None
    code_no = int(item.get("codeNo") or 0)
    if code_no > 0:
        mat = await conn.fetchrow(
            "SELECT id FROM materials WHERE workspace_id = $1 AND code_no = $2",
            user["workspace_id"],
            code_no,
        )
    if mat is None and mid > 0:
        mat = await conn.fetchrow(
            "SELECT id FROM materials WHERE id = $1 AND workspace_id = $2",
            mid,
            user["workspace_id"],
        )
    if mat is None:
        return {"clientUid": uid, "code": "NOT_FOUND", "message": "자재가 없습니다"}
    mid = mat["id"]
    qty = float(item.get("qty") or 0)
    unit_price = float(item.get("unitPrice") or 0)
    if typ != "ADJUST" and not qty > 0:
        return {"clientUid": uid, "code": "VALIDATION", "message": "수량은 0보다 커야 합니다"}
    # 전체 올리기(import-)로 이미 들어간 같은 내용 행만 한 번 차지한다.
    # 같은 날 같은 수량 입고가 두 번 있는 것은 정상이라 일반 행과는 합치지 않는다.
    same = await conn.fetchrow(
        "SELECT id FROM stock_movements "
        "WHERE workspace_id = $1 AND material_id = $2 AND type = $3 "
        "AND qty = $4 AND unit_price = $5 AND occurred_on = $6 "
        "AND client_uid LIKE 'import-%' ORDER BY id LIMIT 1 FOR UPDATE",
        user["workspace_id"],
        mid,
        typ,
        qty,
        unit_price,
        date.fromisoformat(occurred),
    )
    if same:
        await conn.execute("UPDATE stock_movements SET client_uid = $1 WHERE id = $2", uid, same["id"])
        return {"clientUid": uid, "serverId": same["id"]}
    row = await conn.fetchrow(
        "INSERT INTO stock_movements "
        "(workspace_id, client_uid, material_id, type, qty, unit_price, occurred_on, note, created_at, created_by, created_by_name) "
        "VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11) RETURNING id",
        user["workspace_id"],
        uid,
        mid,
        typ,
        qty,
        unit_price,
        date.fromisoformat(occurred),
        str(item.get("note") or ""),
        now_ms(),
        user["id"],
        user["name"],
    )
    return {"clientUid": uid, "serverId": row["id"]}


async def _accept_production(conn, user, item) -> dict[str, Any]:
    uid = str(item.get("clientUid") or "").strip()
    if not uid:
        return {"clientUid": uid, "code": "VALIDATION", "message": "clientUid가 필요합니다"}
    existing = await conn.fetchrow(
        "SELECT id FROM daily_production WHERE workspace_id = $1 AND client_uid = $2",
        user["workspace_id"],
        uid,
    )
    if existing:
        return {"clientUid": uid, "serverId": existing["id"]}
    work_date = str(item.get("workDate") or "")
    if not valid_date(work_date):
        return {"clientUid": uid, "code": "VALIDATION", "message": "날짜를 확인하세요"}
    if await is_closed(conn, user["workspace_id"], work_date[:7]):
        return {"clientUid": uid, "code": "MONTH_CLOSED", "message": "마감된 달입니다"}
    if not record_flags(user)["canRecordProduction"]:
        return reject_record(uid, "단품 생산실적 권한이 없습니다")
    pid = int(item.get("productId") or 0)
    prod = None
    code_no = int(item.get("codeNo") or item.get("productCodeNo") or 0)
    if code_no > 0:
        prod = await conn.fetchrow(
            "SELECT id FROM products WHERE workspace_id = $1 AND code_no = $2",
            user["workspace_id"],
            code_no,
        )
    if prod is None and pid > 0:
        prod = await conn.fetchrow(
            "SELECT id FROM products WHERE id = $1 AND workspace_id = $2",
            pid,
            user["workspace_id"],
        )
    if prod is None:
        return {"clientUid": uid, "code": "NOT_FOUND", "message": "단품이 없습니다"}
    pid = prod["id"]
    qty = int(item.get("qty") or 0)
    same_day = await conn.fetchrow(
        "SELECT id FROM daily_production WHERE workspace_id = $1 AND product_id = $2 AND work_date = $3",
        user["workspace_id"],
        pid,
        date.fromisoformat(work_date),
    )
    if qty <= 0:
        if same_day:
            await conn.execute("DELETE FROM daily_production WHERE id = $1", same_day["id"])
            return {"clientUid": uid, "serverId": same_day["id"]}
        return {"clientUid": uid, "serverId": 0}
    if same_day:
        await conn.execute(
            "UPDATE daily_production SET qty = $1, client_uid = $2, updated_at = $3, updated_by = $4 WHERE id = $5",
            qty,
            uid,
            now_ms(),
            user["id"],
            same_day["id"],
        )
        return {"clientUid": uid, "serverId": same_day["id"]}
    row = await conn.fetchrow(
        "INSERT INTO daily_production "
        "(workspace_id, client_uid, product_id, work_date, qty, updated_at, updated_by) "
        "VALUES ($1,$2,$3,$4,$5,$6,$7) "
        "ON CONFLICT (workspace_id, product_id, work_date) DO UPDATE SET "
        "qty = EXCLUDED.qty, client_uid = EXCLUDED.client_uid, "
        "updated_at = EXCLUDED.updated_at, updated_by = EXCLUDED.updated_by RETURNING id",
        user["workspace_id"],
        uid,
        pid,
        date.fromisoformat(work_date),
        qty,
        now_ms(),
        user["id"],
    )
    return {"clientUid": uid, "serverId": row["id"]}


async def _accept_finished_production(conn, user, item) -> dict[str, Any]:
    wid = user["workspace_id"]
    uid = str(item.get("clientUid") or "").strip()
    if not uid:
        return {"clientUid": uid, "code": "VALIDATION", "message": "clientUid가 필요합니다"}
    existing = await conn.fetchrow(
        "SELECT id FROM finished_production WHERE workspace_id = $1 AND client_uid = $2",
        wid,
        uid,
    )
    if existing:
        return {"clientUid": uid, "serverId": existing["id"]}
    work_date = str(item.get("workDate") or "")
    if not valid_date(work_date):
        return {"clientUid": uid, "code": "VALIDATION", "message": "날짜를 확인하세요"}
    if await is_closed(conn, wid, work_date[:7]):
        return {"clientUid": uid, "code": "MONTH_CLOSED", "message": "마감된 달입니다"}
    if not record_flags(user)["canRecordFinished"]:
        return reject_record(uid, "완성품 실적 권한이 없습니다")
    fin = None
    code_no = int(item.get("codeNo") or 0)
    if code_no > 0:
        fin = await conn.fetchrow(
            "SELECT id FROM finished_goods WHERE workspace_id = $1 AND code_no = $2",
            wid,
            code_no,
        )
    fid = int(item.get("finishedGoodId") or 0)
    if fin is None and fid > 0:
        fin = await conn.fetchrow(
            "SELECT id FROM finished_goods WHERE id = $1 AND workspace_id = $2",
            fid,
            wid,
        )
    if fin is None:
        return {"clientUid": uid, "code": "NOT_FOUND", "message": "완성품이 없습니다"}
    fid = fin["id"]
    qty = int(item.get("qty") or 0)
    day = date.fromisoformat(work_date)
    same_day = await conn.fetchrow(
        "SELECT id FROM finished_production WHERE workspace_id = $1 AND finished_good_id = $2 AND work_date = $3",
        wid,
        fid,
        day,
    )
    if qty <= 0:
        if same_day:
            await conn.execute("DELETE FROM finished_production WHERE id = $1", same_day["id"])
            return {"clientUid": uid, "serverId": same_day["id"]}
        return {"clientUid": uid, "serverId": 0}
    if same_day:
        await conn.execute(
            "UPDATE finished_production SET qty = $1, client_uid = $2, updated_at = $3, updated_by = $4 WHERE id = $5",
            qty,
            uid,
            now_ms(),
            user["id"],
            same_day["id"],
        )
        return {"clientUid": uid, "serverId": same_day["id"]}
    row = await conn.fetchrow(
        "INSERT INTO finished_production "
        "(workspace_id, client_uid, finished_good_id, work_date, qty, updated_at, updated_by) "
        "VALUES ($1,$2,$3,$4,$5,$6,$7) "
        "ON CONFLICT (workspace_id, finished_good_id, work_date) DO UPDATE SET "
        "qty = EXCLUDED.qty, client_uid = EXCLUDED.client_uid, "
        "updated_at = EXCLUDED.updated_at, updated_by = EXCLUDED.updated_by RETURNING id",
        wid,
        uid,
        fid,
        day,
        qty,
        now_ms(),
        user["id"],
    )
    return {"clientUid": uid, "serverId": row["id"]}


async def _accept_sequence_shipment(conn, user, item) -> dict[str, Any]:
    return await _accept_product_day_qty(conn, user, item, "sequence_shipments")


async def _accept_sequence_scrap(conn, user, item) -> dict[str, Any]:
    return await _accept_product_day_qty(conn, user, item, "sequence_scraps", note=str(item.get("note") or ""))


async def _accept_sequence_day(conn, user, item) -> dict[str, Any]:
    uid = str(item.get("clientUid") or "").strip()
    if not uid:
        return {"clientUid": uid, "code": "VALIDATION", "message": "clientUid가 필요합니다"}
    existing = await conn.fetchrow(
        "SELECT id FROM sequence_days WHERE workspace_id = $1 AND client_uid = $2",
        user["workspace_id"],
        uid,
    )
    if existing:
        return {"clientUid": uid, "serverId": existing["id"]}
    work_date = str(item.get("workDate") or "")
    if not valid_date(work_date):
        return {"clientUid": uid, "code": "VALIDATION", "message": "날짜를 확인하세요"}
    if not record_flags(user)["canRecordSequence"]:
        return reject_record(uid, "출고 서열 권한이 없습니다")
    place_name = str(item.get("placeName") or "").strip()
    place = None
    if place_name:
        place = await conn.fetchrow(
            "SELECT id FROM sequence_places WHERE workspace_id = $1 AND name = $2",
            user["workspace_id"],
            place_name,
        )
    if place is None:
        return {"clientUid": uid, "code": "NOT_FOUND", "message": "서열장이 없습니다"}
    pid = int(item.get("productId") or 0)
    prod = None
    code_no = int(item.get("codeNo") or 0)
    if code_no > 0:
        prod = await conn.fetchrow(
            "SELECT id FROM products WHERE workspace_id = $1 AND code_no = $2",
            user["workspace_id"],
            code_no,
        )
    if prod is None and pid > 0:
        prod = await conn.fetchrow(
            "SELECT id FROM products WHERE id = $1 AND workspace_id = $2",
            pid,
            user["workspace_id"],
        )
    if prod is None:
        return {"clientUid": uid, "code": "NOT_FOUND", "message": "단품이 없습니다"}
    inbound = max(0, int(item.get("inbound") or 0))
    support = max(0, int(item.get("support") or 0))
    defect = max(0, int(item.get("defect") or 0))
    release = max(0, int(item.get("release") or 0))
    note = str(item.get("note") or "")
    same = await conn.fetchrow(
        "SELECT id FROM sequence_days WHERE workspace_id = $1 AND place_id = $2 AND product_id = $3 AND work_date = $4",
        user["workspace_id"],
        place["id"],
        prod["id"],
        date.fromisoformat(work_date),
    )
    if await is_closed(conn, user["workspace_id"], work_date[:7]):
        if same:
            return {"clientUid": uid, "serverId": same["id"]}
        return {"clientUid": uid, "code": "MONTH_CLOSED", "message": "마감된 달입니다"}
    if inbound == 0 and support == 0 and defect == 0 and release == 0:
        if same:
            await conn.execute("DELETE FROM sequence_days WHERE id = $1", same["id"])
            return {"clientUid": uid, "serverId": same["id"]}
        return {"clientUid": uid, "serverId": 0}
    if same:
        await conn.execute(
            "UPDATE sequence_days SET inbound = $1, support_qty = $2, defect = $3, release_qty = $4, note = $5, "
            "client_uid = $6, updated_at = $7, updated_by = $8 WHERE id = $9",
            inbound, support, defect, release, note, uid, now_ms(), user["id"], same["id"],
        )
        return {"clientUid": uid, "serverId": same["id"]}
    row = await conn.fetchrow(
        "INSERT INTO sequence_days (workspace_id, client_uid, place_id, product_id, work_date, "
        "inbound, support_qty, defect, release_qty, note, updated_at, updated_by) "
        "VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12) RETURNING id",
        user["workspace_id"], uid, place["id"], prod["id"], date.fromisoformat(work_date),
        inbound, support, defect, release, note, now_ms(), user["id"],
    )
    return {"clientUid": uid, "serverId": row["id"]}


# 폰이 보내는 칸 이름 → (DB 칸, 값 바꾸는 법)
_EDIT_COLUMNS = {
    "materials": {
        "name": ("name", str), "unit": ("unit", str), "packUnit": ("pack_unit", str),
        "unitPrice": ("unit_price", float), "safetyStock": ("safety_stock", float),
        "leadTimeDays": ("lead_time_days", int), "note": ("note", str),
        "isActive": ("is_active", bool), "barcode": ("barcode", str),
    },
    "products": {
        "name": ("name", str), "sellPrice": ("sell_price", float), "isActive": ("is_active", bool),
        "barcode": ("barcode", str), "safetyStock": ("safety_stock", int),
        "madeMaterialId": ("made_material_id", int), "madeFrom": ("made_from", str),
    },
    "finished_goods": {
        "name": ("name", str), "sellPrice": ("sell_price", float),
        "isActive": ("is_active", bool), "barcode": ("barcode", str),
    },
}
_EDIT_TABLES = {"material": ("materials", "자재"), "product": ("products", "단품"), "finished": ("finished_goods", "완제품")}


async def _apply_master_edits(conn, wid: int, edits: dict[str, Any], maps) -> list[str]:
    """폰에서 고친 항목의 고친 칸만 바꾼다. 다른 폰이 고친 칸은 그대로 둔다. 반영하지 못한 것은 문구로 돌려준다."""
    notices: list[str] = []
    kept = maps["keptNumbers"] = await _renumber_masters(conn, wid, edits.get("renumbers") or [], notices)
    skipped: set[tuple[str, int]] = set()
    moved: list[str] = []

    async def find(target: str, code_no) -> int | None:
        code_no = int(code_no or 0)
        return await conn.fetchval(
            f"SELECT id FROM {_EDIT_TABLES[target][0]} WHERE workspace_id = $1 AND code_no = $2",
            wid, kept.get((target, code_no), code_no),
        )

    for target, key, ids, codes in (
        ("material", "materials", "materials", "materialCodes"),
        ("product", "products", "products", "productCodes"),
        ("finished", "finished", "finished", None),
    ):
        table, label = _EDIT_TABLES[target]
        rows = edits.get(key) or []
        for item in rows:
            code_no = int(item.get("codeNo") or 0)
            if code_no <= 0:
                continue
            if item.get("new"):
                used = {int(x.get("codeNo") or 0) for x in rows}
                row_id, number, twin = await _place_new_item(conn, wid, table, item, used)
                if number != code_no:
                    kept[(target, code_no)] = number
                    if number < 0:
                        skipped.add((target, code_no))
                        notices.append(f"{label} 번호가 1000번까지 차서 NO.{code_no}을(를) 저장하지 못했습니다")
                        continue
                    moved.append(f"{label} NO.{code_no} → NO.{number}" + (" (이름이 같은 항목이 이미 있습니다)" if twin else ""))
            else:
                row_id = await find(target, code_no)
            if row_id is None and not item.get("new"):
                skipped.add((target, code_no))
                notices.append(f"{label} NO.{code_no}은(는) 다른 폰에서 지웠거나 번호를 바꿔서 저장하지 않았습니다")
                continue
            values = dict(item)
            if "madeMaterialNo" in item:
                made = int(item.get("madeMaterialNo") or 0)
                made_id = await find("material", made) if made else 0
                since = str(item.get("madeFrom") or "")
                values.pop("madeFrom", None)
                if made_id is None or (made and not valid_date(since)):
                    notices.append(f"단품 NO.{code_no}과(와) 연결할 자재가 없어 연결은 저장하지 않았습니다")
                else:
                    values["madeMaterialId"] = made_id
                    values["madeFrom"] = since if made else ""
            elif "madeFrom" in item and not valid_date(str(item.get("madeFrom") or "")):
                values.pop("madeFrom", None)
            pairs = []
            for name, (column, cast) in _EDIT_COLUMNS[table].items():
                if name in values:
                    raw = values[name]
                    pairs.append((column, cast(raw) if raw is not None else cast()))
            pairs.append(("updated_at", now_ms()))
            if item.get("new") and item.get("uid"):
                pairs.append(("client_uid", str(item["uid"])))
            if row_id is None:
                if not any(c == "name" for c, _ in pairs):
                    continue
                columns = ", ".join(c for c, _ in pairs)
                marks = ", ".join(f"${i + 3}" for i in range(len(pairs)))
                row_id = await conn.fetchval(
                    f"INSERT INTO {table} (workspace_id, code_no, {columns}) VALUES ($1, $2, {marks}) RETURNING id",
                    wid, kept.get((target, code_no), code_no), *[v for _, v in pairs],
                )
            else:
                sets = ", ".join(f"{c} = ${i + 2}" for i, (c, _) in enumerate(pairs))
                await conn.execute(f"UPDATE {table} SET {sets} WHERE id = $1", row_id, *[v for _, v in pairs])
            if _id(item):
                maps[ids][_id(item)] = row_id
            if codes:
                maps[codes][kept.get((target, code_no), code_no)] = row_id

    for key, target, table, owner, part, part_target in (
        ("bom", "product", "product_bom", "product_id", "material_id", "material"),
        ("composition", "finished", "finished_composition", "finished_good_id", "product_id", "product"),
        ("support", "finished", "finished_support", "finished_good_id", "product_id", "product"),
    ):
        for item in edits.get(key) or []:
            code_no = int(item.get("codeNo") or 0)
            if (target, code_no) in skipped:
                continue
            owner_id = await find(target, code_no)
            if owner_id is None:
                continue
            await conn.execute(f"DELETE FROM {table} WHERE workspace_id = $1 AND {owner} = $2", wid, owner_id)
            for line in item.get("lines") or []:
                part_id = await find(part_target, line.get("codeNo"))
                if part_id is None:
                    label = "자재" if key == "bom" else "단품"
                    notices.append(f"{label} NO.{line.get('codeNo')}은(는) 서버에 없어 구성에서 뺐습니다")
                    continue
                columns = ["workspace_id", owner, part, "sort_order"]
                values_ = [wid, owner_id, part_id, int(line.get("sortOrder") or 0)]
                if key == "bom":
                    columns.append("us_qty")
                    values_.append(float(line.get("usQty") or 0))
                else:
                    columns.append("qty")
                    values_.append(max(1, int(line.get("qty") or 1)))
                if key == "composition":
                    columns.append("place_id")
                    values_.append(
                        await conn.fetchval(
                            "SELECT id FROM sequence_places WHERE workspace_id = $1 AND name = $2",
                            wid, str(line.get("placeName") or "").strip(),
                        ) or 0
                    )
                marks = ", ".join(f"${i + 1}" for i in range(len(columns)))
                await conn.execute(
                    f"INSERT INTO {table} ({', '.join(columns)}) VALUES ({marks}) ON CONFLICT DO NOTHING", *values_
                )

    for key, target, table, owner in (
        ("productPlans", "product", "product_plans", "product_id"),
        ("monthlyPlans", "finished", "monthly_plans", "finished_good_id"),
    ):
        for item in edits.get(key) or []:
            code_no = int(item.get("codeNo") or 0)
            ym = str(item.get("yearMonth") or "")
            if (target, code_no) in skipped or not valid_ym(ym):
                continue
            owner_id = await find(target, code_no)
            if owner_id is None:
                continue
            await conn.execute(
                f"INSERT INTO {table} (workspace_id, {owner}, year_month, qty) VALUES ($1,$2,$3,$4) "
                f"ON CONFLICT (workspace_id, {owner}, year_month) DO UPDATE SET qty = EXCLUDED.qty",
                wid, owner_id, ym, int(item.get("qty") or 0),
            )
    if moved:
        # 폰은 첫 문구만 보여 준다. 바뀐 번호는 모두 알아야 하므로 한 문구로 묶어 앞에 둔다.
        notices.insert(0, "다른 폰에서 먼저 쓴 번호라 새 번호로 저장했습니다: " + ", ".join(moved))
    return notices


async def _place_new_item(conn, wid: int, table: str, item, used: set[int]) -> tuple[int | None, int, bool]:
    """
    새 항목이 쓸 번호를 정한다. 다른 폰이 먼저 쓴 번호면 덮어쓰지 않고 빈 번호를 준다.
    (이미 있는 줄의 id나 None, 번호, 먼저 쓴 항목과 이름이 같은지). 빈 번호가 없으면 번호는 -1이다.
    """
    want = int(item.get("codeNo") or 0)
    uid = str(item.get("uid") or "")
    name = str(item.get("name") or "").strip()
    taken = await conn.fetchrow(
        f"SELECT id, name, client_uid FROM {table} WHERE workspace_id = $1 AND code_no = $2", wid, want
    )
    twin = taken is not None and taken["name"].strip() == name
    if uid:
        # 응답을 못 받아 다시 보낸 것이면 이미 들어와 있다.
        mine = await conn.fetchrow(f"SELECT id, code_no FROM {table} WHERE workspace_id = $1 AND client_uid = $2", wid, uid)
        if mine is not None:
            if taken is None:
                await conn.execute(f"UPDATE {table} SET code_no = $2 WHERE id = $1", mine["id"], want)
                return mine["id"], want, False
            return mine["id"], mine["code_no"], twin and taken["id"] != mine["id"]
    elif twin and not taken["client_uid"]:
        # 1.1.58은 표시를 보내지 않는다. 이름까지 같으면 다시 보낸 것으로 본다.
        return taken["id"], want, False
    if taken is None:
        return None, want, False
    # 이 폰이 함께 보낸 번호는 피한다. 되도록 맨 뒤 번호를 주고, 1000번까지 찼으면 앞의 빈 번호를 준다.
    number = await conn.fetchval(
        f"SELECT n FROM generate_series(1, 1000) n WHERE NOT (n = ANY($2::int[])) "
        f"AND NOT EXISTS (SELECT 1 FROM {table} t WHERE t.workspace_id = $1 AND t.code_no = n) "
        f"ORDER BY n <= (SELECT MAX(code_no) FROM {table} WHERE workspace_id = $1), n LIMIT 1",
        wid, list(used),
    )
    return None, number or -1, twin


def _kept_number(maps, target: str, item: dict[str, Any]) -> dict[str, Any]:
    """번호를 못 바꾸거나 새 번호를 받은 항목의 입력이 그 번호를 쓰는 다른 항목에 붙지 않게, 서버의 번호로 고친다."""
    number = maps.get("keptNumbers", {}).get((target, int(item.get("codeNo") or 0)))
    if not number:
        return item
    if number < 0:  # 저장하지 못한 항목이다. 폰의 id로도 다른 항목을 찾지 않게 한다.
        return {**item, "codeNo": 0, "materialId": 0, "productId": 0, "finishedGoodId": 0}
    return {**item, "codeNo": number}


async def _renumber_masters(conn, wid: int, renumbers, notices: list[str]) -> dict[tuple[str, int], int]:
    """
    자재·단품·완제품 번호를 바꾼다. 서로 번호를 맞바꿀 수 있어 모두 빈 번호로 옮긴 뒤 새 번호를 준다.
    바꾸지 못한 항목은 (종류, 폰이 쓰는 번호) → 서버에 남은 번호로 돌려준다.
    """
    kept: dict[tuple[str, int], int] = {}
    moving = []
    for item in renumbers:
        target = str(item.get("target") or "")
        old, new = int(item.get("from") or 0), int(item.get("to") or 0)
        if target not in _EDIT_TABLES or old <= 0 or new <= 0 or old == new:
            continue
        table = _EDIT_TABLES[target][0]
        # 응답을 못 받아 다시 보낸 것이면 이미 바뀌어 있다. 맞바꾼 번호가 도로 뒤집히지 않게 한다.
        if await conn.fetchval(
            f"SELECT 1 FROM {table} WHERE workspace_id = $1 AND id = $2 AND code_no = $3", wid, _id(item), new
        ):
            continue
        row_id = await conn.fetchval(f"SELECT id FROM {table} WHERE workspace_id = $1 AND code_no = $2", wid, old)
        if row_id is None:
            continue  # 없는 항목이면 뒤에서 알린다.
        await conn.execute(f"UPDATE {table} SET code_no = $2 WHERE id = $1", row_id, -row_id)
        moving.append((target, table, row_id, old, new))
    failed = []
    for target, table, row_id, old, new in moving:
        taken = await conn.fetchval(f"SELECT 1 FROM {table} WHERE workspace_id = $1 AND code_no = $2", wid, new)
        if taken:
            failed.append((target, table, row_id, old, new))
            continue
        await conn.execute(f"UPDATE {table} SET code_no = $2 WHERE id = $1", row_id, new)
    for target, table, row_id, old, new in failed:
        label = _EDIT_TABLES[target][1]
        back = await conn.fetchval(
            f"SELECT n FROM (SELECT $2::int AS n, 0 AS rank UNION ALL SELECT g, g FROM generate_series(1, 1000) g) c "
            f"WHERE NOT EXISTS (SELECT 1 FROM {table} t WHERE t.workspace_id = $1 AND t.code_no = c.n) ORDER BY rank LIMIT 1",
            wid, old,
        )
        await conn.execute(f"UPDATE {table} SET code_no = $2 WHERE id = $1", row_id, back)
        kept[(target, new)] = back
        notices.append(f"{label} NO.{new}은(는) 다른 폰에서 먼저 써서 번호를 바꾸지 않았습니다")
    return kept


async def _accept_opening_edit(conn, user, item) -> dict[str, Any]:
    """폰에서 고친 시작재고 하나. target은 material(자재), product(단품 사내), place(서열장)."""
    uid = str(item.get("clientUid") or "").strip()
    if not uid:
        return {"clientUid": uid, "code": "VALIDATION", "message": "clientUid가 필요합니다"}
    wid = user["workspace_id"]
    target = str(item.get("target") or "")
    ym = str(item.get("yearMonth") or "")
    if target not in ("material", "product", "place") or not valid_ym(ym):
        return {"clientUid": uid, "code": "VALIDATION", "message": "시작재고를 확인하세요"}
    if await is_closed(conn, wid, ym):
        return {"clientUid": uid, "code": "VALIDATION", "message": "마감된 달의 시작재고는 바꾸지 않습니다"}
    qty = float(item.get("qty") or 0)
    code_no = int(item.get("codeNo") or 0)
    table = "materials" if target == "material" else "products"
    owner = await conn.fetchval(f"SELECT id FROM {table} WHERE workspace_id = $1 AND code_no = $2", wid, code_no)
    if owner is None:
        return {"clientUid": uid, "code": "NOT_FOUND", "message": "자재가 없습니다" if target == "material" else "단품이 없습니다"}
    if target == "material":
        row_id = await conn.fetchval(
            "INSERT INTO opening_stocks (workspace_id, material_id, year_month, qty) VALUES ($1,$2,$3,$4) "
            "ON CONFLICT (workspace_id, material_id, year_month) DO UPDATE SET qty = EXCLUDED.qty RETURNING id",
            wid, owner, ym, qty,
        )
        return {"clientUid": uid, "serverId": row_id}
    if target == "product":
        row_id = await conn.fetchval(
            "INSERT INTO product_openings (workspace_id, product_id, year_month, qty) VALUES ($1,$2,$3,$4) "
            "ON CONFLICT (workspace_id, product_id, year_month) DO UPDATE SET qty = EXCLUDED.qty RETURNING id",
            wid, owner, ym, int(qty),
        )
        return {"clientUid": uid, "serverId": row_id}
    place_id = await conn.fetchval(
        "SELECT id FROM sequence_places WHERE workspace_id = $1 AND name = $2", wid, str(item.get("placeName") or "").strip()
    )
    if place_id is None:
        return {"clientUid": uid, "code": "NOT_FOUND", "message": "서열장이 없습니다"}
    if int(qty) == 0:
        await conn.execute(
            "DELETE FROM sequence_place_openings "
            "WHERE workspace_id = $1 AND place_id = $2 AND product_id = $3 AND year_month = $4",
            wid, place_id, owner, ym,
        )
        return {"clientUid": uid, "serverId": 0}
    row_id = await conn.fetchval(
        "INSERT INTO sequence_place_openings (workspace_id, place_id, product_id, year_month, qty) VALUES ($1,$2,$3,$4,$5) "
        "ON CONFLICT (workspace_id, place_id, product_id, year_month) DO UPDATE SET qty = EXCLUDED.qty RETURNING id",
        wid, place_id, owner, ym, int(qty),
    )
    return {"clientUid": uid, "serverId": row_id}


async def _accept_place_limit(conn, user, item) -> dict[str, Any]:
    """서열장 한 곳, 단품 하나의 리미트. qty가 없으면 정한 값을 지워 단품 안전재고를 따르게 한다."""
    uid = str(item.get("clientUid") or "").strip()
    if not uid:
        return {"clientUid": uid, "code": "VALIDATION", "message": "clientUid가 필요합니다"}
    if not can_edit_masters(user):
        return reject_record(uid, "서열장 리미트는 관리자 암호를 넣은 뒤 고칠 수 있습니다")
    wid = user["workspace_id"]
    place_id = await conn.fetchval(
        "SELECT id FROM sequence_places WHERE workspace_id = $1 AND name = $2",
        wid,
        str(item.get("placeName") or "").strip(),
    )
    if place_id is None:
        return {"clientUid": uid, "code": "NOT_FOUND", "message": "서열장이 없습니다"}
    pid = await conn.fetchval(
        "SELECT id FROM products WHERE workspace_id = $1 AND code_no = $2", wid, int(item.get("codeNo") or 0)
    )
    if pid is None:
        return {"clientUid": uid, "code": "NOT_FOUND", "message": "단품이 없습니다"}
    if item.get("qty") is None:
        await conn.execute(
            "DELETE FROM sequence_place_limits WHERE workspace_id = $1 AND place_id = $2 AND product_id = $3",
            wid,
            place_id,
            pid,
        )
        return {"clientUid": uid, "serverId": 0}
    return {"clientUid": uid, "serverId": await _save_place_limit(conn, wid, place_id, pid, item["qty"])}


async def _save_place_limit(conn, wid, place_id, pid, qty) -> int:
    return await conn.fetchval(
        "INSERT INTO sequence_place_limits (workspace_id, place_id, product_id, qty) VALUES ($1,$2,$3,$4) "
        "ON CONFLICT (workspace_id, place_id, product_id) DO UPDATE SET qty = EXCLUDED.qty RETURNING id",
        wid,
        place_id,
        pid,
        max(0, int(qty or 0)),
    )


async def _insert_place_limits(conn, wid, items, prod_map, place_map):
    for item in items:
        pid = prod_map.get(_id(item, "productId"))
        place_id = place_map.get(_id(item, "placeId"))
        if pid and place_id:
            await _save_place_limit(conn, wid, place_id, pid, item.get("qty"))


async def _migrate_legacy_sequence_once(conn):
    """예전 서열 자료는 한 번만 옮긴다. 켤 때마다 옮기면, 그 뒤에 지운 실적과 시작재고가 되살아난다."""
    await conn.execute("CREATE TABLE IF NOT EXISTS server_flags (name TEXT PRIMARY KEY, done_at BIGINT NOT NULL)")
    if await conn.fetchval("SELECT 1 FROM server_flags WHERE name = 'legacy_sequence'"):
        return
    # 서열장이 이미 있으면 이 표시가 없던 때의 서버가 옮겨 둔 것이다.
    if not await conn.fetchval("SELECT 1 FROM sequence_places LIMIT 1"):
        await _migrate_legacy_sequence(conn)
    await conn.execute(
        "INSERT INTO server_flags (name, done_at) VALUES ('legacy_sequence', $1) ON CONFLICT (name) DO NOTHING", now_ms()
    )


async def _migrate_legacy_sequence(conn):
    await conn.execute(
        """
        INSERT INTO sequence_places (workspace_id, name, sort_order, is_active)
        SELECT src.workspace_id, '서열', 0, TRUE
        FROM (
            SELECT workspace_id FROM sequence_shipments
            UNION
            SELECT workspace_id FROM sequence_scraps
            UNION
            SELECT workspace_id FROM product_openings WHERE sequence_qty <> 0
        ) src
        WHERE NOT EXISTS (
            SELECT 1 FROM sequence_places p WHERE p.workspace_id = src.workspace_id
        )
        ON CONFLICT (workspace_id, name) DO NOTHING
        """
    )
    await conn.execute(
        """
        INSERT INTO sequence_days (
            workspace_id, client_uid, place_id, product_id, work_date,
            inbound, support_qty, defect, note, updated_at, updated_by
        )
        SELECT sh.workspace_id, NULL, p.id, sh.product_id, sh.work_date,
            sh.qty, 0, COALESCE(sc.qty, 0), COALESCE(sc.note, ''), sh.updated_at, sh.updated_by
        FROM sequence_shipments sh
        JOIN sequence_places p ON p.workspace_id = sh.workspace_id AND p.name = '서열'
        LEFT JOIN sequence_scraps sc
            ON sc.workspace_id = sh.workspace_id AND sc.product_id = sh.product_id AND sc.work_date = sh.work_date
        WHERE NOT EXISTS (
            SELECT 1 FROM sequence_days d
            WHERE d.workspace_id = sh.workspace_id AND d.place_id = p.id
              AND d.product_id = sh.product_id AND d.work_date = sh.work_date
        )
        """
    )
    await conn.execute(
        """
        INSERT INTO sequence_days (
            workspace_id, client_uid, place_id, product_id, work_date,
            inbound, support_qty, defect, note, updated_at, updated_by
        )
        SELECT sc.workspace_id, NULL, p.id, sc.product_id, sc.work_date,
            0, 0, sc.qty, sc.note, sc.updated_at, sc.updated_by
        FROM sequence_scraps sc
        JOIN sequence_places p ON p.workspace_id = sc.workspace_id AND p.name = '서열'
        WHERE NOT EXISTS (
            SELECT 1 FROM sequence_shipments sh
            WHERE sh.workspace_id = sc.workspace_id AND sh.product_id = sc.product_id AND sh.work_date = sc.work_date
        )
        AND NOT EXISTS (
            SELECT 1 FROM sequence_days d
            WHERE d.workspace_id = sc.workspace_id AND d.place_id = p.id
              AND d.product_id = sc.product_id AND d.work_date = sc.work_date
        )
        """
    )
    await conn.execute(
        """
        INSERT INTO sequence_place_openings (workspace_id, place_id, product_id, year_month, qty)
        SELECT o.workspace_id, p.id, o.product_id, o.year_month, o.sequence_qty
        FROM product_openings o
        JOIN sequence_places p ON p.workspace_id = o.workspace_id AND p.name = '서열'
        WHERE o.sequence_qty <> 0
        AND NOT EXISTS (
            SELECT 1 FROM sequence_place_openings x
            WHERE x.workspace_id = o.workspace_id AND x.place_id = p.id
              AND x.product_id = o.product_id AND x.year_month = o.year_month
        )
        """
    )


async def _replace_sequence_places(conn, wid, items, *, delete_missing: bool = True):
    names = []
    for index, item in enumerate(items):
        name = str(item.get("name") or "").strip()
        if not name or name in names:
            continue
        names.append(name)
        await conn.execute(
            "INSERT INTO sequence_places (workspace_id, name, sort_order, is_active) "
            "VALUES ($1,$2,$3,$4) "
            "ON CONFLICT (workspace_id, name) DO UPDATE SET sort_order = EXCLUDED.sort_order, is_active = EXCLUDED.is_active",
            wid,
            name,
            int(item.get("sortOrder") or index),
            bool(item.get("isActive", True)),
        )
    if not delete_missing:
        return
    if not names:
        return
    missing = await conn.fetch(
        "SELECT name FROM sequence_places WHERE workspace_id = $1 AND NOT (name = ANY($2::text[]))", wid, names
    )
    for row in missing:
        await _delete_unused_place(conn, wid, row["name"])


async def _delete_unused_place(conn, wid, name: str):
    """마감하면 안 쓰는 서열장에도 수량 0인 시작재고가 생긴다. 0은 쓰는 것으로 보지 않는다."""
    place_id = await conn.fetchval(
        "SELECT p.id FROM sequence_places p WHERE p.workspace_id = $1 AND p.name = $2 "
        "AND NOT EXISTS (SELECT 1 FROM sequence_days d WHERE d.place_id = p.id) "
        "AND NOT EXISTS (SELECT 1 FROM sequence_place_openings o WHERE o.place_id = p.id AND o.qty <> 0)",
        wid,
        name,
    )
    if place_id is None:
        return
    await conn.execute("DELETE FROM sequence_place_openings WHERE place_id = $1", place_id)
    await conn.execute("DELETE FROM sequence_places WHERE id = $1", place_id)


async def _apply_place_edits(conn, wid, edits):
    """이름 변경·삭제를 폰에서 한 순서대로 반영한다. 이름만 새로 올리면 실적이 옛 이름에 남는다."""
    for edit in edits:
        old = str(edit.get("from") or "").strip()
        new = str(edit.get("to") or "").strip()
        if not old or old == new:
            continue
        if not new:
            await _delete_unused_place(conn, wid, old)
            continue
        taken = await conn.fetchval(
            "SELECT 1 FROM sequence_places WHERE workspace_id = $1 AND name = $2", wid, new
        )
        if not taken:
            await conn.execute(
                "UPDATE sequence_places SET name = $3 WHERE workspace_id = $1 AND name = $2", wid, old, new
            )


async def _replace_sequence_place_openings(conn, wid, items, prod_codes):
    kept = []
    for item in items:
        name = str(item.get("placeName") or "").strip()
        ym = str(item.get("yearMonth") or "")
        code_no = int(item.get("codeNo") or 0)
        pid = prod_codes.get(code_no) if code_no else None
        if pid is None:
            raw = int(item.get("productId") or 0)
            if raw:
                row = await conn.fetchrow(
                    "SELECT id FROM products WHERE id = $1 AND workspace_id = $2", raw, wid
                )
                pid = row["id"] if row else None
        if not name or not valid_ym(ym) or not pid:
            continue
        place = await conn.fetchrow(
            "SELECT id FROM sequence_places WHERE workspace_id = $1 AND name = $2", wid, name
        )
        if place is None:
            continue
        await conn.execute(
            "INSERT INTO sequence_place_openings (workspace_id, place_id, product_id, year_month, qty) "
            "VALUES ($1,$2,$3,$4,$5) "
            "ON CONFLICT (workspace_id, place_id, product_id, year_month) DO UPDATE SET qty = EXCLUDED.qty",
            wid, place["id"], pid, ym, int(item.get("qty") or 0),
        )
        kept.append((place["id"], pid, ym))
    rows = await conn.fetch(
        "SELECT id, place_id, product_id, year_month FROM sequence_place_openings WHERE workspace_id = $1",
        wid,
    )
    for row in rows:
        key = (row["place_id"], row["product_id"], row["year_month"])
        if key not in kept:
            await conn.execute("DELETE FROM sequence_place_openings WHERE id = $1", row["id"])


async def _insert_sequence_places(conn, wid, items):
    mapping = {}
    for index, item in enumerate(items):
        name = str(item.get("name") or "").strip()
        if not name:
            continue
        row = await conn.fetchrow(
            "INSERT INTO sequence_places (workspace_id, name, sort_order, is_active) "
            "VALUES ($1,$2,$3,$4) "
            "ON CONFLICT (workspace_id, name) DO UPDATE SET sort_order = EXCLUDED.sort_order, "
            "is_active = EXCLUDED.is_active RETURNING id",
            wid,
            name,
            int(item.get("sortOrder") or index),
            bool(item.get("isActive", True)),
        )
        old = _id(item)
        if old:
            mapping[old] = row["id"]
        mapping[name] = row["id"]
    return mapping


async def _insert_sequence_days(conn, wid, user, items, prod_map, place_map):
    for item in items:
        pid = prod_map.get(_id(item, "productId"))
        place_id = place_map.get(_id(item, "placeId"))
        work_date = str(item.get("workDate") or "")
        inbound = int(item.get("inbound") or 0)
        support = int(item.get("support") or 0)
        defect = int(item.get("defect") or 0)
        release = int(item.get("release") or 0)
        if not pid or not place_id or not valid_date(work_date):
            continue
        if inbound <= 0 and support <= 0 and defect <= 0 and release <= 0:
            continue
        await conn.execute(
            "INSERT INTO sequence_days (workspace_id, client_uid, place_id, product_id, work_date, "
            "inbound, support_qty, defect, release_qty, note, updated_at, updated_by) "
            "VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12) "
            "ON CONFLICT (workspace_id, place_id, product_id, work_date) DO UPDATE SET "
            "inbound = EXCLUDED.inbound, support_qty = EXCLUDED.support_qty, defect = EXCLUDED.defect, "
            "release_qty = EXCLUDED.release_qty, note = EXCLUDED.note, updated_at = EXCLUDED.updated_at",
            wid, f"import-{uuid.uuid4()}", place_id, pid, date.fromisoformat(work_date),
            max(0, inbound), max(0, support), max(0, defect), max(0, release), str(item.get("note") or ""),
            now_ms(), user["id"],
        )


async def _insert_sequence_place_openings(conn, wid, items, prod_map, place_map):
    for item in items:
        pid = prod_map.get(_id(item, "productId"))
        place_id = place_map.get(_id(item, "placeId"))
        ym = str(item.get("yearMonth") or "")
        if not pid or not place_id or not valid_ym(ym):
            continue
        await conn.execute(
            "INSERT INTO sequence_place_openings (workspace_id, place_id, product_id, year_month, qty) "
            "VALUES ($1,$2,$3,$4,$5) "
            "ON CONFLICT (workspace_id, place_id, product_id, year_month) DO UPDATE SET qty = EXCLUDED.qty",
            wid, place_id, pid, ym, int(item.get("qty") or 0),
        )


async def _accept_product_day_qty(conn, user, item, table: str, note=None) -> dict[str, Any]:
    uid = str(item.get("clientUid") or "").strip()
    if not uid:
        return {"clientUid": uid, "code": "VALIDATION", "message": "clientUid가 필요합니다"}
    existing = await conn.fetchrow(
        f"SELECT id FROM {table} WHERE workspace_id = $1 AND client_uid = $2",
        user["workspace_id"],
        uid,
    )
    if existing:
        return {"clientUid": uid, "serverId": existing["id"]}
    work_date = str(item.get("workDate") or "")
    if not valid_date(work_date):
        return {"clientUid": uid, "code": "VALIDATION", "message": "날짜를 확인하세요"}
    if await is_closed(conn, user["workspace_id"], work_date[:7]):
        return {"clientUid": uid, "code": "MONTH_CLOSED", "message": "마감된 달입니다"}
    if not record_flags(user)["canRecordSequence"]:
        return reject_record(uid, "출고 서열 권한이 없습니다")
    pid = int(item.get("productId") or 0)
    prod = None
    code_no = int(item.get("codeNo") or item.get("productCodeNo") or 0)
    if code_no > 0:
        prod = await conn.fetchrow(
            "SELECT id FROM products WHERE workspace_id = $1 AND code_no = $2",
            user["workspace_id"],
            code_no,
        )
    if prod is None and pid > 0:
        prod = await conn.fetchrow(
            "SELECT id FROM products WHERE id = $1 AND workspace_id = $2",
            pid,
            user["workspace_id"],
        )
    if prod is None:
        return {"clientUid": uid, "code": "NOT_FOUND", "message": "단품이 없습니다"}
    pid = prod["id"]
    qty = int(item.get("qty") or 0)
    same_day = await conn.fetchrow(
        f"SELECT id FROM {table} WHERE workspace_id = $1 AND product_id = $2 AND work_date = $3",
        user["workspace_id"],
        pid,
        date.fromisoformat(work_date),
    )
    if qty <= 0:
        if same_day:
            await conn.execute(f"DELETE FROM {table} WHERE id = $1", same_day["id"])
            return {"clientUid": uid, "serverId": same_day["id"]}
        return {"clientUid": uid, "serverId": 0}
    if same_day:
        if note is None:
            await conn.execute(
                f"UPDATE {table} SET qty = $1, client_uid = $2, updated_at = $3, updated_by = $4 WHERE id = $5",
                qty,
                uid,
                now_ms(),
                user["id"],
                same_day["id"],
            )
        else:
            await conn.execute(
                f"UPDATE {table} SET qty = $1, note = $2, client_uid = $3, updated_at = $4, updated_by = $5 WHERE id = $6",
                qty,
                note,
                uid,
                now_ms(),
                user["id"],
                same_day["id"],
            )
        return {"clientUid": uid, "serverId": same_day["id"]}
    if note is None:
        row = await conn.fetchrow(
            f"INSERT INTO {table} "
            "(workspace_id, client_uid, product_id, work_date, qty, updated_at, updated_by) "
            "VALUES ($1,$2,$3,$4,$5,$6,$7) "
            "ON CONFLICT (workspace_id, product_id, work_date) DO UPDATE SET "
            "qty = EXCLUDED.qty, client_uid = EXCLUDED.client_uid, "
            "updated_at = EXCLUDED.updated_at, updated_by = EXCLUDED.updated_by RETURNING id",
            user["workspace_id"],
            uid,
            pid,
            date.fromisoformat(work_date),
            qty,
            now_ms(),
            user["id"],
        )
    else:
        row = await conn.fetchrow(
            f"INSERT INTO {table} "
            "(workspace_id, client_uid, product_id, work_date, qty, note, updated_at, updated_by) "
            "VALUES ($1,$2,$3,$4,$5,$6,$7,$8) "
            "ON CONFLICT (workspace_id, product_id, work_date) DO UPDATE SET "
            "qty = EXCLUDED.qty, note = EXCLUDED.note, client_uid = EXCLUDED.client_uid, "
            "updated_at = EXCLUDED.updated_at, updated_by = EXCLUDED.updated_by RETURNING id",
            user["workspace_id"],
            uid,
            pid,
            date.fromisoformat(work_date),
            qty,
            note,
            now_ms(),
            user["id"],
        )
    return {"clientUid": uid, "serverId": row["id"]}


async def _upsert_masters(conn, wid: int, body: dict[str, Any]) -> dict[str, dict[int, int]]:
    # Phone ids and codeNo share the 1..1000 range, so they must never share one dict.
    mat_map: dict[int, int] = {}
    mat_codes: dict[int, int] = {}
    for item in body.get("materials") or []:
        code_no = int(item.get("codeNo") or 0)
        if code_no <= 0:
            continue
        row = await conn.fetchrow(
            "INSERT INTO materials "
            "(workspace_id, code_no, name, unit, pack_unit, unit_price, safety_stock, lead_time_days, note, is_active, updated_at, barcode) "
            "VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12) "
            "ON CONFLICT (workspace_id, code_no) DO UPDATE SET "
            "name = EXCLUDED.name, unit = EXCLUDED.unit, pack_unit = EXCLUDED.pack_unit, "
            "unit_price = EXCLUDED.unit_price, safety_stock = EXCLUDED.safety_stock, "
            "lead_time_days = EXCLUDED.lead_time_days, note = EXCLUDED.note, "
            "is_active = EXCLUDED.is_active, updated_at = EXCLUDED.updated_at, barcode = EXCLUDED.barcode "
            "RETURNING id",
            wid,
            code_no,
            str(item.get("name") or ""),
            str(item.get("unit") or ""),
            str(item.get("packUnit") or ""),
            float(item.get("unitPrice") or 0),
            float(item.get("safetyStock") or 0),
            int(item.get("leadTimeDays") or 0),
            str(item.get("note") or ""),
            bool(item.get("isActive", True)),
            int(item.get("updatedAt") or now_ms()),
            str(item.get("barcode") or ""),
        )
        old = _id(item)
        if old:
            mat_map[old] = row["id"]
        mat_codes[code_no] = row["id"]
    prod_map: dict[int, int] = {}
    prod_codes: dict[int, int] = {}
    for item in body.get("products") or []:
        code_no = int(item.get("codeNo") or 0)
        if code_no <= 0:
            continue
        safety = int(item["safetyStock"]) if item.get("safetyStock") is not None else None
        made_material, made_from = _made_link(item, mat_map)
        row = await conn.fetchrow(
            "INSERT INTO products (workspace_id, code_no, name, sell_price, is_active, updated_at, barcode, safety_stock, "
            "made_material_id, made_from) "
            "VALUES ($1,$2,$3,$4,$5,$6,$7,COALESCE($8::int, 0),COALESCE($9::bigint, 0),COALESCE($10::text, '')) "
            "ON CONFLICT (workspace_id, code_no) DO UPDATE SET "
            "name = EXCLUDED.name, sell_price = EXCLUDED.sell_price, "
            "is_active = EXCLUDED.is_active, "
            "updated_at = GREATEST(products.updated_at, EXCLUDED.updated_at), barcode = EXCLUDED.barcode, "
            "safety_stock = COALESCE($8::int, products.safety_stock), "
            # 연결을 아직 못 받은 폰이 예전 값으로 지우지 않게, 직접 고쳤거나 더 새 자료일 때만 바꾼다.
            "made_material_id = CASE WHEN $11 OR EXCLUDED.updated_at >= products.updated_at "
            "THEN COALESCE($9::bigint, products.made_material_id) ELSE products.made_material_id END, "
            "made_from = CASE WHEN $11 OR EXCLUDED.updated_at >= products.updated_at "
            "THEN COALESCE($10::text, products.made_from) ELSE products.made_from END RETURNING id",
            wid,
            code_no,
            str(item.get("name") or ""),
            float(item.get("sellPrice") or 0),
            bool(item.get("isActive", True)),
            int(item.get("updatedAt") or now_ms()),
            str(item.get("barcode") or ""),
            safety,
            made_material,
            made_from,
            bool(item.get("madeLinkEdited")),
        )
        old = _id(item)
        if old:
            prod_map[old] = row["id"]
        prod_codes[code_no] = row["id"]
    fin_map: dict[int, int] = {}
    for item in body.get("finished") or []:
        code_no = int(item.get("codeNo") or 0)
        if code_no <= 0:
            continue
        sent_barcode = "barcode" in item
        row = await conn.fetchrow(
            "INSERT INTO finished_goods (workspace_id, code_no, name, sell_price, is_active, updated_at, barcode) "
            "VALUES ($1,$2,$3,$4,$5,$6,$7) "
            "ON CONFLICT (workspace_id, code_no) DO UPDATE SET "
            "name = EXCLUDED.name, sell_price = EXCLUDED.sell_price, "
            "is_active = EXCLUDED.is_active, updated_at = EXCLUDED.updated_at, "
            "barcode = CASE WHEN $8 THEN EXCLUDED.barcode ELSE finished_goods.barcode END RETURNING id",
            wid,
            code_no,
            str(item.get("name") or ""),
            float(item.get("sellPrice") or 0),
            bool(item.get("isActive", True)),
            int(item.get("updatedAt") or now_ms()),
            str(item.get("barcode") or ""),
            sent_barcode,
        )
        old = _id(item)
        if old:
            fin_map[old] = row["id"]
    if body.get("bom") is not None:
        await _insert_bom(conn, wid, body.get("bom") or [], prod_map, mat_map)
    await _apply_place_edits(conn, wid, body.get("sequencePlaceEdits") or [])
    if "sequencePlaces" in body:
        place_items = body.get("sequencePlaces") or []
        # 맞추기의 추가 전송(sequencePlacesMerge)은 없는 이름만 넣고 지우지 않는다.
        await _replace_sequence_places(
            conn, wid, place_items, delete_missing=not body.get("sequencePlacesMerge")
        )
    if body.get("composition") is not None:
        await _insert_composition(conn, wid, body.get("composition") or [], fin_map, prod_map)
    if body.get("finishedSupport") is not None:
        await _insert_support(conn, wid, body.get("finishedSupport") or [], fin_map, prod_map)
    await _insert_openings(conn, wid, body.get("openings") or [], mat_map)
    await _insert_product_plans(conn, wid, body.get("productPlans") or [], prod_map)
    await _insert_monthly_plans(conn, wid, body.get("monthlyPlans") or [], fin_map)
    await _insert_product_openings(conn, wid, body.get("productOpenings") or [], prod_map)
    if "sequencePlaceOpenings" in body:
        await _replace_sequence_place_openings(conn, wid, body.get("sequencePlaceOpenings") or [], prod_codes)
    return {
        "materials": mat_map,
        "products": prod_map,
        "finished": fin_map,
        "materialCodes": mat_codes,
        "productCodes": prod_codes,
    }


def _id(item, key="id") -> int | None:
    raw = item.get(key)
    if raw in (None, "", 0, "0"):
        return None
    return int(raw)


def _made_link(item, mat_map) -> tuple[int | None, str | None]:
    """단품을 생산하면 들어갈 자재. 예전 앱은 이 값을 모르고 보내므로, 없으면 (None, None)으로 서버 값을 지킨다."""
    if "madeMaterialId" not in item:
        return None, None
    old = _id(item, "madeMaterialId")
    if old is None:
        return 0, ""
    mid = mat_map.get(old)
    since = str(item.get("madeFrom") or "")
    if mid is None or not valid_date(since):
        return None, None
    return mid, since


async def _insert_materials(conn, wid, items):
    mapping = {}
    for item in items:
        old = _id(item)
        row = await conn.fetchrow(
            "INSERT INTO materials "
            "(workspace_id, code_no, name, unit, pack_unit, unit_price, safety_stock, lead_time_days, note, is_active, updated_at, barcode) "
            "VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12) RETURNING id",
            wid,
            int(item.get("codeNo") or 0),
            str(item.get("name") or ""),
            str(item.get("unit") or ""),
            str(item.get("packUnit") or ""),
            float(item.get("unitPrice") or 0),
            float(item.get("safetyStock") or 0),
            int(item.get("leadTimeDays") or 0),
            str(item.get("note") or ""),
            bool(item.get("isActive", True)),
            int(item.get("updatedAt") or now_ms()),
            str(item.get("barcode") or ""),
        )
        if old:
            mapping[old] = row["id"]
    return mapping


async def _insert_products(conn, wid, items, mat_map):
    mapping = {}
    for item in items:
        old = _id(item)
        made_material, made_from = _made_link(item, mat_map)
        row = await conn.fetchrow(
            "INSERT INTO products (workspace_id, code_no, name, sell_price, is_active, updated_at, barcode, safety_stock, "
            "made_material_id, made_from) "
            "VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10) RETURNING id",
            wid,
            int(item.get("codeNo") or 0),
            str(item.get("name") or ""),
            float(item.get("sellPrice") or 0),
            bool(item.get("isActive", True)),
            int(item.get("updatedAt") or now_ms()),
            str(item.get("barcode") or ""),
            int(item.get("safetyStock") or 0),
            made_material or 0,
            made_from or "",
        )
        if old:
            mapping[old] = row["id"]
    return mapping


async def _insert_finished(conn, wid, items):
    mapping = {}
    for item in items:
        old = _id(item)
        row = await conn.fetchrow(
            "INSERT INTO finished_goods (workspace_id, code_no, name, sell_price, is_active, updated_at, barcode) "
            "VALUES ($1,$2,$3,$4,$5,$6,$7) RETURNING id",
            wid,
            int(item.get("codeNo") or 0),
            str(item.get("name") or ""),
            float(item.get("sellPrice") or 0),
            bool(item.get("isActive", True)),
            int(item.get("updatedAt") or now_ms()),
            str(item.get("barcode") or ""),
        )
        if old:
            mapping[old] = row["id"]
    return mapping


async def _insert_openings(conn, wid, items, mat_map):
    for item in items:
        mid = mat_map.get(_id(item, "materialId"))
        if not mid:
            continue
        await conn.execute(
            "INSERT INTO opening_stocks (workspace_id, material_id, year_month, qty) VALUES ($1,$2,$3,$4) "
            "ON CONFLICT (workspace_id, material_id, year_month) DO UPDATE SET qty = EXCLUDED.qty",
            wid,
            mid,
            str(item.get("yearMonth") or ""),
            float(item.get("qty") or 0),
        )


async def _insert_movements(conn, wid, user, items, mat_map):
    for item in items:
        mid = mat_map.get(_id(item, "materialId"))
        occurred = str(item.get("occurredOn") or "")
        if not mid or not valid_date(occurred):
            continue
        typ = str(item.get("type") or "INBOUND")
        qty = float(item.get("qty") or 0)
        unit_price = float(item.get("unitPrice") or 0)
        created_at = int(item.get("createdAt") or now_ms())
        uid = str(item.get("clientUid") or "").strip() or (
            f"import-{created_at}-{mid}-{typ}-{qty}-{occurred}"
        )
        await conn.execute(
            "INSERT INTO stock_movements "
            "(workspace_id, client_uid, material_id, type, qty, unit_price, occurred_on, note, created_at, created_by, created_by_name) "
            "VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11) "
            "ON CONFLICT (workspace_id, client_uid) DO NOTHING",
            wid,
            uid,
            mid,
            typ,
            qty,
            unit_price,
            date.fromisoformat(occurred),
            str(item.get("note") or ""),
            created_at,
            user["id"],
            str(item.get("createdBy") or user["name"]),
        )


async def _insert_bom(conn, wid, items, prod_map, mat_map):
    await conn.execute("DELETE FROM product_bom WHERE workspace_id = $1", wid)
    for item in items:
        pid = prod_map.get(_id(item, "productId"))
        mid = mat_map.get(_id(item, "materialId"))
        if not pid or not mid:
            continue
        await conn.execute(
            "INSERT INTO product_bom (workspace_id, product_id, material_id, us_qty, sort_order) "
            "VALUES ($1,$2,$3,$4,$5) ON CONFLICT (product_id, material_id) DO UPDATE SET us_qty = EXCLUDED.us_qty, sort_order = EXCLUDED.sort_order",
            wid,
            pid,
            mid,
            float(item.get("usQty") or 0),
            int(item.get("sortOrder") or 0),
        )


async def _insert_production(conn, wid, user, items, prod_map):
    for item in items:
        pid = prod_map.get(_id(item, "productId"))
        work_date = str(item.get("workDate") or "")
        if not pid or not valid_date(work_date):
            continue
        qty = int(item.get("qty") or 0)
        if qty <= 0:
            continue
        uid = str(item.get("clientUid") or f"import-{uuid.uuid4()}")
        await conn.execute(
            "INSERT INTO daily_production (workspace_id, client_uid, product_id, work_date, qty, updated_at, updated_by) "
            "VALUES ($1,$2,$3,$4,$5,$6,$7) "
            "ON CONFLICT (workspace_id, product_id, work_date) DO UPDATE SET qty = EXCLUDED.qty, client_uid = EXCLUDED.client_uid, updated_at = EXCLUDED.updated_at",
            wid,
            uid,
            pid,
            date.fromisoformat(work_date),
            qty,
            now_ms(),
            user["id"],
        )


async def _insert_product_plans(conn, wid, items, prod_map):
    for item in items:
        pid = prod_map.get(_id(item, "productId"))
        ym = str(item.get("yearMonth") or "")
        if not pid or not valid_ym(ym):
            continue
        await conn.execute(
            "INSERT INTO product_plans (workspace_id, product_id, year_month, qty) VALUES ($1,$2,$3,$4) "
            "ON CONFLICT (workspace_id, product_id, year_month) DO UPDATE SET qty = EXCLUDED.qty",
            wid,
            pid,
            ym,
            int(item.get("qty") or 0),
        )


async def _insert_composition(conn, wid, items, fin_map, prod_map, place_map=None):
    # Older apps omit qty; keep the stored quantity instead of resetting it to 1.
    place_map = place_map or {}
    previous = {
        (r["finished_good_id"], r["product_id"]): int(r["qty"] or 1)
        for r in await conn.fetch(
            "SELECT finished_good_id, product_id, qty FROM finished_composition WHERE workspace_id = $1", wid
        )
    }
    await conn.execute("DELETE FROM finished_composition WHERE workspace_id = $1", wid)
    for item in items:
        fid = fin_map.get(_id(item, "finishedGoodId"))
        pid = prod_map.get(_id(item, "productId"))
        if not fid or not pid:
            continue
        raw_qty = item.get("qty")
        qty = max(1, int(raw_qty)) if raw_qty is not None else previous.get((fid, pid), 1)
        place_id = 0
        place_name = str(item.get("placeName") or "").strip()
        if place_name:
            place = await conn.fetchrow(
                "SELECT id FROM sequence_places WHERE workspace_id = $1 AND name = $2",
                wid,
                place_name,
            )
            if place:
                place_id = place["id"]
        if not place_id:
            place_id = place_map.get(_id(item, "placeId")) or 0
        await conn.execute(
            "INSERT INTO finished_composition (workspace_id, finished_good_id, product_id, sort_order, qty, place_id) "
            "VALUES ($1,$2,$3,$4,$5,$6) ON CONFLICT (finished_good_id, product_id) "
            "DO UPDATE SET sort_order = EXCLUDED.sort_order, qty = EXCLUDED.qty, place_id = EXCLUDED.place_id",
            wid,
            fid,
            pid,
            int(item.get("sortOrder") or 0),
            qty,
            place_id,
        )


async def _insert_product_openings(conn, wid, items, prod_map):
    for item in items:
        pid = prod_map.get(_id(item, "productId"))
        ym = str(item.get("yearMonth") or "")
        if not pid or not valid_ym(ym):
            continue
        seq = item.get("sequenceQty")
        qty = int(item.get("qty") or 0)
        if seq is None:
            await conn.execute(
                "INSERT INTO product_openings (workspace_id, product_id, year_month, qty) VALUES ($1,$2,$3,$4) "
                "ON CONFLICT (workspace_id, product_id, year_month) DO UPDATE SET qty = EXCLUDED.qty",
                wid,
                pid,
                ym,
                qty,
            )
        else:
            await conn.execute(
                "INSERT INTO product_openings (workspace_id, product_id, year_month, qty, sequence_qty) "
                "VALUES ($1,$2,$3,$4,$5) "
                "ON CONFLICT (workspace_id, product_id, year_month) "
                "DO UPDATE SET qty = EXCLUDED.qty, sequence_qty = EXCLUDED.sequence_qty",
                wid,
                pid,
                ym,
                qty,
                int(seq or 0),
            )


async def _insert_finished_production(conn, wid, user, items, fin_map):
    for item in items:
        fid = fin_map.get(_id(item, "finishedGoodId"))
        work_date = str(item.get("workDate") or "")
        qty = int(item.get("qty") or 0)
        if not fid or not valid_date(work_date) or qty <= 0:
            continue
        await conn.execute(
            "INSERT INTO finished_production (workspace_id, client_uid, finished_good_id, work_date, qty, updated_at, updated_by) "
            "VALUES ($1,$2,$3,$4,$5,$6,$7) "
            "ON CONFLICT (workspace_id, finished_good_id, work_date) DO UPDATE SET qty = EXCLUDED.qty, updated_at = EXCLUDED.updated_at",
            wid,
            f"import-{uuid.uuid4()}",
            fid,
            date.fromisoformat(work_date),
            qty,
            now_ms(),
            user["id"],
        )


async def _insert_monthly_plans(conn, wid, items, fin_map):
    for item in items:
        fid = fin_map.get(_id(item, "finishedGoodId"))
        ym = str(item.get("yearMonth") or "")
        if not fid or not valid_ym(ym):
            continue
        await conn.execute(
            "INSERT INTO monthly_plans (workspace_id, finished_good_id, year_month, qty) VALUES ($1,$2,$3,$4) "
            "ON CONFLICT (workspace_id, finished_good_id, year_month) DO UPDATE SET qty = EXCLUDED.qty",
            wid,
            fid,
            ym,
            int(item.get("qty") or 0),
        )


async def _insert_support(conn, wid, items, fin_map, prod_map):
    await conn.execute("DELETE FROM finished_support WHERE workspace_id = $1", wid)
    for item in items:
        fid = fin_map.get(_id(item, "finishedGoodId"))
        pid = prod_map.get(_id(item, "productId"))
        if not fid or not pid:
            continue
        qty = max(1, int(item.get("qty") or 1))
        await conn.execute(
            "INSERT INTO finished_support (workspace_id, finished_good_id, product_id, sort_order, qty) "
            "VALUES ($1,$2,$3,$4,$5) ON CONFLICT (finished_good_id, product_id) "
            "DO UPDATE SET sort_order = EXCLUDED.sort_order, qty = EXCLUDED.qty",
            wid,
            fid,
            pid,
            int(item.get("sortOrder") or 0),
            qty,
        )


async def _insert_sequence_shipments(conn, wid, user, items, prod_map):
    for item in items:
        pid = prod_map.get(_id(item, "productId"))
        work_date = str(item.get("workDate") or "")
        qty = int(item.get("qty") or 0)
        if not pid or not valid_date(work_date) or qty <= 0:
            continue
        await conn.execute(
            "INSERT INTO sequence_shipments (workspace_id, client_uid, product_id, work_date, qty, updated_at, updated_by) "
            "VALUES ($1,$2,$3,$4,$5,$6,$7) "
            "ON CONFLICT (workspace_id, product_id, work_date) DO UPDATE SET qty = EXCLUDED.qty, updated_at = EXCLUDED.updated_at",
            wid,
            f"import-{uuid.uuid4()}",
            pid,
            date.fromisoformat(work_date),
            qty,
            now_ms(),
            user["id"],
        )


async def _insert_sequence_scraps(conn, wid, user, items, prod_map):
    for item in items:
        pid = prod_map.get(_id(item, "productId"))
        work_date = str(item.get("workDate") or "")
        qty = int(item.get("qty") or 0)
        if not pid or not valid_date(work_date) or qty <= 0:
            continue
        await conn.execute(
            "INSERT INTO sequence_scraps (workspace_id, client_uid, product_id, work_date, qty, note, updated_at, updated_by) "
            "VALUES ($1,$2,$3,$4,$5,$6,$7,$8) "
            "ON CONFLICT (workspace_id, product_id, work_date) "
            "DO UPDATE SET qty = EXCLUDED.qty, note = EXCLUDED.note, updated_at = EXCLUDED.updated_at",
            wid,
            f"import-{uuid.uuid4()}",
            pid,
            date.fromisoformat(work_date),
            qty,
            str(item.get("note") or ""),
            now_ms(),
            user["id"],
        )


async def _insert_closes(conn, wid, user, items):
    for item in items:
        ym = str(item.get("yearMonth") or "")
        if not valid_ym(ym):
            continue
        await conn.execute(
            "INSERT INTO month_closes (workspace_id, year_month, closed_at, closed_by, closed_by_name) "
            "VALUES ($1,$2,$3,$4,$5) ON CONFLICT (workspace_id, year_month) DO NOTHING",
            wid,
            ym,
            int(item.get("closedAt") or now_ms()),
            user["id"],
            str(item.get("closedBy") or user["name"]),
        )
