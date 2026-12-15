"""Prueba funcional del personal con respuestas ficticias; sin datos laborales reales ni Render."""
import json
import os
import unittest
from urllib.parse import urlparse
from playwright.sync_api import sync_playwright,expect

BASE=os.getenv('ERP_QA_BASE_URL','http://127.0.0.1:5174')
POSITION='11111111-1111-4111-8111-111111111111'
EMPLOYEE='22222222-2222-4222-8222-222222222222'
SHIFT='33333333-3333-4333-8333-333333333333'
CONTRACT='44444444-4444-4444-8444-444444444444'
ATTENDANCE='55555555-5555-4555-8555-555555555555'
INCIDENT='66666666-6666-4666-8666-666666666666'
ALL=['HR_READ','HR_WRITE','HR_ATTENDANCE_WRITE','HR_INCIDENT_WRITE','HR_INCIDENT_REVIEW']

class Fake:
    def __init__(self,rights=None):
        self.rights=ALL if rights is None else rights
        self.positions=[]
        self.employees=[]
        self.shifts=[]
        self.contracts=[]
        self.attendance=[]
        self.incidents=[]
        self.calls=[]
        self.error=None
    def response(self,method,path,body):
        if path=='/api/auth/me':
            return {'displayName':'Personal QA','roles':['HR'],
                    'authorities':self.rights,'mustChangePassword':False}
        if path=='/api/company/branding':
            return {'tradeName':'Empresa QA ficticia','hasLogo':False}
        if path=='/api/system/status':return {'backend':'UP','database':'UP','version':'QA'}
        if path.startswith('/api/hr/'):
            endpoint=path.split('?')[0]
            if endpoint=='/api/hr/positions':
                if method=='POST':
                    assert body['code']=='QAOP'
                    self.positions=[{'id':POSITION,**body,'active':True}]
                    return self.positions[0]
                return self.positions
            if endpoint=='/api/hr/employees':
                if method=='POST':
                    assert body['positionId']==POSITION
                    self.employees=[{'id':EMPLOYEE,'employee_number':'EMP-QA-001',
                       'document_type':body['documentType'],'document_number':body['documentNumber'],
                       'first_names':body['firstNames'],'last_names':body['lastNames'],
                       'position_id':POSITION,'position_name':'Operador ficticio',
                       'hire_date':body['hireDate'],'status':'ACTIVE'}]
                    return self.employees[0]
                return self.employees
            if endpoint=='/api/hr/shifts':
                if method=='POST':
                    self.shifts=[{'id':SHIFT,'code':body['code'],'name':body['name'],
                      'start_time':body['startTime'],'end_time':body['endTime'],
                      'break_minutes':body['breakMinutes'],'active':True}]
                    return self.shifts[0]
                return self.shifts
            if endpoint=='/api/hr/contracts':
                if method=='POST':
                    assert body['employeeId']==EMPLOYEE
                    self.contracts=[{'id':CONTRACT,'contract_number':'CTR-QA-001',
                       'first_names':'Persona','last_names':'Simulada',
                       'contract_type':body['contractType'],'start_date':body['startDate'],
                       'end_date':None,'shift_name':'Turno prueba','status':'ACTIVE'}]
                    return self.contracts[0]
                return self.contracts
            if endpoint=='/api/hr/attendance':
                if method=='POST':
                    assert body['employeeId']==EMPLOYEE
                    self.attendance=[{'id':ATTENDANCE,'work_date':body['date'],
                       'first_names':'Persona','last_names':'Simulada',
                       'attendance_status':body['status'],'shift_name':'Turno prueba',
                       'check_in':body['checkIn'],'check_out':body['checkOut'],
                       'created_by':'qa'}]
                    return self.attendance[0]
                return self.attendance
            if endpoint=='/api/hr/incidents':
                if method=='POST':
                    assert body['employeeId']==EMPLOYEE
                    self.incidents=[{'id':INCIDENT,'incident_date':body['date'],
                       'first_names':'Persona','last_names':'Simulada',
                       'incident_type':body['type'],'description':body['description'],
                       'status':'REPORTED','reviewed_by':None}]
                    return self.incidents[0]
                return self.incidents
            if endpoint==f'/api/hr/incidents/{INCIDENT}/review':
                assert method=='POST' and len(body['note'])>=10
                self.incidents[0]['status']=body['decision']
                self.incidents[0]['reviewed_by']='Jefatura QA'
                return self.incidents[0]
        raise AssertionError(method+' '+path)
    def route(self,route):
        req=route.request
        url=urlparse(req.url)
        if not url.path.startswith('/api/'):
            if url.netloc==urlparse(BASE).netloc:route.continue_()
            else:route.abort()
            return
        body=req.post_data_json if req.post_data else None
        self.calls.append((req.method,url.path,body))
        try:reply=self.response(req.method,url.path,body)
        except Exception as e:
            self.error=str(e)
            route.fulfill(status=500,content_type='application/json',body=json.dumps({'message':str(e)}))
            return
        route.fulfill(status=200,content_type='application/json',body=json.dumps(reply))

