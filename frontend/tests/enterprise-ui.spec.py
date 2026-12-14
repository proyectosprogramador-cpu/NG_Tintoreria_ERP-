"""UI acceptance tests using fictitious data and an entirely intercepted API.

Run the Vite server separately:
    cd frontend && npm run dev -- --host 127.0.0.1 --port 5174
Run this suite from the repository root:
    python frontend/tests/enterprise-ui.spec.py

Dependencies: Python 3, playwright, Chromium. Override ERP_QA_BASE_URL and
CHROMIUM_EXECUTABLE_PATH (or ERP_QA_CHROMIUM) if needed.
Without a browser override, install the Playwright-managed browser first:
    python -m playwright install chromium --only-shell No actual backend, database or supplier is contacted.
Screenshots use fictitious records and are written to docs/evidencias.
"""
from __future__ import annotations

import json
import os
from pathlib import Path
import unittest
from urllib.parse import urlparse

from playwright.sync_api import expect, sync_playwright

ROOT = Path(__file__).resolve().parents[2]
EVIDENCE = ROOT / 'docs' / 'evidencias'
BASE_URL = os.environ.get('ERP_QA_BASE_URL', 'http://127.0.0.1:5174')
CHROMIUM = os.environ.get('CHROMIUM_EXECUTABLE_PATH') or os.environ.get('ERP_QA_CHROMIUM')
ITEM_ID = '11111111-1111-4111-8111-111111111111'
SUPPLIER_ID = '22222222-2222-4222-8222-222222222222'
ORDER_ID = '33333333-3333-4333-8333-333333333333'
INSPECTION_ID = '44444444-4444-4444-8444-444444444444'
PRODUCTION_ID = '55555555-5555-4555-8555-555555555555'
REQUEST_ID = '66666666-6666-4666-8666-666666666666'
TIME = '2026-12-13T15:00:00Z'

READ_PERMISSIONS = [
    'DASHBOARD_READ', 'QUOTES_READ', 'ORDERS_READ', 'CLIENTS_READ', 'PRICING_READ',
    'RECEPTIONS_READ', 'LAB_REQUESTS_READ', 'FORMULAS_READ', 'PRODUCTION_ORDERS_READ',
    'QUALITY_READ', 'MAINTENANCE_READ', 'INVENTORY_READ', 'SUPPLIERS_READ',
    'DISPATCH_READ', 'RETURNS_READ', 'DOCUMENTS_READ', 'COSTING_READ', 'REPORTS_READ',
    'NOTIFICATIONS_READ', 'COMPANY_READ', 'MASTERS_READ', 'USERS_READ', 'SECURITY_READ',
    'AUDIT_READ', 'DATA_IMPORT_READ', 'PILOT_READ', 'SYSTEM_HEALTH_READ',
]
PURCHASING = [
    'INVENTORY_READ', 'INVENTORY_ITEMS_WRITE', 'PURCHASE_REQUESTS_READ',
    'PURCHASE_REQUESTS_WRITE', 'PURCHASE_ORDERS_READ', 'PURCHASE_ORDERS_WRITE',
    'SUPPLIERS_READ',
]


