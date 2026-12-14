"""Prueba del flujo visual de traspasos y arqueos con datos ficticios; no usa Render ni SUNAT."""
import json
import os
import unittest
from urllib.parse import urlparse
from playwright.sync_api import sync_playwright, expect

BASE=os.environ.get("ERP_QA_BASE_URL","http://127.0.0.1:5174")
CAJA="11111111-1111-4111-8111-111111111111"
BANCO="22222222-2222-4222-8222-222222222222"

class Fake:
    def __init__(self):
        self.wallets=[
          {"id":CAJA,"code":"CAJA-QA","name":"Caja de pruebas","wallet_type":"CASH",
           "active":True,"balance":100,"currency":"PEN"},
          {"id":BANCO,"code":"BCO-QA","name":"Banco de pruebas","wallet_type":"BANK",
           "active":True,"balance":0,"currency":"PEN"}
        ]
        self.transfers=[]
        self.counts=[]
        self.calls=[]
    def respond(self,method,path,body):
        if path=="/api/auth/me":return {
          "displayName":"Operador QA", "roles":["FINANCE"],"mustChangePassword":False,
          "authorities":["TREASURY_READ","TREASURY_WRITE","TREASURY_TRANSFER",
                         "TREASURY_CASH_COUNT","FINANCE_POST"]
        }
        if path=="/api/company/branding":return {"tradeName":"Empresa ficticia QA","hasLogo":False}
        if path=="/api/system/status":return {"backend":"UP","database":"UP","version":"QA"}
        if path=="/api/finance/accounts":return []
        if path=="/api/finance/wallets":return self.wallets
        if path=="/api/finance/movements":return []
        if path=="/api/finance/treasury/transfers":
            if method=="POST":
                assert body["originWalletId"]==CAJA
                assert body["destinationWalletId"]==BANCO
                assert body["amount"]==30
                assert body["requestKey"]
                self.wallets[0]["balance"]-=30
                self.wallets[1]["balance"]+=30
                doc={"id":"33333333-3333-4333-8333-333333333333",
                    "transfer_number":"TRF-QA-001","transfer_date":body["date"],
                    "origin_code":"CAJA-QA","origin_name":"Caja de pruebas",
                    "destination_code":"BCO-QA","destination_name":"Banco de pruebas",
                    "amount":30,"entry_id":"44444444-4444-4444-8444-444444444444",
                    "created_by":"qa"}
                self.transfers.append(doc)
                return doc
            return self.transfers
        if path=="/api/finance/treasury/cash-counts":
            if method=="POST":
                assert body["walletId"]==CAJA
                assert body["countedAmount"]==68
                assert body["notes"]=="Diferencia QA por revisar"
                assert body["requestKey"]
                doc={"id":"55555555-5555-4555-8555-555555555555",
                    "count_number":"ARQ-QA-001","count_date":body["date"],
                    "wallet_id":CAJA,"wallet_code":"CAJA-QA","wallet_name":"Caja de pruebas",
                    "expected_amount":70,"counted_amount":68,"difference":-2,
                    "notes":body["notes"],"counted_by":"qa"}
                self.counts.append(doc)
                return doc
            return self.counts
        if path.startswith("/api/copilot/"):return []
        raise AssertionError("API no contemplada: "+method+" "+path)
    def route(self,route):
        req=route.request
        url=urlparse(req.url)
        if url.path.startswith("/api/"):
            body=req.post_data_json if req.post_data else None
            self.calls.append((req.method,url.path,body))
            try: result=self.respond(req.method,url.path,body)
            except Exception as exc:
                route.fulfill(status=500,content_type="application/json",
                              body=json.dumps({"message":str(exc)}))
                return
            route.fulfill(status=200,content_type="application/json",body=json.dumps(result))
        elif url.netloc!=urlparse(BASE).netloc:route.abort()
        else:route.continue_()

class TreasuryBrowser(unittest.TestCase):
    def test_transfer_and_cash_count_are_independent(self):
        fake=Fake()
        with sync_playwright() as p:
            kwargs={"headless":True,"args":["--no-sandbox"]}
            executable=os.getenv("ERP_QA_CHROMIUM")
            if executable:kwargs["executable_path"]=executable
            browser=p.chromium.launch(**kwargs)
            ctx=browser.new_context(viewport={"width":1380,"height":940},locale="es-PE")
            ctx.route("**/*",fake.route)
            ctx.add_init_script("localStorage.setItem('ngerp_token','TOKEN-FICTICIO-QA')")
            page=ctx.new_page()
            errors=[]
            page.on("pageerror",lambda e:errors.append(str(e)))
            page.goto(BASE)
            expect(page.get_by_role("heading",name="Cajas y bancos")).to_be_visible()
            page.get_by_role("tab",name="Traspasos internos").click()
            page.get_by_label("Desde caja/banco *").select_option(CAJA)
            page.get_by_label("Hacia caja/banco *").select_option(BANCO)
            page.get_by_label("Monto (S/) *").fill("30")
            page.get_by_label("Concepto *").fill("Traspaso ficticio QA")
            page.get_by_role("button",name="Confirmar traspaso interno").click()
            expect(page.get_by_text("TRF-QA-001")).to_be_visible()
            self.assertEqual(fake.wallets[0]["balance"],70)
            self.assertEqual(fake.wallets[1]["balance"],30)

            page.get_by_role("tab",name="Arqueos de caja").click()
            page.get_by_label("Caja física *").select_option(CAJA)
            page.get_by_label("Efectivo contado (S/) *").fill("68")
            page.get_by_label("Observaciones",exact=False).fill("Diferencia QA por revisar")
            page.get_by_role("button",name="Registrar arqueo").click()
            expect(page.get_by_text("ARQ-QA-001")).to_be_visible()
            self.assertEqual(fake.wallets[0]["balance"],70,"El arqueo no ajusta el saldo")
            self.assertEqual(len(fake.transfers),1)
            self.assertEqual(len(fake.counts),1)
            self.assertFalse(errors,errors)
            self.assertFalse(any("sunat" in path.lower() for _,path,_ in fake.calls))
            ctx.close();browser.close()

if __name__=="__main__":unittest.main(verbosity=2)
