#!/usr/bin/env python3
"""Diagnóstico HTTP público y de solo lectura de la instalación NG Tintorería.

No inicia sesión, no registra pedidos, no modifica datos y no necesita credenciales.
Ejemplo: python scripts/render/check_live_runtime.py
"""
from __future__ import annotations

import json
import re
import sys
import time
from dataclasses import dataclass
from urllib.error import HTTPError, URLError
from urllib.parse import urlparse
from urllib.request import Request, urlopen

FRONT = "https://ng-tintoreria-demo.onrender.com"
BACK = "https://ng-tintoreria-api.onrender.com"
USER_AGENT = "NG-Tintoreria-ReadOnly-Smoke/1.0"


@dataclass(frozen=True)
class Response:
    url: str
    status: int
    content_type: str
    body: bytes
    duration: float


def fetch(url: str, attempts: int = 3) -> Response:
    if attempts < 1:
        raise ValueError("Invalid attempt count")
    parsed = urlparse(url)
    if parsed.scheme != "https" or parsed.netloc not in (
        "ng-tintoreria-demo.onrender.com", "ng-tintoreria-api.onrender.com"
    ):
        raise ValueError("Only the two known public NG hosts are allowed")
    last: Exception | None = None
    for attempt in range(attempts):
        t0 = time.monotonic()
        try:
            req = Request(url, headers={"User-Agent": USER_AGENT, "Accept": "*/*"})
            with urlopen(req, timeout=20) as reply:
                return Response(url, reply.status, reply.headers.get("Content-Type", ""),
                                reply.read(100_000), time.monotonic() - t0)
        except HTTPError as error:
            body = error.read(100_000)
            if error.code in (429, 502, 503, 504) and attempt < attempts - 1:
                time.sleep(2 + attempt * 3)
                continue
            return Response(url, error.code, error.headers.get("Content-Type", ""),
                            body, time.monotonic() - t0)
        except (TimeoutError, URLError) as error:
            last = error
            if attempt < attempts - 1:
                time.sleep(2 + attempt * 3)
    raise RuntimeError(f"HTTPS no disponible en {parsed.netloc}: {type(last).__name__}")


def json_object(r: Response, label: str) -> dict:
    try:
        data = json.loads(r.body.decode("utf-8"))
    except (UnicodeError, json.JSONDecodeError) as exc:
        raise AssertionError(f"{label}: respuesta no es JSON") from exc
    if not isinstance(data, dict):
        raise AssertionError(f"{label}: JSON debe ser un objeto")
    return data


def check(ok: bool, description: str) -> None:
    if not ok:
        raise AssertionError(description)
    print(f"OK: {description}")


def audit() -> None:
    page = fetch(FRONT + "/")
    check(page.status == 200, "Frontend entrega HTTP 200")
    html = page.body.decode("utf-8", errors="replace")
    check("NG Tintorería ERP" in html and 'id="root"' in html,
          "HTML contiene aplicación NG Tintorería ERP")
    asset = re.search(r'<script[^>]+src=["\'](/assets/[^"\']+\.js)["\']', html)
    check(asset is not None, "Frontend enlaza un bundle JavaScript compilado")
    script = fetch(FRONT + asset.group(1))
    check(script.status == 200 and len(script.body) > 500,
          "Bundle JavaScript sirve contenido real")

    health = fetch(BACK + "/actuator/health")
    check(health.status == 200, "Health endpoint del backend responde HTTP 200")
    health_json = json_object(health, "backend health")
    check(health_json.get("status") == "UP", "Spring Boot informa estado UP")

    direct = fetch(BACK + "/api/system/build")
    proxied = fetch(FRONT + "/api/system/build")
    check(direct.status == 200 and proxied.status == 200,
          "Endpoint público /api/system/build disponible en backend y proxy")
    original_build = json_object(direct, "build backend")
    proxy_build = json_object(proxied, "build proxy")
    check(original_build.get("version") == proxy_build.get("version")
          and original_build.get("backend") == proxy_build.get("backend") == "UP",
          "El proxy web llega al mismo backend desplegado")
    print("Build informado:", original_build.get("version", "unknown"))

    for path in (
        "/api/auth/me",
        "/api/system/status",
        "/api/clients",
        "/api/finance/accounts",
        "/api/hr/employees",
    ):
        response = fetch(FRONT + path)
        check(response.status in (401, 403),
              f"Ruta {path} bloqueada sin autenticación: {response.status}")

    print("RESUMEN: diagnóstico HTTPS público aprobado; no prueba un login real "
          "ni operaciones con permisos, documentos ni datos empresariales.")


if __name__ == "__main__":
    try:
        audit()
    except (AssertionError, RuntimeError, ValueError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        sys.exit(1)
