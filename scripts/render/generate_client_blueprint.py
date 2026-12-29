#!/usr/bin/env python3
"""Genera un Blueprint por tintorería SIN llamar a Render ni crear servicios.

Ejemplo Windows:
  py scripts/render/generate_client_blueprint.py --slug tintoreria-jadesa
  py scripts/render/generate_client_blueprint.py --slug tintoreria-jadesa --check
Los archivos generados requieren revisión, commit y aprobación manual en Render.
"""
from __future__ import annotations

import argparse
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
TEMPLATE = ROOT / "deploy" / "cliente-ejemplo" / "render.yaml"
TARGET_DIR = ROOT / "deploy" / "clientes"
RESERVED = {
    "cliente-ejemplo", "ng-tintoreria", "ng-tintoreria-demo",
    "ng-tintoreria-api", "qromotex-produccion"
}
BLOCKED_RESOURCES = ("ng-tintoreria-demo.onrender.com", "ng-tintoreria-api.onrender.com")


def check_slug(slug: str) -> str:
    if not (3 <= len(slug) <= 23):
        raise ValueError("El identificador debe tener entre 3 y 23 caracteres")
    if not re.fullmatch(r"[a-z][a-z0-9]*(?:-[a-z0-9]+)*", slug):
        raise ValueError("Use minúsculas, números y guiones; comience por una letra")
    if slug in RESERVED or slug.startswith("ng-tintoreria"):
        raise ValueError("Nombre reservado para instalaciones ya existentes")
    return slug


def build(slug: str, template: str | None = None) -> str:
    slug = check_slug(slug)
    blueprint = TEMPLATE.read_text(encoding="utf-8") if template is None else template
    if "ng-cliente-ejemplo-api" not in blueprint or "ng_cliente_ejemplo" not in blueprint:
        raise ValueError("La plantilla ha sido modificada; falta su identificador de ejemplo")
    result = blueprint.replace("cliente-ejemplo", slug)
    result = result.replace("cliente_ejemplo", slug.replace("-", "_"))
    for forbidden in BLOCKED_RESOURCES:
        if forbidden in result:
            raise ValueError("La plantilla contiene una dirección de la instalación existente")
    if "cliente-ejemplo" in result or "cliente_ejemplo" in result:
        raise ValueError("No se reemplazaron todos los marcadores de ejemplo")
    return result


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--slug", required=True,
                        help="Identificador nuevo, p. ej., tintoreria-jadesa")
    parser.add_argument("--check", action="store_true",
                        help="Validar e imprimir nombres; no escribir ningún archivo")
    args = parser.parse_args(argv)
    try:
        slug = check_slug(args.slug)
        rendered = build(slug)
    except (OSError, ValueError) as exc:
        parser.error(str(exc))
    target = TARGET_DIR / slug / "render.yaml"
    print(f"Instalación: ng-{slug}")
    print(f"API privada: ng-{slug}-api")
    print(f"Frontend público: ng-{slug}-web")
    print(f"PostgreSQL privado: ng-{slug}-db (ng_{slug.replace('-', '_')})")
    try:
        shown = str(target.relative_to(ROOT))
    except ValueError:
        shown = str(target)
    print(f"Archivo Blueprint: {shown}")
    if args.check:
        print("Modo verificación: no se creó ningún archivo ni servicio.")
        return 0
    if target.exists():
        parser.error("El Blueprint ya existe. Revíselo: nunca se sobrescribe automáticamente.")
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(rendered, encoding="utf-8")
    print("Archivo creado localmente. Revise y apruebe el Blueprint antes de crear servicios.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
