"""Playwright de letras internas CxC (API ficticia, sin tocar Render ni SUNAT)."""
import json
import os
import unittest
from urllib.parse import urlparse
from playwright.sync_api import expect,sync_playwright

BASE=os.getenv('ERP_QA_BASE_URL','http://127.0.0.1:5174')
OBLIGATION='11111111-1111-4111-8111-111111111111'
LETTER='22222222-2222-4222-8222-222222222222'
WALLET='33333333-3333-4333-8333-333333333333'
PAY='44444444-4444-4444-8444-444444444444'
PERMISSIONS=['LETTERS_READ','LETTERS_WRITE','LETTERS_SETTLE',
             'RECEIVABLES_READ','RECEIVABLES_WRITE','RECEIVABLES_SETTLE',
             'TREASURY_READ','TREASURY_WRITE','FINANCE_POST']

class Fake:
    def __init__(self,rights=None):
        self.rights=PERMISSIONS if rights is None else rights
        self.letter=None
        self.payments=[]
        self.debt=25
        self.wallet=0
        self.calls=[]
        self.error=None
    def detail(self):
        return {**self.letter,'payments':self.payments}
    def response(self,method,path,body):
        if path=='/api/auth/me':
            return {'displayName':'Usuario QA','authorities':self.rights,
                    'roles':['FINANCE'],'mustChangePassword':False}
        if path=='/api/company/branding':return {'tradeName':'NG QA','hasLogo':False}
        if path=='/api/system/status':return {'backend':'UP','database':'UP','version':'QA'}
        if path in ['/api/finance/accounts','/api/orders','/api/clients']:return []
        if path=='/api/finance/receivables/summary':
            return {'documents':1,'total':25,'applied':25-self.debt,'outstanding':self.debt,
                    'overdue_documents':0}
        if path=='/api/finance/receivables':
            return [{'id':OBLIGATION,'reference_number':'CXC-QA-001',
                'party_name':'Cliente de prueba','outstanding':self.debt,
                'issue_date':'2026-12-13','document_reference':'CONTROL-QA-001'}]
        if path=='/api/finance/wallets':
            return [{'id':WALLET,'code':'CAJA-QA','name':'Caja QA',
                     'balance':self.wallet,'active':True,'wallet_type':'CASH','currency':'PEN'}]
        if path=='/api/finance/letters/receivables':
            if method=='POST':
                assert body['obligationId']==OBLIGATION
                assert body['principal']==25
                assert body['requestKey']
                assert self.letter is None
                self.letter={
                    'id':LETTER,'letter_number':'LC-QA-001','side':'AR',
                    'obligation_id':OBLIGATION,'obligation_number':'CXC-QA-001',
                    'obligation_outstanding':self.debt,
                    'party_name':'Cliente de prueba','document_reference':'CONTROL-QA-001',
                    'issue_date':body['issueDate'],'due_date':body['dueDate'],
                    'principal':25,'applied':0,'remaining':25,
                    'status':'REGISTERED','effective_status':'REGISTERED'}
                return self.detail()
            return [{k:v for k,v in self.letter.items()}] if self.letter else []
        if path==f'/api/finance/letters/receivables/{LETTER}':
            return self.detail()
        if path==f'/api/finance/letters/receivables/{LETTER}/accept':
            assert method=='POST'
            self.letter['status']='ACCEPTED'
            self.letter['effective_status']='ACCEPTED'
            return self.detail()
        if path==f'/api/finance/letters/receivables/{LETTER}/payments':
            assert method=='POST' and body['walletId']==WALLET
            assert body['amount']==10 and body['requestKey']
            assert self.letter['status']=='ACCEPTED'
            self.debt=15;self.wallet=10
            self.letter['applied']=10;self.letter['remaining']=15
            self.letter['effective_status']='PARTIAL'
            self.letter['obligation_outstanding']=15
            self.payments=[{
                'id':PAY,'amount':10,'applied_date':body['date'],
                'movement_number':'MOV-QA-001','wallet_name':'Caja QA',
                'compensation_id':None,'compensation_evidence':None}]
            return self.detail()
        raise AssertionError('API no simulada: '+method+' '+path)
    def route(self,route):
        request=route.request
        path=urlparse(request.url).path
        if not path.startswith('/api/'):
            if urlparse(request.url).netloc==urlparse(BASE).netloc:route.continue_()
            else:route.abort()
            return
        body=request.post_data_json if request.post_data else None
        self.calls.append((request.method,path,body))
        try:result=self.response(request.method,path,body)
        except Exception as ex:
            self.error=str(ex)
            route.fulfill(status=500,content_type='application/json',body=json.dumps({'message':self.error}))
            return
        route.fulfill(status=200,content_type='application/json',body=json.dumps(result))