class PersonnelBrowser(unittest.TestCase):
    def start(self,p,rights=None):
        options={'headless':True,'args':['--no-sandbox']}
        if os.getenv('ERP_QA_CHROMIUM'):options['executable_path']=os.environ['ERP_QA_CHROMIUM']
        browser=p.chromium.launch(**options)
        ctx=browser.new_context(viewport={'width':1460,'height':970},locale='es-PE')
        fake=Fake(rights)
        ctx.route('**/*',fake.route)
        ctx.add_init_script("localStorage.setItem('ngerp_token','TOKEN-FICTICIO-RRHH')")
        page=ctx.new_page()
        errors=[]
        page.on('pageerror',lambda err:errors.append(str(err)))
        page.goto(BASE)
        expect(page.get_by_role('heading',name='Gestión de Personal')).to_be_visible()
        return browser,ctx,page,fake,errors

    def test_personnel_contract_attendance_and_incident(self):
        with sync_playwright() as p:
            browser,ctx,page,fake,errors=self.start(p)
            page.get_by_role('tab',name='Cargos').click()
            page.get_by_label('Código *').fill('QAOP')
            page.get_by_label('Cargo *').fill('Operador ficticio')
            page.get_by_label('Área *').fill('Producción')
            page.get_by_role('button',name='Registrar cargo').click()
            expect(page.get_by_text('Cargo registrado.')).to_be_visible()

            page.get_by_role('tab',name='Trabajadores').click()
            page.get_by_label('Número de documento *').fill('10000001')
            page.get_by_label('Nombres *').fill('Persona')
            page.get_by_label('Apellidos *').fill('Simulada')
            page.get_by_label('Cargo *').select_option(POSITION)
            page.get_by_role('button',name='Registrar trabajador').click()
            expect(page.get_by_text('EMP-QA-001')).to_be_visible()

            page.get_by_role('tab',name='Turnos').click()
            page.get_by_label('Código *').fill('QAT1')
            page.get_by_label('Nombre *').fill('Turno prueba')
            page.get_by_role('button',name='Registrar turno').click()
            expect(page.get_by_text('Turno registrado.')).to_be_visible()

            page.get_by_role('tab',name='Contratos').click()
            page.get_by_label('Trabajador *').select_option(EMPLOYEE)
            page.get_by_label('Turno habitual').select_option(SHIFT)
            page.get_by_role('button',name='Registrar contrato').click()
            expect(page.get_by_text('CTR-QA-001')).to_be_visible()

            page.get_by_role('tab',name='Asistencia').click()
            page.get_by_label('Trabajador *').select_option(EMPLOYEE)
            page.get_by_role('button',name='Registrar asistencia').click()
            expect(page.get_by_text('Asistencia registrada.',exact=False)).to_be_visible()

            page.get_by_role('tab',name='Incidencias').click()
            page.get_by_label('Trabajador *').select_option(EMPLOYEE)
            page.get_by_label('Detalle de incidencia *').fill('Tardanza ficticia de QA para revisión')
            page.get_by_role('button',name='Registrar incidencia').click()
            expect(page.get_by_text('Incidencia registrada para revisión.')).to_be_visible()
            page.get_by_role('button',name='Revisar').click()
            page.get_by_label('Justificación *').fill('Aprobado como prueba ficticia por jefatura')
            page.get_by_role('button',name='Confirmar revisión').click()
            expect(page.get_by_text('Incidencia revisada.')).to_be_visible()
            assert fake.incidents[0]['status']=='APPROVED'
            assert not fake.error,fake.error
            assert not errors,errors
            assert not any('payroll' in path or 'sunat' in path or 'finance' in path
                           for _,path,_ in fake.calls)
            ctx.close();browser.close()

    def test_read_only_user_sees_no_mutating_controls(self):
        with sync_playwright() as p:
            browser,ctx,page,fake,errors=self.start(p,['HR_READ'])
            expect(page.get_by_role('button',name='Registrar trabajador')).to_have_count(0)
            page.get_by_role('tab',name='Asistencia').click()
            expect(page.get_by_role('button',name='Registrar asistencia')).to_have_count(0)
            page.get_by_role('tab',name='Incidencias').click()
            expect(page.get_by_role('button',name='Registrar incidencia')).to_have_count(0)
            assert not any(method!='GET' for method,_,_ in fake.calls)
            assert not fake.error,fake.error
            assert not errors,errors
            ctx.close();browser.close()
if __name__=='__main__':unittest.main(verbosity=2)
