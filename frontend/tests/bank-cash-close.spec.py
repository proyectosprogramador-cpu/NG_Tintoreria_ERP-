"""Smoke visual de conciliación bancaria y cierre de caja con API ficticia, sin Render/SUNAT."""
import json
import os
import unittest
from urllib.parse import urlparse
from playwright.sync_api import expect, sync_playwright

BASE=os.environ.get('ERP_QA_BASE_URL','http://127.0.0.1:5174')
BANK='11111111-1111-4111-8111-111111111111'
CASH='22222222-2222-4222-8222-222222222222'
STATEMENT='33333333-3333-4333-8333-333333333333'
LINE='44444444-4444-4444-8444-444444444444'
MOVEMENT='55555555-5555-4555-8555-555555555555'
CLOSURE='66666666-6666-4666-8666-666666666666'

class Fake:
    def __init__(self):
        self.permissions=['TREASURY_READ','BANK_STATEMENTS_READ','BANK_STATEMENTS_WRITE',
                          'CASH_CLOSURE_READ','CASH_CLOSURE_WRITE','FINANCE_POST']
        self.wallets=[
            {'id':BANK,'code':'BCO-QA','name':'Banco QA','wallet_type':'BANK','currency':'PEN',
             'active':True,'balance':10,'gl_account_id':'77777777-7777-4777-8777-777777777777'},
            {'id':CASH,'code':'CAJA-QA','name':'Caja QA','wallet_type':'CASH','currency':'PEN',
             'active':True,'balance':20,'gl_account_id':'88888888-8888-4888-8888-888888888888'}]
        self.lines=[]
        self.statements=[]
        self.closures=[]
        self.calls=[]
        self.error=None
    def detail(self):
        doc=self.statements[0]
        return {**doc,'lines':self.lines,'lineCount':len(self.lines),
                'matchedCount':sum(1 for x in self.lines if x['matched_movement_id'])}
    def response(self,method,path,body):
        if path=='/api/auth/me':return {'displayName':'Operador QA','roles':['FINANCE'],
             'authorities':self.permissions,'mustChangePassword':False}
        if path=='/api/company/branding':return {'tradeName':'Tintorería ficticia QA','hasLogo':False}
        if path=='/api/system/status':return {'backend':'UP','database':'UP','version':'QA'}
        if path=='/api/finance/accounts':return []
        if path=='/api/finance/wallets':return self.wallets
        if path=='/api/finance/movements':return []
        if path=='/api/finance/treasury/bank-statements':
            if method=='POST':
                assert body['walletId']==BANK
                assert body['openingBalance']==0
                assert body['closingBalance']==10
                assert len(body['lines'])==1 and body['lines'][0]['amount']==10
                assert body['lines'][0]['transactionDate']=='2026-12-13'
                self.lines=[{'id':LINE,'statement_id':STATEMENT,'line_no':1,
                  'transaction_date':'2026-12-13','external_reference':'REF-QA-001',
                  'description':'Depósito ficticio QA','direction':'IN','amount':10,
                  'matched_movement_id':None,'movement_number':None}]
                self.statements=[{'id':STATEMENT,'statement_number':'EXT-QA-001','wallet_id':BANK,
                  'wallet_name':'Banco QA','external_reference':body['externalReference'],
                  'date_from':'2026-12-13','date_to':'2026-12-13',
                  'opening_balance':0,'closing_balance':10,'status':'OPEN',
                  'line_count':1,'matched_count':0}]
                return self.detail()
            return self.statements
        if path==f'/api/finance/treasury/bank-statements/{STATEMENT}':return self.detail()
        if path==f'/api/finance/treasury/bank-statements/{STATEMENT}/lines/{LINE}/candidates':
            return [{'id':MOVEMENT,'movement_number':'MOV-QA-001','wallet_id':BANK,
                     'movement_date':'2026-12-13','direction':'IN','amount':10,
                     'description':'Depósito ficticio QA'}]
        if path==f'/api/finance/treasury/bank-statements/{STATEMENT}/lines/{LINE}/match':
            assert method=='POST' and body['movementId']==MOVEMENT
            self.lines[0]['matched_movement_id']=MOVEMENT
            self.lines[0]['movement_number']='MOV-QA-001'
            self.statements[0]['matched_count']=1
            return self.detail()
        if path==f'/api/finance/treasury/bank-statements/{STATEMENT}/reconcile':
            assert method=='POST' and self.lines[0]['matched_movement_id']==MOVEMENT
            self.statements[0]['status']='RECONCILED'
            return self.detail()
        if path=='/api/finance/treasury/cash-closures':
            if method=='POST':
                assert body['walletId']==CASH
                assert body['countedAmount']==20
                assert body['closingDate']=='2026-12-13'
                assert body['confirmed'] is True
                self.closures=[{'id':CLOSURE,'closure_number':'CIERRE-QA-001','wallet_id':CASH,
                      'wallet_name':'Caja QA','closing_date':'2026-12-13',
                      'expected_amount':20,'counted_amount':20,'difference':0,
                      'closed_by':'qa','notes':None}]
                return self.closures[0]
            return self.closures
        raise AssertionError('API no simulada: '+method+' '+path)
    def route(self,route):
        request=route.request
        url=urlparse(request.url)
        if not url.path.startswith('/api/'):
            if url.netloc==urlparse(BASE).netloc:route.continue_()
            else:route.abort()
            return
        data=request.post_data_json if request.post_data else None
        self.calls.append((request.method,url.path,data))
        try:response=self.response(request.method,url.path,data)
        except Exception as ex:
            self.error=str(ex)
            route.fulfill(status=500,content_type='application/json',
                          body=json.dumps({'message':self.error}))
            return
        route.fulfill(status=200,content_type='application/json',body=json.dumps(response))

