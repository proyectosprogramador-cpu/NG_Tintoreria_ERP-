"""QA navegador: parámetros de instalación única sin activar módulos ni emitir SUNAT."""
import json
import os
import unittest
from urllib.parse import urlparse
from playwright.sync_api import expect,sync_playwright

BASE=os.environ.get('ERP_QA_BASE_URL','http://127.0.0.1:5174')
ADMIN_RIGHTS=['COMPANY_CONFIG_READ','COMPANY_CONFIG_WRITE','COMPANY_CONFIG_REVIEW']
MODULES=['FINANCE','HR','PAYROLL','SUNAT']

class Fake:
    def __init__(self,rights=None):
        self.rights=ADMIN_RIGHTS if rights is None else rights
        self.calls=[]
        self.error=None
        self.settings={
          'id':1,'version':1,'installation_key':'DEFAULT-INSTALLATION',
          'tax_regime':'UNCONFIRMED','labor_regime':'UNCONFIRMED',
          'accounting_plan':'UNCONFIRMED','tax_evidence_reference':None,
          'labor_evidence_reference':None,'opening_balances_reference':None,
          'configuration_notes':None,'review_status':'DRAFT','updated_by':'SYSTEM',
          'module_activation_status':'LOCKED','tenant_mode':'SINGLE_COMPANY',
          'payroll_calculation_status':'DISABLED','fiscal_issuance_status':'DISABLED'
        }
        self.history=[]
    def readiness(self):
        return {'installationMode':'SINGLE_COMPANY','identityEntered':True,
          'taxRegimeSelected':self.settings['tax_regime']!='UNCONFIRMED',
          'laborRegimeSelected':self.settings['labor_regime']!='UNCONFIRMED',
          'accountingPlanSelected':self.settings['accounting_plan']!='UNCONFIRMED',
          'taxEvidenceEntered':bool(self.settings['tax_evidence_reference']),
          'laborEvidenceEntered':bool(self.settings['labor_evidence_reference']),
          'openingBalancesReferenceEntered':bool(self.settings['opening_balances_reference']),
          'reviewStatus':self.settings['review_status'],'enabledModules':0,
          'modules':[{'module':m,'status':'LOCKED','reason':'Revisión pendiente: '+m} for m in MODULES]}
    def reply(self,method,path,body):
        if path=='/api/auth/me':return {
          'displayName':'QA Configurador','roles':['ADMIN'],
          'authorities':self.rights,'mustChangePassword':False}
        if path=='/api/company/branding':
            return {'tradeName':'Instalación QA ficticia','hasLogo':False}
        if path=='/api/system/status':return {'backend':'UP','database':'UP','version':'QA'}
        if path=='/api/company/installation/readiness':return self.readiness()
        if path=='/api/company/installation/history':return self.history
        if path=='/api/company/installation':
            if method=='GET':return self.settings
            if method=='PUT':
                assert 'COMPANY_CONFIG_WRITE' in self.rights
                assert body['version']==self.settings['version']
                assert 'module_activation_status' not in body
                assert 'fiscal_issuance_status' not in body
                assert 'tenant_mode' not in body
                assert body['installationKey']=='TINTORERIA_QA'
                self.settings.update({
                  'version':2,'installation_key':body['installationKey'],
                  'tax_regime':body['taxRegime'],'labor_regime':body['laborRegime'],
                  'accounting_plan':body['accountingPlan'],
                  'tax_evidence_reference':body['taxEvidenceReference'],
                  'labor_evidence_reference':body['laborEvidenceReference'],
                  'opening_balances_reference':body['openingBalancesReference'],
                  'configuration_notes':body['configurationNotes'],
                  'updated_by':'qa','review_status':'DRAFT'
                })
                self.history=[{'version':2,'event':'UPDATE','actor':'qa',
                  'review_status':'DRAFT','created_at':'2026-12-14T10:00:00Z'}]
                return self.settings
        if path=='/api/company/installation/request-review' and method=='POST':
            assert body=={'version':2}
            assert 'COMPANY_CONFIG_REVIEW' in self.rights
            self.settings['version']=3
            self.settings['review_status']='REVIEW_REQUESTED'
            self.history.insert(0,{'version':3,'event':'REQUEST_REVIEW','actor':'qa',
               'review_status':'REVIEW_REQUESTED','created_at':'2026-12-14T10:01:00Z'})
            return self.settings
        raise AssertionError('API no simulada: '+method+' '+path)
    def route(self,route):
        request=route.request
        url=urlparse(request.url)
        if not url.path.startswith('/api/'):
            if url.netloc==urlparse(BASE).netloc:route.continue_()
            else:route.abort()
            return
        body=request.post_data_json if request.post_data else None
        self.calls.append((request.method,url.path,body))
        try:value=self.reply(request.method,url.path,body)
        except Exception as e:
            self.error=str(e)
            route.fulfill(status=500,content_type='application/json',
               body=json.dumps({'message':self.error}))
            return
        route.fulfill(status=200,content_type='application/json',body=json.dumps(value))

