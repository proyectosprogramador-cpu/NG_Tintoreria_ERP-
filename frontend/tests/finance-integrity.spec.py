"""Verifica reversiones y conciliación en navegador con API ficticia (sin Render)."""
import json
import os
import unittest
from urllib.parse import urlparse
from playwright.sync_api import expect, sync_playwright

BASE=os.environ.get('ERP_QA_BASE_URL','http://127.0.0.1:5174')
ENTRY='11111111-1111-4111-8111-111111111111'
REVERSE='22222222-2222-4222-8222-222222222222'
CASH='33333333-3333-4333-8333-333333333333'
REVENUE='44444444-4444-4444-8444-444444444444'

class FakeFinance:
    def __init__(self,permissions):
        self.permissions=permissions
        self.calls=[]
        self.reversed=False
        self.error=None
    def json(self,method,path,body):
        if path=='/api/auth/me':
            return {'displayName':'Analista QA','roles':['FINANCE'],'mustChangePassword':False,'authorities':self.permissions}
        if path=='/api/company/branding':
            return {'tradeName':'Tintorería · solo QA','hasLogo':False}
        if path=='/api/system/status':
            return {'backend':'UP','database':'UP','version':'QA simulado'}
        if path=='/api/finance/accounts':
            return [{'id':CASH,'code':'101QA','name':'Caja QA','kind':'ASSET','active':True},
                    {'id':REVENUE,'code':'701QA','name':'Ingreso QA','kind':'REVENUE','active':True}]
        if path=='/api/finance/periods':
            return [{'id':'55555555-5555-4555-8555-555555555555','fiscal_month':12,'fiscal_year':2026,'status':'OPEN','created_by':'qa'}]
        if path=='/api/finance/trial-balance':
            return [{'id':CASH,'code':'101QA','name':'Caja QA','kind':'ASSET','debit':100,'credit':100 if self.reversed else 0,'balance':0 if self.reversed else 100}]
        if path=='/api/finance/entries':
            rows=[{'id':ENTRY,'entry_number':'FIN-QA-001','entry_date':'2026-12-13','description':'Asiento QA manual',
                   'source_type':'MANUAL','created_by':'qa','total':100}]
            if self.reversed:
                rows.append({'id':REVERSE,'entry_number':'FIN-QA-002','entry_date':'2026-12-13',
                             'description':'Reversión por corrección QA','source_type':'REVERSAL',
                             'created_by':'qa','total':100})
            return rows
        if path==f'/api/finance/entries/{ENTRY}':
            return {'id':ENTRY,'entry_number':'FIN-QA-001','entry_date':'2026-12-13',
                    'description':'Asiento QA manual','source_type':'MANUAL',
                    'reversal':{'reversal_entry_id':REVERSE} if self.reversed else None,
                    'lines':[{'line_no':1,'account_id':CASH,'code':'101QA','name':'Caja QA','debit':100,'credit':0},
                             {'line_no':2,'account_id':REVENUE,'code':'701QA','name':'Ingresos QA','debit':0,'credit':100}]}
        if path==f'/api/finance/entries/{ENTRY}/reverse' and method=='POST':
            if self.reversed:raise AssertionError('Reversión duplicada')
            assert body['date']=='2026-12-13'
            assert len(body['reason'].strip())>=10
            self.reversed=True
            return {'originalEntryId':ENTRY,'reversalEntryId':REVERSE,
                    'entry':{'entry_number':'FIN-QA-002'}}
        if path=='/api/finance/reconciliation':
            return {'generatedAt':'2026-12-13T15:30:00-05:00','currency':'PEN',
                    'walletMismatches':1,'obligationMismatches':1,
                    'wallets':[{'id':CASH,'code':'CAJAQA','name':'Caja QA',
                                'ledger_account_code':'101QA','movement_balance':100,
                                'ledger_balance':103,'difference':-3,'balanced':False}],
                    'obligations':[{'side':'AR','control_account_id':'66666666-6666-4666-8666-666666666666',
                                   'ledger_account_code':'121QA','document_count':1,
                                   'outstanding':25,'ledger_balance':0,'difference':25,'balanced':False}],
                    'notes':['Diferencias pendientes de revisión por el responsable contable.']}
        raise AssertionError(method+' '+path)
    def route(self,route):
        req=route.request
        path=urlparse(req.url).path
        if not path.startswith('/api/'):
            if urlparse(req.url).netloc==urlparse(BASE).netloc:route.continue_()
            else:route.abort()
            return
        body=req.post_data_json if req.post_data else None
        self.calls.append((req.method,path,body))
        try:response=self.json(req.method,path,body)
        except Exception as exc:
            self.error=str(exc)
            route.fulfill(status=500,content_type='application/json',
                          body=json.dumps({'message':self.error}))
            return
        route.fulfill(status=200,content_type='application/json',body=json.dumps(response))