class FakeApi:
    def __init__(self, permissions=None, empty_catalog=False, fail_quality_save=False, hold_quick_items=False):
        self.permissions = permissions if permissions is not None else READ_PERMISSIONS + PURCHASING
        self.calls = []
        self.unknown = []
        self.external = []
        self.fail_quality_save = fail_quality_save
        self.hold_quick_items = hold_quick_items
        self.pending_quick_routes = []
        self.items = [] if empty_catalog else [{
            'id': ITEM_ID, 'code': 'QA-SAL-01', 'name': 'Sal industrial · FICTICIO QA',
            'baseUnit': 'KG', 'active': True, 'minimumStock': 10, 'standardCost': 10,
            'physicalQuantity': 25, 'reservedQuantity': 0, 'availableQuantity': 25,
            'inPurchaseQuantity': 0, 'stockStatus': 'NORMAL',
        }]
        self.supplier = {'id': SUPPLIER_ID, 'ruc': '20000000000', 'name': 'Proveedor FICTICIO QA',
                         'active': True, 'paymentTerms': 'Contado'}
        self.order = {
            'header': {'id': ORDER_ID, 'order_number': 'OC-QA-0001', 'status': 'DRAFT',
                       'supplier_id': SUPPLIER_ID, 'supplier_name': self.supplier['name'],
                       'supplier_ruc': self.supplier['ruc'], 'order_date': '2026-12-13',
                       'expected_date': '2026-12-20', 'currency': 'PEN', 'payment_terms': 'Contado',
                       'delivery_address': 'Planta FICTICIA QA', 'notes': 'DATOS FICTICIOS DE PRUEBA',
                       'subtotal': 250, 'discount': 0, 'igv_rate': 18, 'igv_amount': 45, 'total': 295},
            'items': [{'id': 'line-qa-1', 'line_no': 1, 'inventory_item_id': ITEM_ID,
                       'item_code': 'QA-SAL-01', 'item_name': 'Sal industrial · FICTICIO QA',
                       'quantity': 25, 'unit': 'KG', 'unit_price': 10, 'line_discount': 0,
                       'line_total': 250, 'received_quantity': 0}],
            'receipts': [],
        }
        self.quality = {
            'header': {'id': INSPECTION_ID, 'production_order_id': PRODUCTION_ID,
                       'version_no': 1, 'status': 'DRAFT', 'inspection_number': 'CC-QA-0001',
                       'production_number': 'OP-QA-0001', 'batch_number': 'LOTE-FICTICIO-QA',
                       'client_name': 'Cliente FICTICIO QA', 'order_number': 'PED-QA-0001',
                       'fabric_name': 'Algodón QA', 'color_name': 'Azul QA', 'process_name': 'Teñido QA',
                       'attempt_no': 1, 'actual_output_weight_kg': 25, 'waste_weight_kg': 0,
                       'result': 'PENDING', 'general_notes': '', 'defect_summary': ''},
            'checks': [{'id': 'check-qa-1', 'check_type': 'HAND_FEEL', 'parameter_name': 'Tacto QA',
                        'target_value': 'Suave', 'actual_value': '', 'unit': '', 'result': 'PENDING', 'notes': ''}],
            'evidences': [], 'events': [],
        }

    def route(self, route):
        request = route.request
        url = urlparse(request.url)
        if url.netloc != urlparse(BASE_URL).netloc:
            self.external.append(request.url)
            route.abort()
            return
        if not url.path.startswith('/api/'):
            route.continue_()
            return
        body = request.post_data_json if request.post_data else None
        call = {'method': request.method, 'path': url.path, 'body': body}
        self.calls.append(call)
        if self.hold_quick_items and url.path == '/api/inventory/items/quick' and request.method == 'POST':
            self.pending_quick_routes.append(route)
            return
        status, response = self.answer(request.method, url.path, body)
        route.fulfill(status=status, content_type='application/json', body=json.dumps(response))

    def complete_quick_item(self):
        pending, self.pending_quick_routes = self.pending_quick_routes, []
        for route in pending:
            status, response = self.answer('POST', '/api/inventory/items/quick', route.request.post_data_json)
            route.fulfill(status=status, content_type='application/json', body=json.dumps(response))

    def answer(self, method, path, body):
        if path == '/api/auth/me':
            return 200, {'displayName': 'QA · DATOS FICTICIOS', 'email': 'qa@example.invalid',
                         'roles': ['WAREHOUSE', 'PURCHASES'], 'authorities': self.permissions,
                         'mustChangePassword': False}
        if path == '/api/system/status':
            return 200, {'backend': 'UP', 'database': 'UP', 'version': 'QA simulado'}
        if path == '/api/system/dashboard-summary':
            return 200, {'kpis': {}, 'trend': [], 'alerts': [], 'funnel': [], 'recentActivity': [], 'warnings': []}
        if path == '/api/system/dashboard-financial':
            return 200, {'totals': {}, 'coverage': {}, 'orders': [], 'monthly': []}
        if path == '/api/company/branding':
            return 200, {'tradeName': 'NG Tintorería · FICTICIO QA', 'legalName': 'EMPRESA DE PRUEBA',
                         'ruc': '', 'hasLogo': False, 'fiscalAddress': 'DATOS FICTICIOS', 'phone': '', 'email': ''}
        if path == '/api/inventory/summary':
            return 200, {'items': len(self.items), 'lowStock': 0, 'noStock': len(self.items) if not self.items else 0,
                         'productionShortages': 0}
        if path == '/api/inventory/items/quick' and method == 'POST':
            item = {**body, 'id': ITEM_ID, 'physicalQuantity': 0, 'reservedQuantity': 0,
                    'availableQuantity': 0, 'inPurchaseQuantity': 0, 'stockStatus': 'NO_STOCK'}
            self.items.append(item)
            return 200, item
        if path == '/api/inventory/items':
            return 200, self.items
        if path in ['/api/inventory/movements', '/api/inventory/reservations', '/api/purchase-requests']:
            return 200, []
        if path == '/api/suppliers':
            return 200, [self.supplier]
        if path == '/api/purchase-orders' and method == 'GET':
            return 200, [{**self.order['header'], 'received_quantity': 0, 'ordered_quantity': 25}]
        if path == '/api/purchase-requests/manual' and method == 'POST':
            return 200, {'header': {'id': REQUEST_ID, 'request_number': 'SC-QA-0001', 'status': 'DRAFT',
                                    'priority': body['priority'], 'notes': body['notes'],
                                    'requested_at': TIME, 'requested_by': 'QA FICTICIO'},
                         'items': [{'id': 'request-line-qa-1', 'line_no': 1, 'material_code': 'QA-SAL-01',
                                    'material_name': 'Sal industrial · FICTICIO QA', 'unit': 'KG',
                                    'requested_quantity': body['lines'][0]['quantity']}], 'events': []}
        if path == '/api/purchase-orders/manual' and method == 'POST':
            self.order['header']['igv_rate'] = body['igvRate']
            self.order['header']['notes'] = body['notes']
            return 200, self.order
        if path == f'/api/purchase-orders/{ORDER_ID}':
            if method == 'PUT':
                self.order['header']['igv_rate'] = body['igvRate']
                self.order['header']['igv_amount'] = 250 * body['igvRate'] / 100
                self.order['header']['total'] = 250 + self.order['header']['igv_amount']
            return 200, self.order
        if path == '/api/quality':
            return 200, [{**self.quality['header'], 'inspection_id': INSPECTION_ID,
                          'inspection_status': self.quality['header']['status'], 'production_status': 'IN_QUALITY',
                          'machine_code': 'MQ-QA', 'machine_name': 'Máquina FICTICIA QA'}]
        if path == f'/api/quality/inspections/{INSPECTION_ID}':
            if method == 'PUT':
                if self.fail_quality_save:
                    return 409, {'message': 'PRUEBA QA: otra persona modificó esta inspección. Actualice los datos.'}
                self.quality['header']['version_no'] += 1
                self.quality['header']['general_notes'] = body['generalNotes']
                self.quality['checks'] = [{'id': x['id'], 'check_type': x['checkType'],
                                          'parameter_name': x['parameterName'], 'target_value': x['targetValue'],
                                          'actual_value': x['actualValue'], 'unit': x['unit'],
                                          'result': x['result'], 'notes': x['notes']} for x in body['checks']]
            return 200, self.quality
        if path == f'/api/quality/inspections/{INSPECTION_ID}/submit' and method == 'POST':
            self.quality['header']['status'] = 'SUBMITTED'
            return 200, self.quality
        # El usuario admin también activa el Copilot; estas llamadas permanecen
        # interceptadas con respuestas ficticias sin servicios externos.
        if path == '/api/copilot/capabilities':
            return 200, {'llmEnabled': False, 'notificationsEnabled': False, 'proactiveEnabled': False}
        if path in ['/api/copilot/alerts', '/api/copilot/alerts/due', '/api/copilot/reminders/due']:
            return 200, []
        self.unknown.append((method, path))
        return 404, {'message': f'QA fixture missing: {method} {path}'}


class EnterpriseUiTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        EVIDENCE.mkdir(parents=True, exist_ok=True)
        cls.playwright = sync_playwright().start()
        options = {'headless': True, 'args': ['--no-sandbox']}
        if CHROMIUM:
            options['executable_path'] = CHROMIUM
        cls.browser = cls.playwright.chromium.launch(**options)

    @classmethod
    def tearDownClass(cls):
        cls.browser.close()
        cls.playwright.stop()

    def setUp(self):
        self.contexts = []
        self.apis = []
        self.page_errors = []

    def tearDown(self):
        for context in self.contexts:
            context.close()
        for api in self.apis:
            self.assertEqual(api.unknown, [], 'Every API call must have an explicit mock')
            self.assertEqual(api.external, [], 'No external endpoint should be needed')
        self.assertEqual(self.page_errors, [], 'React/browser must not raise uncaught errors')

    def page(self, api=None, mobile=False):
        api = api or FakeApi()
        context = self.browser.new_context(viewport={'width': 390 if mobile else 1440,
                                                     'height': 844 if mobile else 1000},
                                           is_mobile=mobile, has_touch=mobile, locale='es-PE')
        self.contexts.append(context)
        self.apis.append(api)
        context.route('**/*', api.route)
        context.add_init_script("localStorage.setItem('ngerp_token','TOKEN-FICTICIO-SOLO-QA')")
        page = context.new_page()
        page.on('pageerror', lambda error: self.page_errors.append(str(error)))
        page.goto(BASE_URL)
        expect(page.locator('.shell')).to_be_visible()
        return page, api

    def no_horizontal_page_overflow(self, page):
        self.assertLessEqual(page.evaluate('document.documentElement.scrollWidth'),
                             page.evaluate('window.innerWidth') + 1)

    def test_01_desktop_navigation_search_and_help(self):
        page, api = self.page()
        expect(page.locator('header')).not_to_contain_text('Servidor LAN')
        expect(page.get_by_role('button', name='Puesta en marcha', exact=True)).to_have_attribute('aria-expanded', 'false')
        page.get_by_label('Buscar una sección').fill('  COMPRAS ')
        page.get_by_role('button', name='Insumos, kardex y compras', exact=True).click()
        expect(page.get_by_role('heading', name='Almacén, Kardex y Compras', exact=True)).to_be_visible()
        expect(page.get_by_label('Buscar una sección')).to_have_value('')
        expect(page.get_by_role('button', name='Almacén y compras', exact=True)).to_have_attribute('aria-expanded', 'true')
        page.locator('.module-help summary').click()
        expect(page.locator('.module-help')).to_contain_text('solicitudes y órdenes de compra')
        self.no_horizontal_page_overflow(page)
        page.screenshot(path=str(EVIDENCE / 'menu-escritorio-qa.png'))

    def test_02_mobile_navigation_and_keyboard(self):
        page, api = self.page(FakeApi(permissions=PURCHASING), mobile=True)
        expect(page.locator('#erp-sidebar')).to_have_attribute('inert', '')
        page.get_by_role('button', name='Abrir menú', exact=True).click()
        expect(page.locator('#erp-sidebar')).not_to_have_attribute('inert', '')
        # Visibility/focus can be true before the mobile slide-in has finished.
        page.wait_for_function("""() => {
            const menu = document.getElementById('erp-sidebar');
            return menu.classList.contains('open') &&
                   Math.abs(menu.getBoundingClientRect().x) < 0.5;
        }""")
        rectangle = page.locator('#erp-sidebar').bounding_box()
        self.assertAlmostEqual(rectangle['x'], 0, delta=0.5)
        self.assertAlmostEqual(rectangle['width'], 320, delta=1)
        expect(page.get_by_role('button', name='Cerrar menú', exact=True).first).to_be_focused()
        page.get_by_label('Buscar una sección').fill('kardex')
        page.get_by_label('Buscar una sección').press('Escape')
        expect(page.get_by_label('Buscar una sección')).to_have_value('')
        self.assertAlmostEqual(page.locator('#erp-sidebar').bounding_box()['x'], 0, delta=0.5)
        self.no_horizontal_page_overflow(page)
        page.screenshot(path=str(EVIDENCE / 'menu-movil-qa.png'))
        page.get_by_role('button', name='Insumos, kardex y compras', exact=True).click()
        expect(page.locator('#erp-sidebar')).to_have_attribute('inert', '')
        expect(page.get_by_role('heading', name='Almacén, Kardex y Compras', exact=True)).to_be_visible()

    def test_03_restricted_role_does_not_request_dashboard(self):
        page, api = self.page(FakeApi(permissions=['INVENTORY_READ']))
        expect(page.get_by_role('heading', name='Almacén, Kardex y Compras', exact=True)).to_be_visible()
        page.get_by_label('Buscar una sección').fill('usuarios')
        expect(page.get_by_text('0 secciones encontradas', exact=True)).to_be_visible()
        self.assertFalse(any(call['path'].startswith('/api/system/dashboard') for call in api.calls))
        expect(page.get_by_role('button', name='+ Orden de compra', exact=True)).to_have_count(0)
        expect(page.get_by_role('button', name='+ Solicitar insumos', exact=True)).to_have_count(0)

    def test_03a_admin_sees_full_roadmap_without_fiscal_actions(self):
        permissions = READ_PERMISSIONS + ['ROLE_ADMIN']
        page, api = self.page(FakeApi(permissions=permissions))
        page.get_by_role('button', name='Mapa completo del ERP', exact=True).click()
        expect(page.get_by_role('heading', name='Una sola plataforma para toda la tintorería')).to_be_visible()
        expect(page.get_by_role('heading', name='Módulos disponibles')).to_be_visible()
        expect(page.get_by_role('heading', name='Finanzas y módulos próximos')).to_be_visible()
        page.get_by_label('Buscar una sección').fill('factura')
        button = page.locator('.roadmap-menu-disabled').filter(has_text='Facturas electrónicas')
        expect(button).to_be_disabled()
        page.get_by_label('Buscar una sección').fill('')
        page.get_by_label('Buscar función').fill('factura')
        expect(page.get_by_role('heading', name='Facturas electrónicas')).to_be_visible()
        card = page.locator('.roadmap-module-card').filter(has_text='Facturas electrónicas')
        card.get_by_role('button', name='Ver alcance previsto').click()
        expect(card.get_by_role('button', name='Facturas electrónicas no disponible')).to_be_disabled()
        page.get_by_label('Buscar función').fill('')
        page.screenshot(path=str(EVIDENCE / 'mapa-modulos-qa.png'), full_page=True)
        self.assertFalse(any(call['path'].startswith('/api/finance') for call in api.calls))
        self.assertFalse(any('sunat' in call['path'].lower() for call in api.calls))
        self.no_horizontal_page_overflow(page)

    def test_03b_enterprise_demo_changes_only_fictitious_company_and_never_writes(self):
        permissions = READ_PERMISSIONS + ['ROLE_ADMIN']
        page, api = self.page(FakeApi(permissions=permissions))
        page.get_by_role('button', name='Demo empresarial', exact=True).click()
        expect(page.get_by_role('heading', name='Explorador empresarial de NG Tintorería ERP')).to_be_visible()
        expect(page.get_by_text('DEMO · DATOS FICTICIOS')).to_be_visible()
        self.assertEqual(page.locator('[data-testid="enterprise-demo"]').get_attribute('data-mode'), 'simulation')
        page.get_by_label('Empresa ficticia que desea visualizar').select_option('demo-acabados')
        expect(page.get_by_label('Empresa ficticia que desea visualizar')).to_have_value('demo-acabados')
        expect(page.get_by_text('Arequipa, Perú', exact=False)).to_be_visible()
        page.get_by_role('button', name='Trabajadores', exact=False).click()
        expect(page.get_by_role('heading', name='Trabajadores', exact=True)).to_be_visible()
        expect(page.get_by_text('Colaborador DEMO-01')).to_be_visible()
        expect(page.get_by_role('button', name='Registrar en Trabajadores no disponible')).to_be_disabled()
        page.get_by_role('tab', name='Configurar empresa · simulación').click()
        page.get_by_label('Nombre comercial (solo maqueta)').fill('Tintorería Cambios Simulados QA')
        page.get_by_label('Régimen tributario ilustrativo').select_option('RMT')
        page.get_by_label('Régimen laboral ilustrativo').select_option('GENERAL')
        page.get_by_role('button', name='Ver resumen de configuración ficticia').click()
        expect(page.get_by_role('heading', name='Tintorería Cambios Simulados QA')).to_be_visible()
        expect(page.get_by_role('button', name='Guardar configuración empresarial real no disponible')).to_be_disabled()
        page.get_by_role('tab', name='Requisitos de activación').click()
        expect(page.get_by_role('button', name='Activar empresa en producción no disponible')).to_be_disabled()
        expect(page.get_by_text('No existe todavía un administrador de empresas reales', exact=False)).to_be_visible()
        page.get_by_role('tab', name='Explorar módulos').click()
        page.get_by_label('Empresa ficticia que desea visualizar').select_option('demo-industrial')
        page.get_by_role('tab', name='Configurar empresa · simulación').click()
        expect(page.get_by_label('Régimen tributario ilustrativo')).to_have_value('PENDIENTE')
        expect(page.get_by_label('Nombre comercial (solo maqueta)')).to_have_value('Tintorería Industrial Ejemplo')
        self.assertFalse(any(call['method'] in ['POST', 'PUT', 'PATCH', 'DELETE']
                             for call in api.calls if call['path'].startswith('/api/finance')
                             or call['path'].startswith('/api/company')))
        self.assertFalse(any('/api/finance/' in call['path'] or 'sunat' in call['path'].lower()
                             for call in api.calls))
        self.no_horizontal_page_overflow(page)
        page.screenshot(path=str(EVIDENCE / 'demo-empresarial-qa.png'))

    def test_03c_catalog_opens_fiscal_preview_without_issuing_documents(self):
        permissions = READ_PERMISSIONS + ['ROLE_ADMIN']
        page, api = self.page(FakeApi(permissions=permissions))
        page.get_by_role('button', name='Mapa completo del ERP', exact=True).click()
        page.get_by_label('Buscar función').fill('factura')
        page.get_by_role('button', name='Explorar demo de Facturas electrónicas').click()
        expect(page.get_by_role('heading', name='Facturas electrónicas', exact=True)).to_be_visible()
        expect(page.get_by_text('DEMO-F001-000001')).to_be_visible()
        expect(page.get_by_role('button', name='Activar Facturas electrónicas no disponible')).to_be_disabled()
        expect(page.get_by_text('No existen XML firmados', exact=False)).to_be_visible()
        self.assertFalse(any('sunat' in call['path'].lower() or call['path'].startswith('/api/finance')
                             for call in api.calls))
        page.get_by_role('button', name='Regresar al mapa completo del ERP').click()
        expect(page.get_by_role('heading', name='Una sola plataforma para toda la tintorería')).to_be_visible()

    def test_04_quick_item_preserves_request_fields(self):
        page, api = self.page(FakeApi(permissions=PURCHASING, empty_catalog=True))
        page.get_by_role('button', name='+ Solicitar insumos', exact=True).click()
        modal = page.locator('.inventory-modal')
        modal.get_by_role('textbox', name='Motivo de reposición *', exact=True).fill('PRUEBA FICTICIA QA: reposición de 25 kg')
        # Implicit labels around selects can include the option text in the label.
        modal.get_by_label('Prioridad', exact=False).select_option('HIGH')
        modal.locator('.tablewrap input[type=number]').fill('25')
        modal.get_by_role('button', name='+ Nuevo', exact=True).click()
        modal.get_by_label('Código *', exact=True).fill('QA-SAL-01')
        modal.get_by_label('Nombre del insumo *', exact=True).fill('Sal industrial · FICTICIO QA')
        modal.get_by_role('button', name='Guardar y seleccionar', exact=True).click()
        expect(modal.locator('.purchase-item-picker select')).to_have_value(ITEM_ID)
        expect(modal.get_by_role('textbox', name='Motivo de reposición *', exact=True)).to_have_value('PRUEBA FICTICIA QA: reposición de 25 kg')
        expect(modal.get_by_label('Prioridad', exact=False)).to_have_value('HIGH')
        expect(modal.locator('.tablewrap input[type=number]')).to_have_value('25')
        page.screenshot(path=str(EVIDENCE / 'alta-insumo-solicitud-qa.png'))
        with page.expect_response('**/api/purchase-requests/manual'):
            modal.get_by_role('button', name='Crear solicitud en borrador', exact=True).click()
        creation = [call for call in api.calls if call['path'] == '/api/purchase-requests/manual'][0]['body']
        self.assertEqual(creation['lines'], [{'inventoryItemId': ITEM_ID, 'quantity': 25}])
        self.assertEqual(creation['priority'], 'HIGH')
        self.assertEqual(api.items[0]['physicalQuantity'], 0)

    def test_05_quick_item_in_order_preserves_fields_and_zero_tax(self):
        page, api = self.page(FakeApi(permissions=PURCHASING, empty_catalog=True))
        page.get_by_role('button', name='+ Orden de compra', exact=True).click()
        modal = page.locator('.inventory-modal')
        modal.get_by_label('Proveedor', exact=False).select_option(SUPPLIER_ID)
        modal.get_by_label('Fecha esperada', exact=True).fill('2026-12-20')
        modal.get_by_label('Condición de pago', exact=True).fill('Crédito 30 días · QA')
        modal.get_by_label('Lugar entrega', exact=True).fill('PLANTA FICTICIA QA')
        modal.get_by_label('IGV %', exact=True).fill('0')
        modal.get_by_label('Observaciones', exact=True).fill('PRUEBA FICTICIA: no constituye operación real')
        line_inputs = modal.locator('.tablewrap tbody tr').first.locator('input')
        line_inputs.nth(0).fill('25')
        line_inputs.nth(2).fill('10')
        modal.get_by_role('button', name='+ Nuevo', exact=True).click()
        modal.get_by_label('Código *', exact=True).fill('QA-SAL-01')
        modal.get_by_label('Nombre del insumo *', exact=True).fill('Sal industrial · FICTICIO QA')
        modal.get_by_role('button', name='Guardar y seleccionar', exact=True).click()
        expect(modal.locator('.purchase-item-picker select')).to_have_value(ITEM_ID)
        expect(modal.get_by_label('Proveedor', exact=False)).to_have_value(SUPPLIER_ID)
        expect(modal.get_by_label('Condición de pago', exact=True)).to_have_value('Crédito 30 días · QA')
        expect(modal.get_by_label('Fecha esperada', exact=True)).to_have_value('2026-12-20')
        expect(modal.get_by_label('IGV %', exact=True)).to_have_value('0')
        expect(line_inputs.nth(0)).to_have_value('25')
        expect(line_inputs.nth(2)).to_have_value('10')
        page.screenshot(path=str(EVIDENCE / 'alta-insumo-orden-qa.png'))
        with page.expect_response('**/api/purchase-orders/manual'):
            modal.get_by_role('button', name='Crear borrador de OC', exact=True).click()
        body = [call for call in api.calls if call['path'] == '/api/purchase-orders/manual'][0]['body']
        self.assertEqual(body['igvRate'], 0)
        self.assertEqual(body['lines'][0]['inventoryItemId'], ITEM_ID)
        self.assertEqual(body['lines'][0]['quantity'], 25)
        self.assertEqual(body['lines'][0]['unitPrice'], 10)

    def test_06_editing_existing_order_sends_zero_tax(self):
        page, api = self.page(FakeApi(permissions=PURCHASING))
        page.get_by_role('button', name='Órdenes de compra', exact=True).click()
        page.get_by_role('button', name='Ver', exact=True).click()
        modal = page.locator('.inventory-modal')
        expect(modal.get_by_label('IGV %', exact=True)).to_have_value('18')
        modal.get_by_label('IGV %', exact=True).fill('0')
        with page.expect_response(lambda response: response.request.method == 'PUT'):
            modal.get_by_role('button', name='Guardar borrador', exact=True).click()
        body = [call for call in api.calls if call['method'] == 'PUT'][0]['body']
        self.assertEqual(body['igvRate'], 0)
        expect(modal.get_by_label('IGV %', exact=True)).to_have_value('0')

    def quality_page(self, fail=False):
        page, api = self.page(FakeApi(permissions=['QUALITY_READ', 'QUALITY_WRITE', 'QUALITY_DECIDE'],
                                     fail_quality_save=fail))
        page.get_by_role('button', name='Continuar', exact=True).click()
        modal = page.locator('.quality-modal')
        expect(modal.get_by_role('button', name='Guardar y finalizar inspección', exact=True)).to_be_disabled()
        modal.locator('table tbody tr select').nth(1).select_option('PASS')
        modal.locator('table tbody tr input').nth(2).fill('Suave · QA')
        modal.get_by_label('Observaciones generales', exact=True).fill('CAMBIO FICTICIO QA sin guardar previamente')
        return page, api, modal

    def test_07_quality_saves_then_submits_latest_version(self):
        page, api, modal = self.quality_page()
        modal.get_by_role('button', name='Guardar y finalizar inspección', exact=True).click()
        expect(modal.get_by_role('heading', name='Decisión de Calidad', exact=True)).to_be_visible()
        changes = [call for call in api.calls if call['method'] in ['PUT', 'POST']]
        self.assertEqual([call['method'] for call in changes], ['PUT', 'POST'])
        self.assertEqual(changes[0]['body']['checks'][0]['result'], 'PASS')
        self.assertEqual(changes[0]['body']['generalNotes'], 'CAMBIO FICTICIO QA sin guardar previamente')
        self.assertEqual(changes[0]['body']['versionNo'], 1)
        self.assertEqual(changes[1]['body']['versionNo'], 2)
        self.assertTrue(changes[1]['path'].endswith('/submit'))
        modal.locator('.quality-decision').scroll_into_view_if_needed()
        page.screenshot(path=str(EVIDENCE / 'calidad-finalizada-qa.png'))

    def test_08_quality_save_failure_blocks_submit_and_shows_error(self):
        page, api, modal = self.quality_page(fail=True)
        modal.get_by_role('button', name='Guardar y finalizar inspección', exact=True).click()
        expect(modal.get_by_role('alert')).to_contain_text('otra persona modificó esta inspección')
        expect(modal.get_by_role('alert')).to_be_in_viewport()
        self.assertEqual([call['method'] for call in api.calls if call['method'] in ['PUT', 'POST']], ['PUT'])
        expect(modal.get_by_role('button', name='Guardar y finalizar inspección', exact=True)).to_be_enabled()
        self.assertEqual(api.quality['header']['status'], 'DRAFT')


    def test_09_quick_item_locks_parent_until_delayed_response_for_the_same_row(self):
        for kind in ['request', 'order']:
            with self.subTest(kind=kind):
                api = FakeApi(permissions=PURCHASING, hold_quick_items=True)
                sample = api.items[0]
                api.items = [{**sample, 'id': f'qa-item-{letter}', 'code': f'QA-{letter}',
                              'name': f'Insumo {letter} FICTICIO QA'} for letter in ['A', 'B', 'C']]
                page, api = self.page(api)
                button = '+ Solicitar insumos' if kind == 'request' else '+ Orden de compra'
                submit = 'Crear solicitud en borrador' if kind == 'request' else 'Crear borrador de OC'
                page.get_by_role('button', name=button, exact=True).click()
                modal = page.locator('.inventory-modal')
                if kind == 'request':
                    modal.get_by_role('textbox', name='Motivo de reposición *', exact=True).fill('TRES FILAS FICTICIAS QA')
                else:
                    modal.get_by_label('Proveedor', exact=False).select_option(SUPPLIER_ID)
                modal.get_by_role('button', name='+ Línea', exact=True).click()
                modal.get_by_role('button', name='+ Línea', exact=True).click()
                rows = modal.locator('.tablewrap tbody tr')
                for index, letter in enumerate(['A', 'B', 'C']):
                    rows.nth(index).locator('select').select_option(f'qa-item-{letter}')
                    rows.nth(index).locator('input[type=number]').first.fill(str([10, 25, 15][index]))
                rows.nth(1).get_by_role('button', name='+ Nuevo', exact=True).click()
                expect(rows.nth(0).get_by_role('button', name='Quitar', exact=True)).to_be_disabled()
                expect(modal.get_by_role('button', name='+ Línea', exact=True)).to_be_disabled()
                expect(modal.get_by_role('button', name=submit, exact=True)).to_be_disabled()
                expect(modal.get_by_role('button', name='Cancelar', exact=True).last).to_be_disabled()
                expect(modal.get_by_role('button', name='Cerrar ventana', exact=True)).to_be_disabled()
                expect(modal.get_by_label('Código *', exact=True)).to_be_enabled()
                rows.nth(0).get_by_role('button', name='Quitar', exact=True).click(force=True)
                expect(rows).to_have_count(3)
                modal.get_by_label('Código *', exact=True).fill('QA-NUEVO-01')
                modal.get_by_label('Nombre del insumo *', exact=True).fill('Nuevo insumo FICTICIO QA')
                modal.get_by_role('button', name='Guardar y seleccionar', exact=True).click()
                expect(modal.get_by_role('button', name='Registrando…', exact=True)).to_be_visible()
                self.assertEqual(len(api.pending_quick_routes), 1)
                expect(modal.get_by_label('Código *', exact=True)).to_be_disabled()
                for cancel in modal.get_by_role('button', name='Cancelar', exact=True).all():
                    expect(cancel).to_be_disabled()
                page.locator('.modalback').click(position={'x': 1, 'y': 1})
                expect(modal).to_be_visible()
                self.assertFalse(any(call['path'].endswith('/manual') for call in api.calls))
                api.complete_quick_item()
                expect(rows.nth(0).locator('select')).to_have_value('qa-item-A')
                expect(rows.nth(1).locator('select')).to_have_value(ITEM_ID)
                expect(rows.nth(2).locator('select')).to_have_value('qa-item-C')
                for index, amount in enumerate(['10', '25', '15']):
                    expect(rows.nth(index).locator('input[type=number]').first).to_have_value(amount)
                expect(modal.get_by_role('button', name='Cerrar ventana', exact=True)).to_be_enabled()
                expect(modal.get_by_role('button', name=submit, exact=True)).to_be_enabled()


if __name__ == '__main__':
    unittest.main(verbosity=2)