class InstallationBrowser(unittest.TestCase):
    def start(self,p,rights=None):
        options={'headless':True,'args':['--no-sandbox']}
        if os.getenv('ERP_QA_CHROMIUM'):
            options['executable_path']=os.environ['ERP_QA_CHROMIUM']
        browser=p.chromium.launch(**options)
        context=browser.new_context(viewport={'width':1380,'height':930},locale='es-PE')
        fake=Fake(rights)
        context.route('**/*',fake.route)
        context.add_init_script("localStorage.setItem('ngerp_token','TOKEN-FICTICIO-INSTALACION')")
        page=context.new_page()
        errors=[]
        page.on('pageerror',lambda e:errors.append(str(e)))
        page.goto(BASE)
        expect(page.get_by_role('heading',name='Configuración empresarial de la instalación')).to_be_visible()
        return browser,context,page,fake,errors

    def test_configure_company_then_request_review_without_module_activation(self):
        with sync_playwright() as p:
            browser,ctx,page,fake,errors=self.start(p)
            expect(page.get_by_text('Módulos sensibles bloqueados')).to_be_visible()
            expect(page.get_by_text('Una instalación, una empresa.',exact=False)).to_be_visible()
            page.get_by_label('Código interno de instalación *').fill('TINTORERIA_QA')
            page.get_by_label('Régimen tributario declarado').select_option('RMT')
            page.get_by_label('Régimen laboral declarado').select_option('GENERAL')
            page.get_by_label('Plan contable de referencia').select_option('PCGE')
            page.get_by_label('Referencia del sustento tributario').fill('Acta tributaria ficticia')
            page.get_by_label('Referencia del sustento laboral').fill('Acta laboral ficticia')
            page.get_by_label('Referencia de saldos iniciales').fill('Balance ficticio QA')
            page.get_by_role('button',name='Guardar borrador').click()
            expect(page.get_by_text('Configuración guardada como borrador.',exact=False)).to_be_visible()
            self.assertEqual(fake.settings['version'],2)
            self.assertEqual(fake.settings['module_activation_status'],'LOCKED')
            page.get_by_role('button',name='Solicitar revisión').click()
            expect(page.get_by_text('Revisión solicitada.',exact=False)).to_be_visible()
            self.assertEqual(fake.settings['version'],3)
            self.assertEqual(fake.settings['review_status'],'REVIEW_REQUESTED')
            self.assertEqual(fake.settings['fiscal_issuance_status'],'DISABLED')
            self.assertEqual(fake.settings['tenant_mode'],'SINGLE_COMPANY')
            self.assertEqual(fake.readiness()['enabledModules'],0)
            self.assertFalse(any('/api/finance' in path or '/api/hr' in path or 'sunat' in path.lower()
                       for _,path,_ in fake.calls))
            self.assertFalse(errors,errors)
            self.assertIsNone(fake.error)
            ctx.close();browser.close()

    def test_readonly_role_cannot_edit_company_parameters(self):
        with sync_playwright() as p:
            browser,ctx,page,fake,errors=self.start(p,['COMPANY_CONFIG_READ'])
            expect(page.get_by_role('button',name='Guardar borrador')).to_have_count(0)
            expect(page.get_by_role('button',name='Solicitar revisión')).to_have_count(0)
            expect(page.get_by_role('button',name='Abrir datos legales')).to_have_count(0)
            expect(page.get_by_label('Régimen tributario declarado')).to_be_disabled()
            self.assertFalse(any(m!='GET' for m,_,_ in fake.calls))
            self.assertFalse(errors,errors)
            self.assertIsNone(fake.error)
            ctx.close();browser.close()

if __name__=='__main__':unittest.main(verbosity=2)