class LettersBrowser(unittest.TestCase):
    def setup_page(self,p,rights=None):
        options={'headless':True,'args':['--no-sandbox']}
        if os.getenv('ERP_QA_CHROMIUM'):options['executable_path']=os.environ['ERP_QA_CHROMIUM']
        browser=p.chromium.launch(**options)
        ctx=browser.new_context(viewport={'width':1440,'height':960},locale='es-PE')
        fake=Fake(rights)
        ctx.route('**/*',fake.route)
        ctx.add_init_script("localStorage.setItem('ngerp_token','TOKEN-FICTICIO-QA')")
        page=ctx.new_page()
        errors=[]
        page.on('pageerror',lambda e:errors.append(str(e)))
        page.goto(BASE)
        page.get_by_role('button',name='Letras por cobrar',exact=True).click()
        expect(page.get_by_role('heading',name='Letras por cobrar')).to_be_visible()
        return browser,ctx,page,fake,errors

    def test_create_accept_pay_without_duplicate_liability(self):
        with sync_playwright() as p:
            browser,ctx,page,fake,errors=self.setup_page(p)
            page.get_by_role('button',name='+ Registrar letra').click()
            page.get_by_label('Deuda original *',exact=False).select_option(OBLIGATION)
            page.get_by_label('Principal (S/) *',exact=False).fill('25')
            page.get_by_role('button',name='Guardar letra interna').click()
            expect(page.get_by_role('heading',name='LC-QA-001 · Cliente de prueba')).to_be_visible()
            page.get_by_role('button',name='Aceptar internamente').click()
            expect(page.get_by_text('Letra aceptada administrativamente',exact=False)).to_be_visible()
            page.get_by_role('button',name='Registrar abono').click()
            page.get_by_label('Caja/Banco *',exact=False).select_option(WALLET)
            page.get_by_label('Importe (S/) *',exact=False).fill('10')
            page.get_by_role('button',name='Registrar abono',exact=True).last.click()
            expect(page.get_by_text('MOV-QA-001')).to_be_visible()
            self.assertEqual(fake.wallet,10)
            self.assertEqual(fake.debt,15)
            self.assertEqual(fake.letter['remaining'],15)
            self.assertEqual(len(fake.payments),1)
            self.assertFalse(errors,errors)
            self.assertFalse(fake.error,fake.error)
            self.assertFalse(any('sunat' in path.lower() for _,path,_ in fake.calls))
            ctx.close();browser.close()

    def test_user_without_write_or_pay_can_only_view(self):
        with sync_playwright() as p:
            browser,ctx,page,fake,errors=self.setup_page(p,['LETTERS_READ','RECEIVABLES_READ'])
            expect(page.get_by_role('button',name='+ Registrar letra')).to_have_count(0)
            expect(page.get_by_role('button',name='Registrar abono')).to_have_count(0)
            self.assertFalse(errors,errors)
            self.assertFalse(fake.error,fake.error)
            self.assertFalse(any(method=='POST' for method,path,body in fake.calls))
            ctx.close();browser.close()

if __name__=='__main__':
    unittest.main(verbosity=2)
