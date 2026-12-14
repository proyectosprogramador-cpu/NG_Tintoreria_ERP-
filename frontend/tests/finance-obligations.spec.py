"""Browser smoke for CxC against fictitious API data; no real database or SUNAT."""
import json
import os
import unittest
from urllib.parse import urlparse
from playwright.sync_api import expect, sync_playwright

BASE=os.environ.get('ERP_QA_BASE_URL','http://127.0.0.1:5174')
CLIENT='11111111-1111-4111-8111-111111111111'
ACCOUNT='22222222-2222-4222-8222-222222222222'
WALLET='33333333-3333-4333-8333-333333333333'
OBLIGATION='44444444-4444-4444-8444-444444444444'
PERMS=['FINANCE_READ','RECEIVABLES_READ','RECEIVABLES_WRITE','RECEIVABLES_SETTLE','RECEIVABLES_COMPENSATE',
       'TREASURY_READ','TREASURY_WRITE','FINANCE_POST']
class MockApi:
    def __init__(self,permissions=None):
        self.calls=[]
        self.documents=[]
        self.allocations=[]
        self.compensations=[]
        self.permissions=PERMS if permissions is None else permissions
    def respond(self,method,path,body):
        if path=='/api/auth/me':
            return {'displayName':'QA Finanzas (datos ficticios)','roles':['FINANCE'],
                    'authorities':self.permissions,'mustChangePassword':False}
        if path=='/api/company/branding':return {'tradeName':'NG Tintorería · QA','legalName':'QA','hasLogo':False}
        if path=='/api/system/status':return {'backend':'UP','database':'UP','version':'QA'}
        if path=='/api/finance/accounts':
            return [{'id':ACCOUNT,'code':'121QA','name':'Cuentas por cobrar QA','kind':'ASSET','active':True}]
        if path in ['/api/finance/periods','/api/finance/entries','/api/finance/trial-balance',
                    '/api/orders','/api/purchase-orders']:return []
        if path=='/api/clients':
            return [{'id':CLIENT,'documentNumber':'20000000000','name':'Cliente ficticio QA','active':True}]
        if path=='/api/finance/wallets':
            return [{'id':WALLET,'code':'CAJAQA','name':'Caja ficticia','wallet_type':'CASH',
                     'balance':0,'active':True,'gl_account_id':'55555555-5555-4555-8555-555555555555'}]
        if path=='/api/finance/receivables/summary':
            return {'documents':len(self.documents),'total':sum(float(x['total']) for x in self.documents),
                    'applied':sum(float(x['applied']) for x in self.documents),
                    'outstanding':sum(float(x['total'])-float(x['applied']) for x in self.documents),
                    'overdue_documents':0}
        if path=='/api/finance/receivables':
            if method=='POST':
                assert body['sourceKind']=='INTERNAL'
                assert body['partyId']==CLIENT
                assert body['controlAccountId']==ACCOUNT
                assert body['total']==25
                self.documents.append({
                    'id':OBLIGATION,'reference_number':'CXC-QA-001',
                    'side':'AR','party_name':'Cliente ficticio QA','document_reference':body['documentReference'],
                    'source_kind':'INTERNAL','total':25,'applied':0,'outstanding':25,
                    'payment_status':'OPEN','due_date':body['dueDate']})
                return self.detail()
            return self.documents
        if path==f'/api/finance/receivables/{OBLIGATION}':
            return self.detail()
        if path==f'/api/finance/receivables/{OBLIGATION}/settlements':
            assert method=='POST' and body['walletId']==WALLET and body['amount']==10
            assert body['idempotencyKey']
            self.documents[0]['applied']=10
            self.documents[0]['outstanding']=15
            self.documents[0]['payment_status']='PARTIAL'
            self.allocations.append({'id':'66666666-6666-4666-8666-666666666666',
                'movement_id':'77777777-7777-4777-8777-777777777777',
                'wallet_id':WALLET,'wallet_name':'Caja ficticia','movement_number':'MOV-QA-001',
                'applied_date':body['date'],'amount':10,'created_by':'qa'})
            return self.detail()
        if path==f'/api/finance/receivables/{OBLIGATION}/allocations/66666666-6666-4666-8666-666666666666/compensations':
            assert method=='POST' and body['confirmedCashEffect'] is True
            assert body['requestKey'] and len(body['reason'].strip())>=10
            assert len(body['evidenceReference'].strip())>=6
            assert len(self.compensations)==0
            self.compensations.append(body)
            self.documents[0]['applied']=0
            self.documents[0]['outstanding']=25
            self.documents[0]['payment_status']='OPEN'
            self.allocations[0]['allocation_status']='COMPENSATED'
            self.allocations[0]['compensating_movement_number']='MOV-QA-REV-001'
            self.allocations[0]['evidence_reference']=body['evidenceReference']
            self.allocations[0]['compensation_reason']=body['reason']
            return self.detail()
        raise AssertionError(f'API fixture missing: {method} {path}')
    def detail(self):
        return {**self.documents[0],'allocations':self.allocations}
    def route(self,route):
        req=route.request
        url=urlparse(req.url)
        if url.path.startswith('/api/'):
            body=req.post_data_json if req.post_data else None
            self.calls.append((req.method,url.path,body))
            try:out=self.respond(req.method,url.path,body)
            except Exception as exc:
                self.error=str(exc)
                route.fulfill(status=500,content_type='application/json',
                             body=json.dumps({'message':str(exc)}))
                return
            route.fulfill(status=200,content_type='application/json',body=json.dumps(out))
        elif url.netloc!=urlparse(BASE).netloc:
            route.abort()
        else:route.continue_()

