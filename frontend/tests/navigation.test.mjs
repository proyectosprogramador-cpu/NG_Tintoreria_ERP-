import assert from 'node:assert/strict';
import test from 'node:test';
import {availableRoute, resolveRoute, searchNavigation, visibleNavigation} from '../src/navigation.ts';

const routes = groups => groups.flatMap(group => group.items.map(item => item.route));

test('a restricted account only sees routes granted by its permissions', () => {
  const groups = visibleNavigation(new Set(['ORDERS_READ', 'QUALITY_READ']));
  assert.deepEqual(new Set(routes(groups)), new Set(['orders', 'order-traceability', 'client-analytics', 'quality']));
  assert.equal(availableRoute(groups, 'users'), false);
  assert.equal(availableRoute(groups, 'systemhealth'), false);
  assert.deepEqual(searchNavigation(groups, 'usuarios'), []);
});

test('the entry page falls back to an authorized route, without loading the dashboard', () => {
  const groups = visibleNavigation(new Set(['INVENTORY_READ']));
  assert.equal(resolveRoute(groups, 'dashboard'), 'inventory');
  assert.equal(resolveRoute(groups, 'users'), 'inventory');
  assert.equal(availableRoute(groups, 'inventory'), true);
});

test('an account without assigned permissions has no navigable module', () => {
  const groups = visibleNavigation(new Set());
  assert.deepEqual(groups, []);
  assert.equal(resolveRoute(groups, 'dashboard'), '');
});

test('menu search accepts accents, case and multiple words', () => {
  const groups = visibleNavigation(new Set(['ROLE_ADMIN']));
  assert.deepEqual(routes(searchNavigation(groups, '  PRODUCCION PROGRAMACION  ')), ['production']);
  assert.deepEqual(routes(searchNavigation(groups, 'recepcion telas')), ['receptions']);
  assert.deepEqual(routes(searchNavigation(groups, 'trazabilidad')), ['order-traceability']);
  assert.equal(routes(searchNavigation(groups, 'compras')).includes('inventory'), true);
});

test('search clearing preserves all authorized modules and the selected route', () => {
  const groups = visibleNavigation(new Set(['ROLE_ADMIN']));
  assert.deepEqual(searchNavigation(groups, '  '), groups);
  assert.equal(resolveRoute(groups, 'documents'), 'documents');
});

test('all active modules have unique routes and implementation-backed permissions', () => {
  const groups = visibleNavigation(new Set(['ROLE_ADMIN']));
  const allRoutes = routes(groups);
  assert.equal(new Set(allRoutes).size, allRoutes.length);
  assert.equal(allRoutes.length, 38);
  for (const group of groups) for (const item of group.items) {
    assert.ok(item.permission.endsWith('_READ') || item.permission === 'ROLE_ADMIN');
    assert.ok(item.help.length > 30);
  }
  for (const planned of ['accounting', 'payroll', 'banking', 'invoices']) assert.equal(availableRoute(groups, planned), false);
});


test('the catalog remains admin-only while fiscal and planned routes stay blocked', () => {
  const admin = visibleNavigation(new Set(['ROLE_ADMIN']));
  const warehouse = visibleNavigation(new Set(['INVENTORY_READ']));
  assert.equal(availableRoute(admin, 'module-catalog'), true);
  assert.equal(availableRoute(warehouse, 'module-catalog'), false);
  for (const planned of ['sunat-invoices', 'payroll', 'letters']) {
    assert.equal(availableRoute(admin, planned), false, planned+' must remain inaccessible');
  }
});


test('Finance reads are separate from inventory and future catalog modules', () => {
  const finance = visibleNavigation(new Set(['FINANCE_READ', 'TREASURY_READ']));
  assert.deepEqual(new Set(routes(finance)), new Set(['finance-ledger', 'finance-treasury']));
  assert.equal(availableRoute(visibleNavigation(new Set(['INVENTORY_READ'])), 'finance-ledger'), false);
  assert.equal(availableRoute(visibleNavigation(new Set(['ROLE_ADMIN'])), 'module-catalog'), true);
});

test('Receivable and payable access remains separate from unrelated roles', () => {
 const ar=visibleNavigation(new Set(['RECEIVABLES_READ']));
 const ap=visibleNavigation(new Set(['PAYABLES_READ']));
 assert.deepEqual(routes(ar), ['finance-receivables']);
 assert.deepEqual(routes(ap), ['finance-payables']);
 assert.equal(availableRoute(ar,'finance-payables'),false);
 assert.equal(availableRoute(ap,'finance-ledger'),false);
});

test('internal letters require their own permission together with the correct subsidiary', () => {
  const ar=visibleNavigation(new Set(['LETTERS_READ','RECEIVABLES_READ']));
  const ap=visibleNavigation(new Set(['LETTERS_READ','PAYABLES_READ']));
  assert.deepEqual(routes(ar),['finance-receivables','finance-letters-ar']);
  assert.deepEqual(routes(ap),['finance-payables','finance-letters-ap']);
  assert.equal(availableRoute(visibleNavigation(new Set(['LETTERS_READ'])),'finance-letters-ar'),false);
  assert.equal(availableRoute(visibleNavigation(new Set(['RECEIVABLES_READ'])),'finance-letters-ar'),false);
  assert.equal(availableRoute(ar,'finance-letters-ap'),false);
  assert.equal(availableRoute(visibleNavigation(new Set(['INVENTORY_READ'])),'finance-letters-ar'),false);
});

test('HR module requires HR_READ and does not expose payroll in regular navigation', () => {
  const hr = visibleNavigation(new Set(['HR_READ']));
  const warehouse = visibleNavigation(new Set(['INVENTORY_READ']));
  assert.deepEqual(routes(hr),['hr-personnel']);
  assert.equal(availableRoute(warehouse,'hr-personnel'),false);
  assert.equal(availableRoute(hr,'payroll'),false);
});

test('real installation setup is limited to company configuration readers, with no payment or SUNAT access', () => {
  const admin=visibleNavigation(new Set(['ROLE_ADMIN']));
  const configOnly=visibleNavigation(new Set(['COMPANY_CONFIG_READ']));
  const sales=visibleNavigation(new Set(['ORDERS_READ']));
  assert.equal(availableRoute(admin,'company-installation'),true);
  assert.deepEqual(routes(configOnly),['company-installation']);
  assert.equal(availableRoute(sales,'company-installation'),false);
  assert.equal(availableRoute(configOnly,'finance-ledger'),false);
  assert.equal(availableRoute(configOnly,'sunat-invoices'),false);
});
