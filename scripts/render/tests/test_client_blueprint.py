"""Comprobaciones estáticas de aislamiento para Blueprints Render por tintorería.

Instalar PyYAML para validar estructura: python -m pip install PyYAML==6.0.2
Ejecutar: python -m unittest discover -s scripts/render/tests -p 'test_*.py'
"""
from __future__ import annotations

import importlib.util
import pathlib
import tempfile
import unittest

import yaml

ROOT = pathlib.Path(__file__).resolve().parents[3]
GEN_PATH = ROOT / "scripts/render/generate_client_blueprint.py"
spec = importlib.util.spec_from_file_location("client_generator", GEN_PATH)
assert spec and spec.loader
mod = importlib.util.module_from_spec(spec)
spec.loader.exec_module(mod)


def env_map(service):
    return {entry["key"]: entry for entry in service["envVars"]}


def analyze(content: str, slug: str):
    blueprint = yaml.safe_load(content)
    assert isinstance(blueprint, dict)
    assert len(blueprint["services"]) == 2
    assert len(blueprint["databases"]) == 1
    service_map = {s["name"]: s for s in blueprint["services"]}
    assert len(service_map) == 2
    api = service_map[f"ng-{slug}-api"]
    web = service_map[f"ng-{slug}-web"]
    db = blueprint["databases"][0]
    assert api["type"] == "pserv"  # sin API pública
    assert web["type"] == "web"
    assert api["branch"] == web["branch"] == "cloud-full"
    assert api["autoDeployTrigger"] == web["autoDeployTrigger"] == "off"
    assert api["rootDir"] == "backend"
    assert api["dockerfilePath"] == "./Dockerfile.client"
    assert web["rootDir"] == "frontend"
    assert web["dockerfilePath"] == "./Dockerfile.client"
    assert web["healthCheckPath"] == "/__health"
    assert api["region"] == web["region"] == db["region"]
    assert db["postgresMajorVersion"] == "16"
    assert db["name"] == f"ng-{slug}-db"
    assert db["databaseName"] == f"ng_{slug.replace('-', '_')}"
    assert db["ipAllowList"] == []
    assert api["disk"]["mountPath"] == "/app/data/files"
    vars_api, vars_web = env_map(api), env_map(web)
    expected = {
        "DB_HOST": "host", "DB_PORT": "port", "DB_NAME": "database",
        "DB_USER": "user", "DB_PASSWORD": "password"
    }
    for name, property_ in expected.items():
        assert vars_api[name]["fromDatabase"] == {
            "name": f"ng-{slug}-db", "property": property_
        }, name
        assert "value" not in vars_api[name]
    assert vars_api["ERP_EXPECTED_DB_NAME"]["value"] == db["databaseName"]
    assert vars_api["ERP_JWT_SECRET"]["generateValue"] is True
    for key in ("ERP_BOOTSTRAP_ADMIN_EMAIL", "ERP_BOOTSTRAP_ADMIN_PASSWORD",
                "ERP_BOOTSTRAP_ADMIN_NAME", "ERP_PUBLIC_BASE_URL"):
        assert vars_api[key]["sync"] is False
        assert "value" not in vars_api[key]
    assert vars_api["SPRING_PROFILES_ACTIVE"]["value"] == "prod"
    assert vars_api["COPILOT_LLM_ENABLED"]["value"] == "false"
    assert vars_api["COPILOT_NOTIFY_ENABLED"]["value"] == "false"
    assert vars_api["COPILOT_NOTIFY_DRY_RUN"]["value"] == "true"
    assert vars_web["ERP_API_HOSTPORT"]["fromService"] == {
        "type": "pserv", "name": f"ng-{slug}-api", "property": "hostport"
    }
    assert "ng-tintoreria-api.onrender.com" not in content
    assert "ng-tintoreria-demo.onrender.com" not in content
    assert "CAMBIAR_PASSWORD" not in content
    return blueprint


class ClientBlueprintTests(unittest.TestCase):
    def test_template_is_an_isolated_installation(self):
        analyze(mod.TEMPLATE.read_text(encoding="utf-8"), "cliente-ejemplo")

    def test_generator_creates_distinct_private_resources_per_client(self):
        s1 = mod.build("tintoreria-jadesa")
        s2 = mod.build("lavanderia-norte")
        a = analyze(s1, "tintoreria-jadesa")
        b = analyze(s2, "lavanderia-norte")
        names1 = {x["name"] for x in a["services"] + a["databases"]}
        names2 = {x["name"] for x in b["services"] + b["databases"]}
        self.assertTrue(names1.isdisjoint(names2))
        self.assertNotIn("tintoreria-jadesa", s2)
        self.assertNotIn("lavanderia-norte", s1)

    def test_invalid_or_reserved_names_are_rejected(self):
        for slug in ["qromotex-produccion", "ng-tintoreria", "ng-tintoreria-demo",
                     "TINTORERIA", "../cliente", "a--b", "123-cliente", "a",
                     "a" * 25, "cliente con espacios"]:
            with self.subTest(slug=slug):
                with self.assertRaises(ValueError):
                    mod.check_slug(slug)

    def test_existing_blueprint_is_never_overwritten(self):
        original_target_dir = mod.TARGET_DIR
        with tempfile.TemporaryDirectory() as folder:
            mod.TARGET_DIR = pathlib.Path(folder)
            try:
                self.assertEqual(mod.main(["--slug", "clientepiloto", "--check"]), 0)
                self.assertFalse((mod.TARGET_DIR / "clientepiloto").exists())
                self.assertEqual(mod.main(["--slug", "clientepiloto"]), 0)
                file = mod.TARGET_DIR / "clientepiloto" / "render.yaml"
                self.assertTrue(file.exists())
                self.assertEqual(yaml.safe_load(file.read_text())["databases"][0]["name"],
                                 "ng-clientepiloto-db")
                with self.assertRaises(SystemExit):
                    mod.main(["--slug", "clientepiloto"])
            finally:
                mod.TARGET_DIR = original_target_dir

    def test_nginx_for_new_client_never_routes_to_previous_tintoreria(self):
        nginx = (ROOT / "frontend/nginx.client.conf").read_text(encoding="utf-8")
        dockerfile = (ROOT / "frontend/Dockerfile.client").read_text(encoding="utf-8")
        entrypoint = (ROOT / "backend/entrypoint.client.sh").read_text(encoding="utf-8")
        self.assertIn("proxy_pass http://${ERP_API_HOSTPORT}", nginx)
        self.assertIn('NGINX_ENVSUBST_FILTER="^(PORT|ERP_API_HOSTPORT)$"', dockerfile)
        self.assertIn("ERP_EXPECTED_DB_NAME", entrypoint)
        self.assertIn('"$DB_NAME" != "$ERP_EXPECTED_DB_NAME"', entrypoint)
        self.assertIn("SPRING_PROFILES_ACTIVE", entrypoint)
        self.assertIn("ERP_PUBLIC_BASE_URL", entrypoint)
        for text in (nginx, dockerfile, entrypoint):
            self.assertNotIn("ng-tintoreria-api.onrender.com", text)
            self.assertNotIn("ng-tintoreria-demo.onrender.com", text)


if __name__ == "__main__":
    unittest.main()
