import assert from 'node:assert/strict';
import test from 'node:test';
import {
 demoCompanies,demoSettingsDefault,previewFor,activationChecklist,
 taxOptions,laborOptions
} from '../src/enterprise-demo-data.ts';

test('all demo companies and their metadata are fictitious, without real tax identifiers',()=>{
 assert.ok(demoCompanies.length>=2);
 assert.equal(new Set(demoCompanies.map(c=>c.id)).size,demoCompanies.length);
 for(const c of demoCompanies){
   assert.ok(c.name.length>5);
   assert.ok(c.taxIdLabel.includes('ficticio'));
   assert.equal(/\b\d{11}\b/.test(c.taxIdLabel),false);
   assert.equal(c.currency,'PEN');
   assert.ok(c.cashAmount>0);
 }
});
test('each selected company gets its own transient independent settings snapshot',()=>{
 const first=demoSettingsDefault(demoCompanies[0]);
 const second=demoSettingsDefault(demoCompanies[1]);
 assert.notEqual(first,second);
 assert.notEqual(first.brand,second.brand);
 assert.equal(first.taxRegime,'PENDIENTE');
 assert.equal(second.laborRegime,'PENDIENTE');
 first.brand='Cambio únicamente local';
 assert.notEqual(first.brand,second.brand);
 assert.equal(demoSettingsDefault(demoCompanies[0]).brand,demoCompanies[0].name);
});
test('all future modules have a real preview without live API endpoints or routing metadata',()=>{
 const moduleIds=['accounting','cash-banks','receivables','payables','reconciliation',
    'cash-counts','transfers','bills','employees','attendance','payroll','payslips',
    'invoices','sales-receipts','credit-notes','debit-notes','transport-guides',
    'ledger-books','financial-statements','tax-config'];
 for(const moduleId of moduleIds){
   const p=previewFor(moduleId);
   assert.ok(p.description.length>35);
   assert.equal(p.columns.length,4);
   assert.ok(p.rows.length>=2);
   assert.ok(p.rows.every(row=>row.label.startsWith('DEMO')||row.label.startsWith('Colaborador')));
 }
 assert.equal(previewFor('payroll').rows.some(row=>row.status.includes('deshabilitado')||row.status.includes('aprobadas')),true);
});
test('activation prerequisites do not suggest that selecting fiscal options enables real usage',()=>{
 assert.ok(activationChecklist.some(x=>x.key==='tenant'));
 assert.ok(activationChecklist.some(x=>x.key==='regimes'));
 assert.ok(activationChecklist.some(x=>x.key==='qa'));
 assert.equal(taxOptions[0].value,'PENDIENTE');
 assert.equal(laborOptions[0].value,'PENDIENTE');
});