class FinanceIntegrityBrowser(unittest.TestCase):
    def browser(self,p,auth):
        cfg={'headless':True,'args':['--no-sandbox']}
        if os.getenv('ERP_QA_CHROMIUM'):
            cfg['executable_path']=os.environ['ERP_QA_CHROMIUM']
        browser=p.chromium.launch(**cfg)
        context=browser.new_context(viewport={'width':1440,'height':950},locale='es-PE')
        fake=FakeFinance(auth)
        context.route('**/*',fake.route)
        context.add_init_script("localStorage.setItem('ngerp_token','QA-FICTICIO')")
        page=context.new_page()
        problems=[]
        page.on('pageerror',lambda error:problems.append(str(error)))
        page.goto(BASE)
        expect(page.get_by_role('heading',name='Contabilidad')).to_be_visible()
        return browser,context,page,fake,problems

    def test_manual_reversal_and_diagnostic(self):
        rights=['FINANCE_READ','FINANCE_POST','FINANCE_REVERSE',
                'TREASURY_READ','RECEIVABLES_READ','PAYABLES_READ']
        with sync_playwright() as p:
            browser,ctx,page,fake,errors=self.browser(p,rights)
            page.get_by_role('tab',name='Reversiones').click()
            page.get_by_role('button',name='Revisar').click()
            expect(page.get_by_text('FIN-QA-001 · Asiento QA manual')).to_be_visible()
            page.get_by_label('Fecha de reversión',exact=False).fill('2026-12-13')
            page.get_by_label('Motivo obligatorio').fill('Corrección manual debidamente justificada')
            page.get_by_label('Confirmo que este asiento es manual',exact=False).check()
            page.get_by_role('button',name='Registrar reversión').click()
            expect(page.get_by_text('Reversión contabilizada:',exact=False)).to_be_visible()
            self.assertTrue(fake.reversed)
            expect(page.get_by_text('Este asiento ya se revirtió',exact=False)).to_be_visible()
            page.get_by_role('tab',name='Conciliación').click()
            expect(page.get_by_text('Cajas y bancos: movimientos frente al mayor')).to_be_visible()
            expect(page.get_by_text('Cuentas por cobrar y por pagar: saldos frente al mayor')).to_be_visible()
            self.assertEqual(len([x for x in fake.calls if '/reverse' in x[1]]),1)
            self.assertFalse(any('sunat' in path.lower() for _,path,_ in fake.calls))
            self.assertFalse(errors,errors)
            self.assertIsNone(fake.error)
            ctx.close();browser.close()

    def test_readonly_user_cannot_reverse_or_reconcile(self):
        with sync_playwright() as p:
            browser,ctx,page,fake,errors=self.browser(p,['FINANCE_READ'])
            expect(page.get_by_role('tab',name='Conciliación')).to_have_count(0)
            page.get_by_role('tab',name='Reversiones').click()
            page.get_by_role('button',name='Revisar').click()
            expect(page.get_by_text('Solo personal con permiso',exact=False)).to_be_visible()
            expect(page.get_by_role('button',name='Registrar reversión')).to_have_count(0)
            self.assertFalse(any('/reconciliation' in path or '/reverse' in path for _,path,_ in fake.calls))
            self.assertFalse(errors,errors)
            self.assertIsNone(fake.error)
            ctx.close();browser.close()

if __name__=='__main__':unittest.main(verbosity=2)