class FinanceBrowser(unittest.TestCase):
    def test_receivable_manual_registration_and_partial_receipt(self):
        fake=MockApi()
        with sync_playwright() as p:
            args={'headless':True,'args':['--no-sandbox']}
            browser=os.getenv('ERP_QA_CHROMIUM')
            if browser:args['executable_path']=browser
            app=p.chromium.launch(**args)
            ctx=app.new_context(viewport={'width':1440,'height':960},locale='es-PE')
            ctx.route('**/*',fake.route)
            ctx.add_init_script("localStorage.setItem('ngerp_token','QA-FICTICIO-NO-PRODUCTIVO')")
            page=ctx.new_page()
            errors=[]
            page.on('pageerror',lambda error:errors.append(str(error)))
            page.goto(BASE)
            page.get_by_role('button',name='Cuentas por cobrar',exact=True).click()
            expect(page.get_by_role('heading',name='Cuentas por cobrar')).to_be_visible()
            page.get_by_role('button',name='+ Nueva cuenta por cobrar').click()
            page.get_by_label('Cliente *',exact=False).select_option(CLIENT)
            page.get_by_label('Referencia / serie y número *',exact=False).fill('CONTROL-QA-001')
            page.get_by_label('Cuenta de control *',exact=False).select_option(ACCOUNT)
            page.get_by_label('Importe (S/) *',exact=False).fill('25')
            page.get_by_role('button',name='Registrar saldo').click()
            expect(page.get_by_text('CXC-QA-001')).to_be_visible()
            page.get_by_role('button',name='Ver',exact=True).click()
            expect(page.get_by_role('heading',name='CXC-QA-001 · Cliente ficticio QA')).to_be_visible()
            page.get_by_label('Caja / Banco *',exact=False).select_option(WALLET)
            page.get_by_label('Importe (S/) *',exact=False).fill('10')
            page.get_by_role('button',name='Registrar cobro').click()
            expect(page.get_by_text('MOV-QA-001')).to_be_visible()
            assert fake.documents[0]['outstanding']==15
            page.get_by_role('button',name='Compensar aplicación').click()
            expect(page.get_by_role('button',name='Confirmar compensación')).to_be_disabled()
            page.get_by_label('Referencia del sustento *',exact=False).fill('VOUCHER-QA-001')
            page.get_by_label('Motivo de corrección *',exact=False).fill('Devolución de dinero verificada por error de cobro')
            page.get_by_label('Confirmo que el movimiento monetario inverso fue realizado',exact=False).check()
            page.get_by_role('button',name='Confirmar compensación').click()
            expect(page.get_by_text('MOV-QA-REV-001')).to_be_visible()
            expect(page.get_by_text('VOUCHER-QA-001')).to_be_visible()
            expect(page.get_by_role('button',name='Compensar aplicación')).to_have_count(0)
            assert fake.documents[0]['outstanding']==25
            assert fake.documents[0]['applied']==0
            assert len(fake.compensations)==1
            assert not getattr(fake,'error',None),getattr(fake,'error',None)
            assert not errors,errors
            assert not any('sunat' in path.lower() for _,path,_ in fake.calls)
            ctx.close()
            app.close()

if __name__=='__main__':
    unittest.main(verbosity=2)