class BankCashBrowser(unittest.TestCase):
    def test_statement_match_then_cash_close(self):
        fake=Fake()
        with sync_playwright() as p:
            kwargs={'headless':True,'args':['--no-sandbox']}
            if os.getenv('ERP_QA_CHROMIUM'):kwargs['executable_path']=os.environ['ERP_QA_CHROMIUM']
            browser=p.chromium.launch(**kwargs)
            context=browser.new_context(viewport={'width':1440,'height':940},locale='es-PE')
            context.route('**/*',fake.route)
            context.add_init_script("localStorage.setItem('ngerp_token','TOKEN-FICTICIO-QA')")
            page=context.new_page()
            page_errors=[]
            page.on('pageerror',lambda err:page_errors.append(str(err)))
            page.goto(BASE)
            expect(page.get_by_role('heading',name='Cajas y bancos')).to_be_visible()
            page.get_by_role('tab',name='Conciliación bancaria').click()
            page.get_by_role('button',name='+ Registrar extracto CSV').click()
            page.get_by_label('Banco *',exact=False).select_option(BANK)
            page.get_by_label('Referencia del estado de cuenta *',exact=False).fill('QA-DIC-001')
            page.get_by_label('Desde *',exact=False).fill('2026-12-13')
            page.get_by_label('Hasta *',exact=False).fill('2026-12-13')
            page.get_by_label('Saldo inicial (S/) *',exact=False).fill('0.00')
            page.get_by_label('Saldo final informado (S/) *',exact=False).fill('10.00')
            page.get_by_label('Archivo CSV de plantilla').set_input_files({
              'name':'extracto-qa.csv','mimeType':'text/csv',
              'buffer':b'fecha;referencia;concepto;tipo;importe\n2026-12-13;REF-QA-001;Deposito ficticio QA;IN;10.00'
            })
            expect(page.get_by_text('Saldo cuadrado')).to_be_visible()
            page.get_by_role('button',name='Guardar extracto para conciliación').click()
            expect(page.get_by_text('Sin conciliar')).to_be_visible()
            page.get_by_role('button',name='Buscar coincidencia').click()
            expect(page.get_by_text('MOV-QA-001')).to_be_visible()
            page.get_by_role('button',name='Vincular').click()
            expect(page.get_by_role('button',name='Finalizar conciliación')).to_be_enabled()
            page.get_by_role('button',name='Finalizar conciliación').click()
            expect(page.get_by_text('Extracto conciliado y bloqueado',exact=False)).to_be_visible()
            assert fake.statements[0]['status']=='RECONCILED'

            page.get_by_role('tab',name='Cierre diario de caja').click()
            page.get_by_label('Caja física *',exact=False).select_option(CASH)
            page.get_by_label('Fecha de cierre *',exact=False).fill('2026-12-13')
            page.get_by_label('Efectivo contado (S/) *',exact=False).fill('20.00')
            page.get_by_label('Confirmo el conteo físico',exact=False).check()
            page.get_by_role('button',name='Confirmar cierre de caja').click()
            expect(page.get_by_text('CIERRE-QA-001')).to_be_visible()
            assert len(fake.closures)==1
            assert not fake.error,fake.error
            assert not page_errors,page_errors
            assert not any('sunat' in path.lower() for _,path,_ in fake.calls)
            context.close();browser.close()

if __name__=='__main__':unittest.main(verbosity=2)
