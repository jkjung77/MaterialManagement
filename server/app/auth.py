import os
import time
from typing import Any

import bcrypt
import jwt

JWT_SECRET = os.environ["JWT_SECRET"]
ACCESS_SECONDS = 86400
REFRESH_SECONDS = 86400 * 30


def hash_password(plain: str) -> str:
    return bcrypt.hashpw(plain.encode("utf-8"), bcrypt.gensalt()).decode("ascii")


def verify_password(plain: str, hashed: str) -> bool:
    try:
        return bcrypt.checkpw(plain.encode("utf-8"), hashed.encode("ascii"))
    except ValueError:
        return False


def now_ms() -> int:
    return int(time.time() * 1000)


def record_flags(user: dict[str, Any]) -> dict[str, bool]:
    """담당자 저장 권한. 예전 서버의 can_record만 있으면 다섯 화면이 그 값을 따른다."""
    manager = user.get("role") == "MANAGER"
    fallback = bool(user.get("can_record", True))

    def one(column: str) -> bool:
        if manager:
            return True
        if column in user and user[column] is not None:
            return bool(user[column])
        return fallback

    inbound = one("can_record_inbound")
    material_out = one("can_record_material_out")
    production = one("can_record_production")
    sequence = one("can_record_sequence")
    finished = one("can_record_finished")
    return {
        "canRecord": manager or inbound or material_out or production or sequence or finished,
        "canRecordInbound": inbound,
        "canRecordMaterialOut": material_out,
        "canRecordProduction": production,
        "canRecordSequence": sequence,
        "canRecordFinished": finished,
    }


def issue_tokens(user: dict[str, Any], workspace: dict[str, Any]) -> dict[str, Any]:
    now = int(time.time())
    base = {
        "sub": str(user["id"]),
        "wid": workspace["id"],
        "wcode": workspace["code"],
        "role": user["role"],
        "name": user["name"],
        "tv": workspace["token_version"],
        "uv": int(user.get("auth_version") or 0),
    }
    access = jwt.encode({**base, "typ": "access", "iat": now, "exp": now + ACCESS_SECONDS}, JWT_SECRET, algorithm="HS256")
    refresh = jwt.encode({**base, "typ": "refresh", "iat": now, "exp": now + REFRESH_SECONDS}, JWT_SECRET, algorithm="HS256")
    return {
        "accessToken": access,
        "expiresIn": ACCESS_SECONDS,
        "refreshToken": refresh,
        "workspace": {"id": workspace["id"], "code": workspace["code"]},
        "user": {
            "id": user["id"],
            "name": user["name"],
            "role": user["role"],
            "canEditMasters": user["role"] == "MANAGER" or bool(user.get("can_edit_masters")),
            **record_flags(user),
        },
        "managerPasswordSet": bool(workspace.get("manager_password_hash")),
    }


def decode_token(token: str, expect_typ: str) -> dict[str, Any]:
    payload = jwt.decode(token, JWT_SECRET, algorithms=["HS256"])
    if payload.get("typ") != expect_typ:
        raise jwt.InvalidTokenError("wrong token type")
    return payload
